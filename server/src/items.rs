//! The item store and sync engine.
//!
//! Items are what the client keeps in `items.state`: folders, boards, board
//! objects… Each write takes the workspace's next `stag`, so a client that
//! has seen everything up to `stag` asks for what changed after it
//! (`items.sync`). Concurrent writes to one item resolve last-writer-wins, as
//! in the original; the client then receives the winning version.

use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use sqlx::PgPool;
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::hub::{Event, Hub};

#[derive(Clone, Debug, Serialize, Deserialize, sqlx::FromRow)]
#[serde(rename_all = "kebab-case")]
pub struct Item {
    pub item_id: Uuid,
    pub workspace_id: Uuid,
    pub parent_id: Option<Uuid>,
    pub item_type: String,
    /// The client's transit-encoded item data, kept as-is.
    pub data: String,
    pub title: String,
    pub stag: i64,
    pub created: DateTime<Utc>,
    pub updated: DateTime<Utc>,
    pub deleted: Option<DateTime<Utc>>,
    /// Set on the answer to a diff write that was applied over a newer version of the item
    /// (others' changes are in it): the writer then needs the merged item. Not stored or sent.
    #[sqlx(skip)]
    #[serde(skip)]
    pub merged: bool,
    /// Who last changed it (`updated-by`): its writer; for a board or doc,
    /// whoever last changed what is on it. Read where it is asked for
    /// (`since`, `get`, `children`, a write's answer and live updates).
    #[sqlx(default)]
    #[serde(default)]
    pub updated_by: Option<Uuid>,
}

/// An item as a client writes it.
#[derive(Clone, Debug, Deserialize)]
#[serde(from = "WireWrite")]
pub struct ItemWrite {
    pub item_id: Uuid,
    pub parent_id: Option<Uuid>,
    pub item_type: String,
    /// The item's data (transit JSON), or, for a diff write, `diff::marker` of it.
    pub data: String,
    pub title: String,
    pub deleted: bool,
    /// Undeletes a deleted item. A write that doesn't say so leaves a
    /// deletion as it is: someone's edit of an item they hadn't yet heard was
    /// deleted doesn't bring it back (docs/COLLAB-AUDIT.md, 7; the original's
    /// updates don't undelete either).
    #[serde(default)]
    pub restore: bool,
}

/// A write as a client sends it: the item's data, or the diff of it against the version
/// (`base`, a stag) the client last had (crate::diff).
#[derive(Deserialize)]
#[serde(rename_all = "kebab-case")]
struct WireWrite {
    item_id: Uuid,
    parent_id: Option<Uuid>,
    item_type: String,
    #[serde(default)]
    data: String,
    #[serde(default)]
    title: String,
    #[serde(default)]
    deleted: bool,
    #[serde(default)]
    restore: bool,
    #[serde(default)]
    diff: Option<String>,
    #[serde(default)]
    base: Option<i64>,
}

impl From<WireWrite> for ItemWrite {
    fn from(w: WireWrite) -> ItemWrite {
        let data = match w.diff {
            Some(d) if !w.deleted => crate::diff::marker(w.base.unwrap_or(0), &d),
            _ => w.data,
        };
        ItemWrite { item_id: w.item_id, parent_id: w.parent_id, item_type: w.item_type, data, title: w.title, deleted: w.deleted, restore: w.restore }
    }
}

/// Repairs, in place, the writes whose data (or diff) has half a character (a lone surrogate escape,
/// crate::transit::repair_lone_surrogates); whether any had.
pub fn repair_writes(writes: &mut [ItemWrite]) -> bool {
    let mut any = false;
    for w in writes.iter_mut() {
        if let Some(fixed) = crate::transit::repair_lone_surrogates(&w.data) {
            w.data = fixed;
            any = true;
        }
        if let Some(fixed) = crate::transit::repair_lone_surrogates(&w.title) {
            w.title = fixed;
        }
    }
    any
}

/// Item types a client may write into a workspace.
const WRITABLE_TYPES: &[&str] = &[
    "folder", "file", "object", "block", "section", "trash", "task-container", "task", "tag", "multipage", "user-item", "comment", "template", "timer", "theme",
    // A table's head (its columns) and rows (the text of its cells), in a board or a doc.
    "tb-head", "tb-row",
];

/// Whether `role` may make `writes` in `workspace`: members and up write
/// anything; a commenter only comments (their own comments, and the
/// per-user items that keep what they have read); a viewer nothing.
pub async fn check_writer(db: &PgPool, role: crate::workspaces::Role, user: Uuid, writes: &[ItemWrite]) -> ApiResult<()> {
    use crate::workspaces::Role;
    if role >= Role::Member {
        return Ok(());
    }
    if role < Role::Commenter {
        return Err(ApiError::Forbidden("viewers can't edit".into()));
    }
    for w in writes {
        if !matches!(w.item_type.as_str(), "comment" | "user-item") {
            return Err(ApiError::Forbidden("commenters can only comment".into()));
        }
        let existing: Option<(String, Option<Uuid>)> = sqlx::query_as("SELECT item_type, created_by FROM items WHERE item_id = $1")
            .bind(w.item_id)
            .fetch_optional(db)
            .await?;
        if let Some((ty, by)) = existing {
            if ty != w.item_type || (ty == "comment" && by != Some(user)) {
                return Err(ApiError::Forbidden("commenters can only change their own comments".into()));
            }
        }
    }
    Ok(())
}

/// How many writes are making their notifications now (group commit answers
/// the writer first, commit.rs).
pub static NOTIFYING: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(0);

/// Writes `items` into `workspace` as `user`, each at the next stag, and
/// publishes them. Returns the stored items.
pub async fn write(
    db: &PgPool,
    hub: &Hub,
    workspace: Uuid,
    user: Uuid,
    items: Vec<ItemWrite>,
    origin: Option<Uuid>,
) -> ApiResult<Vec<Item>> {
    // Nobody writes what's in a private team they aren't in (the app, the socket, MCP and the agent alike).
    crate::teams::check_writes(db, workspace, user, &items).await?;
    let items = stamp_comment_authors(db, user, items).await?;
    write_unchecked(db, hub, workspace, user, items, origin).await
}

/// A comment's author (`:user-id` in its data, which the app shows and
/// notifications name) is the person who wrote it first (its `created_by`),
/// or the writer for a new one: never what the client claims. And only its
/// author changes what it says: anyone else who may comment only resolves
/// its thread, reacts to it, or deletes it (a thread goes with its first
/// comment).
/// What of a comment's data only its author may change: all but its `:resolved`, `:reactions` and `:user-id`.
fn others_keys(data: &str) -> serde_json::Value {
    let mut d = crate::transit::decode(data);
    if let Some(m) = d.as_object_mut() {
        for k in [":resolved", ":reactions", ":user-id"] {
            m.remove(k);
        }
    }
    d
}

async fn stamp_comment_authors(db: &PgPool, user: Uuid, mut items: Vec<ItemWrite>) -> ApiResult<Vec<ItemWrite>> {
    let ids: Vec<Uuid> = items.iter().filter(|i| i.item_type == "comment" && !i.deleted).map(|i| i.item_id).collect();
    if ids.is_empty() {
        return Ok(items);
    }
    let stored: std::collections::HashMap<Uuid, (Option<Uuid>, String)> =
        sqlx::query_as::<_, (Uuid, Option<Uuid>, String)>("SELECT item_id, created_by, data FROM items WHERE item_id = ANY($1)")
            .bind(&ids)
            .fetch_all(db)
            .await?
            .into_iter()
            .map(|(id, by, data)| (id, (by, data)))
            .collect();
    for it in items.iter_mut().filter(|i| i.item_type == "comment" && !i.deleted) {
        let author = stored.get(&it.item_id).and_then(|(by, _)| *by).unwrap_or(user);
        if author != user && !it.data.starts_with('\u{1}') {
            if let Some((_, before)) = stored.get(&it.item_id) {
                if others_keys(before) != others_keys(&it.data) {
                    return Err(ApiError::Forbidden("only its author changes a comment".into()));
                }
            }
        }
        // (A diff of a comment is stamped and checked once merged: in `apply`.)
        if it.data.starts_with('\u{1}') {
            continue;
        }
        it.data = crate::transit::set_top(&it.data, ":user-id", serde_json::Value::String(format!("~u{author}")))
            .ok_or_else(|| ApiError::BadRequest("a comment's data is a map".into()))?;
    }
    Ok(items)
}

/// `write` without the private-team check: for the server's own changes to a
/// team's section (a team admin who isn't a member still renames or deletes the team).
pub async fn write_unchecked(
    db: &PgPool,
    hub: &Hub,
    workspace: Uuid,
    user: Uuid,
    items: Vec<ItemWrite>,
    origin: Option<Uuid>,
) -> ApiResult<Vec<Item>> {
    if items.is_empty() {
        return Ok(vec![]);
    }
    for it in &items {
        if !WRITABLE_TYPES.contains(&it.item_type.as_str()) {
            return Err(ApiError::BadRequest(format!("items of type {} can't be written", it.item_type)));
        }
    }
    // One version of each item: a later one in the batch wins, but a diff goes on from the one before
    // it (two diffs become one, a whole item and a diff the whole item with the diff).
    let items = {
        let mut kept: Vec<ItemWrite> = Vec::with_capacity(items.len());
        for it in items {
            if let Some(i) = kept.iter().position(|k| k.item_id == it.item_id) {
                let earlier = kept.remove(i);
                let data = if it.deleted || earlier.deleted { None } else { crate::diff::compose(&earlier.data, &it.data) };
                kept.push(ItemWrite { data: data.unwrap_or(it.data.clone()), restore: it.restore || earlier.restore, ..it });
            } else {
                kept.push(it);
            }
        }
        kept
    };
    // Several writes to a workspace at once are committed together (commit.rs).
    if let Some(c) = hub.committer() {
        return c.write(workspace, user, items, origin).await;
    }
    let mut tx = db.begin().await?;
    let mut applied = apply(&mut tx, hub, workspace, user, items, origin).await?;
    tx.commit().await?;
    applied.publish(hub, workspace);
    Ok(applied.notify(db, hub, workspace, user).await)
}

/// A write's parents are the workspace itself, items of the workspace, or
/// items the write makes: never another workspace's item, nor one that isn't
/// there. Nor the item itself or something inside it: a cycle would drop it,
/// and all it holds, out of the tree.
async fn check_parents(tx: &mut sqlx::PgConnection, workspace: Uuid, items: &[ItemWrite]) -> ApiResult<()> {
    let written: std::collections::HashSet<Uuid> = items.iter().map(|i| i.item_id).collect();
    let mut parents: Vec<Uuid> = items.iter().filter_map(|i| i.parent_id).filter(|p| *p != workspace && !written.contains(p)).collect();
    parents.sort();
    parents.dedup();
    if !parents.is_empty() {
        let found: Vec<Uuid> = sqlx::query_scalar("SELECT item_id FROM items WHERE item_id = ANY($1) AND workspace_id = $2")
            .bind(&parents)
            .bind(workspace)
            .fetch_all(&mut *tx)
            .await?;
        if found.len() != parents.len() {
            return Err(ApiError::BadRequest("parent-id: not an item of this workspace".into()));
        }
    }
    // Up from each new parent, by this write's parents first and then the
    // stored ones: never back to the item. Only what can hold things (not
    // objects, blocks, comments…) can be above its own parent.
    let leaf = |t: &str| matches!(t, "object" | "block" | "comment" | "task" | "tag" | "user-item" | "timer");
    if items.iter().all(|i| leaf(&i.item_type)) {
        return Ok(());
    }
    let mut ups: Vec<Uuid> = items.iter().filter(|i| !leaf(&i.item_type)).filter_map(|i| i.parent_id).filter(|p| *p != workspace).collect();
    ups.sort();
    ups.dedup();
    let chains = crate::sharing::lineages(&mut *tx, &ups).await?;
    let mut stored_parent: std::collections::HashMap<Uuid, Uuid> = Default::default();
    for chain in chains.values() {
        for pair in chain.windows(2) {
            stored_parent.insert(pair[0], pair[1]);
        }
    }
    let new_parent: std::collections::HashMap<Uuid, Option<Uuid>> = items.iter().map(|i| (i.item_id, i.parent_id)).collect();
    for it in items.iter().filter(|i| !leaf(&i.item_type)) {
        let mut at = it.parent_id;
        for _ in 0..128 {
            let Some(p) = at else { break };
            if p == it.item_id {
                return Err(ApiError::BadRequest("parent-id: an item can't go inside itself".into()));
            }
            at = match new_parent.get(&p) {
                Some(np) => *np,
                None => stored_parent.get(&p).copied(),
            };
        }
    }
    Ok(())
}

/// A comment's reactions are each person's own (`:reactions :user-reactions
/// {user #{emoji}}`, with `:reacted-at {emoji time}`): a comment write keeps
/// everyone else's as they are stored and sets only the writer's. So two
/// people reacting at once both land, whether they write the whole comment
/// (the app) or change it on the server (MCP), as the original's per-key
/// diff does (docs/COLLAB-AUDIT.md, 18-19). What is stored is read under the
/// workspace's write lock, which the write then keeps until its commit.
async fn keep_others_reactions(tx: &mut sqlx::PgConnection, workspace: Uuid, user: Uuid, items: &mut [ItemWrite]) -> ApiResult<()> {
    // (A diff of a comment, lane H's, merges by key on its own.)
    let ids: Vec<Uuid> = items
        .iter()
        .filter(|i| i.item_type == "comment" && !i.deleted && !i.data.starts_with('\u{1}'))
        .map(|i| i.item_id)
        .collect();
    if ids.is_empty() {
        return Ok(());
    }
    sqlx::query("SELECT 1 FROM workspaces WHERE workspace_id = $1 FOR UPDATE").bind(workspace).execute(&mut *tx).await?;
    let stored: std::collections::HashMap<Uuid, String> =
        sqlx::query_as::<_, (Uuid, String)>("SELECT item_id, data FROM items WHERE item_id = ANY($1) AND workspace_id = $2")
            .bind(&ids)
            .bind(workspace)
            .fetch_all(&mut *tx)
            .await?
            .into_iter()
            .collect();
    let me = user.to_string();
    for it in items.iter_mut().filter(|i| ids.contains(&i.item_id)) {
        let Some(old) = stored.get(&it.item_id) else { continue };
        let mut new = crate::transit::decode(&it.data);
        if !new.is_object() {
            continue;
        }
        if let Some(merged) = merged_reactions(&crate::transit::decode(old)[":reactions"], &new[":reactions"], &me) {
            new[":reactions"] = merged;
            it.data = crate::transit::encode(&new);
        }
    }
    Ok(())
}

/// The reactions of a comment: `old`'s (stored) for everyone but `me`, `new`'s
/// (written) for `me`; each emoji's first time kept while anyone has it.
/// None when that is what `new` says already.
fn merged_reactions(old: &serde_json::Value, new: &serde_json::Value, me: &str) -> Option<serde_json::Value> {
    use serde_json::Value;
    let users = |v: &Value| v.get(":user-reactions").and_then(Value::as_object).cloned().unwrap_or_default();
    let emojis = |s: &Value| -> Vec<String> {
        s.get("#set").and_then(Value::as_array).or_else(|| s.as_array()).map(|a| a.iter().filter_map(|e| e.as_str().map(String::from)).collect()).unwrap_or_default()
    };
    let mut out = users(old);
    out.remove(me);
    if let Some(mine) = users(new).get(me) {
        out.insert(me.to_string(), mine.clone());
    }
    let mut at = old.get(":reacted-at").and_then(Value::as_object).cloned().unwrap_or_default();
    for (k, v) in new.get(":reacted-at").and_then(Value::as_object).into_iter().flatten() {
        at.entry(k.clone()).or_insert_with(|| v.clone());
    }
    at.retain(|e, _| out.values().any(|s| emojis(s).iter().any(|x| x == e)));
    let merged = if out.is_empty() && at.is_empty() && new.is_null() {
        Value::Null
    } else {
        let mut m = new.as_object().cloned().unwrap_or_default();
        m.insert(":user-reactions".into(), Value::Object(out));
        m.insert(":reacted-at".into(), Value::Object(at));
        Value::Object(m)
    };
    let same = |a: &Value, b: &Value| {
        let norm = |v: &Value| (users(v), v.get(":reacted-at").and_then(Value::as_object).cloned().unwrap_or_default());
        norm(a) == norm(b)
    };
    (!same(&merged, new)).then_some(merged)
}

/// A write done in a transaction, to publish once it is committed.
pub(crate) struct Applied {
    pub out: Vec<Item>,
    before: Vec<Option<(String, bool)>>,
    /// What to publish here (with several server processes, Postgres
    /// delivers it at the commit instead: bus.rs).
    event: Option<(Event, Vec<Vec<Uuid>>)>,
}

impl Applied {
    /// Publishes it (once committed).
    pub(crate) fn publish(&mut self, hub: &Hub, workspace: Uuid) {
        if let Some((event, lineage)) = self.event.take() {
            hub.publish_with(workspace, event, lineage);
        }
    }

    /// Mentions, replies and assignments notify the people they name (a
    /// failure here doesn't fail the write, committed already). The items.
    pub(crate) async fn notify(self, db: &PgPool, hub: &Hub, workspace: Uuid, user: Uuid) -> Vec<Item> {
        // (Counted: the writer may already have its answer, and the dev mail
        // pass waits for these, mail.rs.)
        NOTIFYING.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
        let changes: Vec<(&Item, Option<&(String, bool)>)> = self.out.iter().zip(self.before.iter()).map(|(i, b)| (i, b.as_ref())).collect();
        if let Err(e) = crate::notifications::after_write(db, hub, workspace, user, &changes).await {
            eprintln!("notifications: {e}");
        }
        NOTIFYING.fetch_sub(1, std::sync::atomic::Ordering::SeqCst);
        self.out
    }
}

/// The statements of one write (checked, one version of each item), in `tx`:
/// its items take the workspace's next stags.
pub(crate) async fn apply(
    tx: &mut sqlx::PgConnection,
    hub: &Hub,
    workspace: Uuid,
    user: Uuid,
    mut items: Vec<ItemWrite>,
    origin: Option<Uuid>,
) -> ApiResult<Applied> {
    keep_others_reactions(&mut *tx, workspace, user, &mut items).await?;
    let n = items.len() as i64;
    let mut items = items;
    // Diff writes (crate::diff): applied to what is stored now. The workspace's row is locked
    // first, so nothing is written to it between reading the stored data and writing the merge.
    let mut merged: std::collections::HashSet<Uuid> = Default::default();
    if items.iter().any(|i| crate::diff::unmarker(&i.data).is_some()) {
        sqlx::query("SELECT 1 FROM workspaces WHERE workspace_id = $1 FOR UPDATE").bind(workspace).execute(&mut *tx).await?;
        let diff_ids: Vec<Uuid> = items.iter().filter(|i| crate::diff::unmarker(&i.data).is_some()).map(|i| i.item_id).collect();
        let stored: Vec<(Uuid, String, i64, Option<Uuid>)> =
            sqlx::query_as("SELECT item_id, data, stag, created_by FROM items WHERE item_id = ANY($1) AND workspace_id = $2")
                .bind(&diff_ids)
                .bind(workspace)
                .fetch_all(&mut *tx)
                .await?;
        let stored: std::collections::HashMap<Uuid, (String, i64, Option<Uuid>)> = stored.into_iter().map(|(id, d, s, a)| (id, (d, s, a))).collect();
        sqlx::query("DELETE FROM diff_replays WHERE ctid IN (SELECT ctid FROM diff_replays WHERE created < now() - interval '1 hour' LIMIT 100)")
            .execute(&mut *tx)
            .await?;
        for it in items.iter_mut() {
            let Some((base, diff)) = crate::diff::unmarker(&it.data) else { continue };
            let Some((data, stag, author)) = stored.get(&it.item_id) else {
                return Err(ApiError::BadRequest("a diff of an item the server doesn't have".into()));
            };
            // The same write again (its answer was lost): what is stored stays, not undone by it.
            let digest = {
                use sha2::{Digest, Sha256};
                let mut h = Sha256::new();
                h.update(it.item_id.as_bytes());
                h.update(it.data.as_bytes());
                h.finalize().to_vec()
            };
            let first: Option<i32> = sqlx::query_scalar("INSERT INTO diff_replays (item_id, digest) VALUES ($1, $2) ON CONFLICT DO NOTHING RETURNING 1")
                .bind(it.item_id)
                .bind(&digest)
                .fetch_optional(&mut *tx)
                .await?;
            if first.is_none() {
                it.data = data.clone();
                it.title = crate::diff::title_of(data);
                continue;
            }
            let mut text = crate::diff::merge(data, diff).map_err(ApiError::BadRequest)?;
            // A comment's author is who wrote it first, whatever a diff says (as stamp_comment_authors does
            // for a whole comment).
            if it.item_type == "comment" {
                let author = author.unwrap_or(user);
                // Only its author changes what a comment says (the resolved flag and the reactions are anyone's).
                if author != user && others_keys(data) != others_keys(&text) {
                    return Err(ApiError::Forbidden("only its author changes a comment".into()));
                }
                text = crate::transit::set_top(&text, ":user-id", serde_json::Value::String(format!("~u{author}")))
                    .ok_or_else(|| ApiError::BadRequest("a comment's data is a map".into()))?;
            }
            // A drawing made from an older version than the one stored, which has none (the
            // server took it away: an agent changed the object, and clients draw it again), is
            // stale: it isn't brought back over the newer version.
            if *stag > base && it.item_type == "object" {
                let had = crate::transit::decode(data);
                if had.get(":gfx").is_none() {
                    let now = crate::transit::decode(&text);
                    if now.get(":gfx").is_some() || now.get(":rgfx").is_some() {
                        text = crate::transit::remove_top(&text, &[":gfx", ":rgfx"]).unwrap_or(text);
                    }
                }
            }
            it.title = crate::diff::title_of(&text);
            it.data = text;
            if *stag > base {
                merged.insert(it.item_id);
            }
        }
    }
    let ids: Vec<Uuid> = items.iter().map(|i| i.item_id).collect();
    // A workspace's writes take its stags one after the other: the row of
    // `workspaces` is locked from taking them to the commit. So what can be
    // read before is, and the write itself is one statement: the lock is
    // held for two round trips to the database, however many items.
    // What the items were: an item can't move between workspaces, and the
    // notifications of comments and tasks compare with what they were (other
    // items' data isn't read back).
    let notifying: Vec<Uuid> = items.iter().filter(|i| matches!(i.item_type.as_str(), "comment" | "task")).map(|i| i.item_id).collect();
    let existing: Vec<(Uuid, Uuid, Option<String>, Option<DateTime<Utc>>, Option<Uuid>)> =
        sqlx::query_as("SELECT item_id, workspace_id, CASE WHEN item_id = ANY($2) THEN data END, deleted, parent_id FROM items WHERE item_id = ANY($1)")
            .bind(&ids)
            .bind(&notifying)
            .fetch_all(&mut *tx)
            .await?;
    if existing.iter().any(|(_, w, _, _, _)| *w != workspace) {
        return Err(ApiError::Forbidden("item belongs to another workspace".into()));
    }
    check_parents(&mut *tx, workspace, &items).await?;
    // The items this write moves to another parent (hub.rs: heard by
    // everyone, not only in the room of the board they go to).
    let moved: Vec<Uuid> = existing
        .iter()
        .filter(|(id, _, _, _, parent)| items.iter().any(|i| i.item_id == *id && i.parent_id != *parent))
        .map(|(id, _, _, _, _)| *id)
        .collect();
    let was: std::collections::HashMap<Uuid, (String, bool)> =
        existing.into_iter().map(|(id, _, data, deleted, _)| (id, (data.unwrap_or_default(), deleted.is_none()))).collect();
    // Where each item lies, so that each connection decides whether it may
    // hear of it without asking the database (see ws): the lineage of the
    // parents, as they are. When the write moves containers (folders,
    // boards…) it is read again after, inside the transaction.
    let moves_containers = items.iter().any(|i| !matches!(i.item_type.as_str(), "object" | "block" | "comment" | "task" | "tag" | "user-item" | "timer" | "tb-head" | "tb-row"));
    let mut parents: Vec<Uuid> = items.iter().filter_map(|i| i.parent_id).collect();
    parents.sort();
    parents.dedup();
    let mut above = if moves_containers { Default::default() } else { crate::sharing::lineages(&mut *tx, &parents).await? };
    let mut out: Vec<Item> = sqlx::query_as(
        "WITH s AS (
             UPDATE workspaces SET last_stag = last_stag + $2
             WHERE workspace_id = $1 AND deleted IS NULL AND suspended IS NULL RETURNING last_stag),
         input AS (
             SELECT * FROM unnest($3::uuid[], $4::uuid[], $5::text[], $6::text[], $7::text[], $8::bool[], $10::bool[])
               WITH ORDINALITY AS t(item_id, parent_id, item_type, data, title, del, restore, ord)),
         up AS (
             INSERT INTO items (item_id, workspace_id, parent_id, item_type, data, title, stag, created_by, updated_by, deleted)
             SELECT item_id, $1, parent_id, item_type, data, title, s.last_stag - $2 + ord, $9, $9, CASE WHEN del THEN now() END
             FROM input, s
             ON CONFLICT (item_id) DO UPDATE SET
               parent_id = EXCLUDED.parent_id, item_type = EXCLUDED.item_type, data = EXCLUDED.data,
               title = EXCLUDED.title, stag = EXCLUDED.stag, updated = now(), updated_by = EXCLUDED.updated_by,
               -- Deleted stays deleted unless the write deletes (keeping the first time)
               -- or restores it.
               deleted = CASE WHEN EXCLUDED.deleted IS NOT NULL THEN COALESCE(items.deleted, now())
                              WHEN (SELECT i.restore FROM input i WHERE i.item_id = EXCLUDED.item_id LIMIT 1) THEN NULL
                              ELSE items.deleted END
             WHERE items.workspace_id = $1
             RETURNING item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted, updated_by),
         -- The boards (and docs) whose content this write changes were last
         -- changed now, by the writer: once each, in this statement (folders
         -- show when a board was last edited, as the original does). Their
         -- stag stays: nothing of the board itself is sent again. A board
         -- the write itself changes is done above.
         touched AS (
             UPDATE items b SET updated = now(), updated_by = $9
             WHERE b.item_id IN (SELECT DISTINCT parent_id FROM input
                                  WHERE item_type IN ('object', 'block', 'tb-head', 'tb-row') AND parent_id IS NOT NULL)
               AND b.item_id <> ALL($3) AND b.workspace_id = $1 AND b.item_type = 'file'),
         -- The board's log (history mode): objects and boards.
         logged AS (
             INSERT INTO item_log (workspace_id, ktag, board_id, item_id, parent_id, item_type, data, title, created, updated, deleted, user_id)
             SELECT workspace_id, stag, CASE WHEN item_type = 'file' THEN item_id ELSE parent_id END,
                    item_id, parent_id, item_type, data, title, created, updated, deleted, $9
             FROM up WHERE item_type = 'file' OR (item_type IN ('object', 'block', 'tb-head', 'tb-row') AND parent_id IS NOT NULL))
         SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted, updated_by FROM up ORDER BY stag",
    )
    .bind(workspace)
    .bind(n)
    .bind(&ids)
    .bind(items.iter().map(|i| i.parent_id).collect::<Vec<_>>())
    .bind(items.iter().map(|i| i.item_type.clone()).collect::<Vec<_>>())
    .bind(items.iter().map(|i| i.data.clone()).collect::<Vec<_>>())
    .bind(items.iter().map(|i| i.title.clone()).collect::<Vec<_>>())
    .bind(items.iter().map(|i| i.deleted).collect::<Vec<_>>())
    .bind(user)
    .bind(items.iter().map(|i| i.restore).collect::<Vec<_>>())
    .fetch_all(&mut *tx)
    .await?;
    if out.len() as i64 != n {
        // The workspace is gone (or suspended), or an item turned out to be
        // another workspace's: nothing is written.
        return Err(match out.is_empty() {
            true => ApiError::NotFound("workspace".into()),
            false => ApiError::Forbidden("item belongs to another workspace".into()),
        });
    }
    for i in out.iter_mut() {
        i.merged = merged.contains(&i.item_id);
    }
    let last = out.last().map(|i| i.stag).unwrap_or_default();
    if moves_containers {
        above = crate::sharing::lineages(&mut *tx, &parents).await?;
    }
    let lineage: Vec<Vec<Uuid>> = out
        .iter()
        .map(|i| match i.parent_id {
            None => vec![i.item_id],
            Some(p) => above.get(&p).map(|l| std::iter::once(i.item_id).chain(l.iter().copied()).collect()).unwrap_or_default(),
        })
        .collect();
    let before: Vec<Option<(String, bool)>> = out.iter().map(|i| was.get(&i.item_id).cloned()).collect();
    let event = Event::Items { stag: last, items: out.clone(), origin, board_id: None, moved };
    match hub.bus() {
        // Several server processes: every one (this one too) publishes it as
        // Postgres delivers it, at the commit, in commit order (bus.rs).
        Some(bus) => {
            bus.notify_in(&mut *tx, workspace, &event, &lineage).await?;
            Ok(Applied { out, before, event: None })
        }
        None => Ok(Applied { out, before, event: Some((event, lineage)) }),
    }
}

/// Forgets the history older than `days`: every change superseded by a newer
/// one of the same item, and the old tombstones of deleted items. The newest
/// version of each live item is always kept, so a board's history still
/// starts from a complete state. With `keep_paid` (billing on), workspaces
/// on a paid plan keep their whole history (docs/PRICING.md). Returns the
/// rows removed.
pub async fn purge_log(db: &PgPool, days: u32, keep_paid: bool) -> ApiResult<u64> {
    let cutoff = Utc::now() - chrono::Duration::days(days as i64);
    let mut removed = 0;
    let paid = "AND NOT (l.workspace_id = ANY(SELECT workspace_id FROM workspaces WHERE comped OR plan = 'custom' OR (plan IN ('solo', 'teams') AND plan_status <> 'canceled')))";
    let keep = if keep_paid { paid } else { "" };
    for sql in [
        format!(
            "DELETE FROM item_log WHERE ctid IN (
             SELECT l.ctid FROM item_log l WHERE l.updated < $1 {keep} AND EXISTS (
                 SELECT 1 FROM item_log n WHERE n.workspace_id = l.workspace_id AND n.item_id = l.item_id AND n.ktag > l.ktag)
             LIMIT 5000)"
        ),
        format!("DELETE FROM item_log WHERE ctid IN (SELECT l.ctid FROM item_log l WHERE l.updated < $1 AND l.deleted IS NOT NULL {keep} LIMIT 5000)"),
    ] {
        loop {
            let n = sqlx::query(&sql).bind(cutoff).execute(db).await?.rows_affected();
            removed += n;
            if n < 5000 {
                break;
            }
        }
    }
    Ok(removed)
}

/// The items of `workspace` changed after `since`, and the current stag.
pub async fn since(db: &PgPool, workspace: Uuid, since: i64) -> ApiResult<(Vec<Item>, i64)> {
    let last: i64 = sqlx::query_scalar("SELECT last_stag FROM workspaces WHERE workspace_id = $1")
        .bind(workspace)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    let items = sqlx::query_as(
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted, updated_by
         FROM items WHERE workspace_id = $1 AND stag > $2 ORDER BY stag",
    )
    .bind(workspace)
    .bind(since)
    .fetch_all(db)
    .await?;
    Ok((items, last))
}

pub async fn get(db: &PgPool, item_id: Uuid) -> ApiResult<Item> {
    sqlx::query_as(
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted, updated_by
         FROM items WHERE item_id = $1",
    )
    .bind(item_id)
    .fetch_optional(db)
    .await?
    .ok_or_else(|| ApiError::NotFound("item".into()))
}

/// The children of `parent` (not deleted), in no particular order.
pub async fn children(db: &PgPool, parent: Uuid) -> ApiResult<Vec<Item>> {
    Ok(sqlx::query_as(
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted, updated_by
         FROM items WHERE parent_id = $1 AND deleted IS NULL
           AND workspace_id = COALESCE((SELECT workspace_id FROM items WHERE item_id = $1), $1)",
    )
    .bind(parent)
    .fetch_all(db)
    .await?)
}

/// A page of the changes to board `board`: before `before` newest first, or
/// with `forward` after `after` oldest first. Each is `{ktag, time, user-id,
/// type, item-id, item, before}`: `time` in milliseconds, `item` the item as
/// that change saved it (its `stag` is the change's `ktag`), `before` the item
/// as the previous change to it left it (null when this change created it),
/// and `type` "created", "updated" or "deleted".
pub async fn list_log(
    db: &PgPool,
    board: Uuid,
    before: Option<i64>,
    after: Option<i64>,
    forward: bool,
    limit: i64,
) -> ApiResult<Vec<serde_json::Value>> {
    type Version = (i64, Option<Uuid>, Uuid, Option<Uuid>, String, String, String, DateTime<Utc>, DateTime<Utc>, Option<DateTime<Utc>>, Uuid);
    let rows: Vec<Version> = sqlx::query_as(if forward {
        "SELECT ktag, user_id, item_id, parent_id, item_type, data, title, created, updated, deleted, workspace_id
         FROM item_log WHERE board_id = $1 AND ($2::bigint IS NULL OR ktag > $2)
         ORDER BY ktag ASC LIMIT $3"
    } else {
        "SELECT ktag, user_id, item_id, parent_id, item_type, data, title, created, updated, deleted, workspace_id
         FROM item_log WHERE board_id = $1 AND ($2::bigint IS NULL OR ktag < $2)
         ORDER BY ktag DESC LIMIT $3"
    })
    .bind(board)
    .bind(if forward { after } else { before })
    .bind(limit)
    .fetch_all(db)
    .await?;
    let item = |(ktag, by, item_id, parent_id, item_type, data, title, created, updated, deleted, workspace_id): Version| Item {
        updated_by: by,
        item_id, workspace_id, parent_id, item_type, data, title, stag: ktag, created, updated, deleted, merged: false,
    };
    let mut out = Vec::with_capacity(rows.len());
    for row in rows {
        // The version the previous change to the same item left.
        let previous: Option<Version> = sqlx::query_as(
            "SELECT ktag, user_id, item_id, parent_id, item_type, data, title, created, updated, deleted, workspace_id
             FROM item_log WHERE workspace_id = $1 AND item_id = $2 AND ktag < $3
             ORDER BY ktag DESC LIMIT 1",
        )
        .bind(row.10)
        .bind(row.2)
        .bind(row.0)
        .fetch_optional(db)
        .await?;
        let kind = if row.9.is_some() {
            "deleted"
        } else if previous.as_ref().is_none_or(|p| p.9.is_some()) {
            "created"
        } else {
            "updated"
        };
        out.push(serde_json::json!({
            "ktag": row.0,
            "time": row.8.timestamp_millis(),
            "user-id": row.1,
            "type": kind,
            "item-id": row.2,
            "before": previous.map(item),
            "item": item(row),
        }));
    }
    Ok(out)
}

#[cfg(test)]
mod reaction_tests {
    use serde_json::json;

    /// Each person's reactions are their own: another's stay as stored.
    #[test]
    fn a_comment_write_keeps_the_others_reactions() {
        let old = json!({":user-reactions": {"a": {"#set": ["👍"]}}, ":reacted-at": {"👍": 1}});
        let new = json!({":user-reactions": {"b": {"#set": ["🎉"]}}, ":reacted-at": {"🎉": 2}});
        let m = super::merged_reactions(&old, &new, "b").unwrap();
        assert_eq!(m[":user-reactions"], json!({"a": {"#set": ["👍"]}, "b": {"#set": ["🎉"]}}));
        assert_eq!(m[":reacted-at"], json!({"👍": 1, "🎉": 2}));
        // Taking mine back keeps theirs; an emoji nobody has any more goes.
        let none = json!({":user-reactions": {"a": {"#set": ["👍"]}}, ":reacted-at": {"👍": 1, "🎉": 2}});
        let m = super::merged_reactions(&json!({":user-reactions": {"a": {"#set": ["👍"]}, "b": {"#set": ["🎉"]}}, ":reacted-at": {"👍": 1, "🎉": 2}}), &none, "b").unwrap();
        assert_eq!(m[":reacted-at"], json!({"👍": 1}));
        // What already says so: unchanged.
        assert!(super::merged_reactions(&old, &old, "a").is_none());
        assert!(super::merged_reactions(&json!(null), &json!(null), "a").is_none());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn marker_of(base: i64, diff: serde_json::Value) -> String {
        crate::diff::marker(base, &diff.to_string())
    }

    async fn write_checked(db: &PgPool, hub: &Hub, w: Uuid, user: Uuid, items: Vec<ItemWrite>) -> ApiResult<Vec<Item>> {
        write(db, hub, w, user, items, None).await
    }


    /// Diff writes are applied to what is stored: two to different keys of a block's text both
    /// land, with the second saying it landed over a newer version.
    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn diff_writes_merge_by_key() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = sqlx::PgPool::connect(&url).await.unwrap();
        let hub = Hub::default();
        let (w, user, page, block) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        sqlx::query("INSERT INTO workspaces (workspace_id, name) VALUES ($1, 'diff test')").bind(w).execute(&db).await.unwrap();
        sqlx::query("INSERT INTO users (user_id, idp_subject, email) VALUES ($1, $2, 'd@test.dev')").bind(user).bind(format!("test:{user}")).execute(&db).await.unwrap();
        let write = |item_type: &str, id, parent, data: String| ItemWrite { item_id: id, parent_id: Some(parent), item_type: item_type.into(), data, title: String::new(), deleted: false, restore: false };
        let first = serde_json::json!(["^ ", "~:tag", "~:p", "~:nodes", ["~#AVLMap", ["^ ", "12/a/", "H"]]]).to_string();
        let created = write_unchecked(&db, &hub, w, user, vec![write("file", page, w, "{}".into()), write("block", block, page, first)], None).await.unwrap();
        let base = created[1].stag;
        let diff = |key: &str, ch: &str| serde_json::json!(["^ ", "~:nw", ["^ ", "~:nodes", ["^ ", "~:ow", ["^ ", key, ch]]]]).to_string();
        let a = write_unchecked(&db, &hub, w, user, vec![write("block", block, page, crate::diff::marker(base, &diff("11/b/", "A")))], None).await.unwrap();
        assert!(!a[0].merged, "against the newest version: nothing to send back");
        let b = write_unchecked(&db, &hub, w, user, vec![write("block", block, page, crate::diff::marker(base, &diff("13/c/", "B")))], None).await.unwrap();
        assert!(b[0].merged, "against an older version: the merge goes back");
        for k in ["11/b/", "12/a/", "13/c/"] {
            assert!(b[0].data.contains(k), "{k} in {}", b[0].data);
        }
        // A diff of an item the server doesn't have is refused.
        let err = write_unchecked(&db, &hub, w, user, vec![write("block", Uuid::new_v4(), page, crate::diff::marker(1, &diff("x", "y")))], None).await;
        assert!(matches!(err, Err(ApiError::BadRequest(_))));
    }

    /// A comment written as a diff keeps its author, whatever the diff says of it.
    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn a_comment_diff_cannot_change_its_author() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = sqlx::PgPool::connect(&url).await.unwrap();
        let hub = Hub::default();
        let (w, user, forged, board, comment) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        sqlx::query("INSERT INTO workspaces (workspace_id, name) VALUES ($1, 'comment diff test')").bind(w).execute(&db).await.unwrap();
        sqlx::query("INSERT INTO users (user_id, idp_subject, email) VALUES ($1, $2, 'c@test.dev')").bind(user).bind(format!("test:{user}")).execute(&db).await.unwrap();
        let write = |item_type: &str, id, parent, data: String| ItemWrite { item_id: id, parent_id: Some(parent), item_type: item_type.into(), data, title: String::new(), deleted: false, restore: false };
        let first = serde_json::json!(["^ ", "~:user-id", format!("~u{user}"), "~:text", "hi"]).to_string();
        let made = write_unchecked(&db, &hub, w, user, vec![write("file", board, w, "{}".into()), write("comment", comment, board, first)], None).await.unwrap();
        let diff = serde_json::json!(["^ ", "~:ow", ["^ ", "~:user-id", format!("~u{forged}"), "~:text", "changed"]]).to_string();
        let out = write_unchecked(&db, &hub, w, user, vec![write("comment", comment, board, crate::diff::marker(made[1].stag, &diff))], None).await.unwrap();
        assert!(out[0].data.contains("changed"), "{}", out[0].data);
        assert!(out[0].data.contains(&user.to_string()) && !out[0].data.contains(&forged.to_string()), "{}", out[0].data);
    }

    /// A diff write is held to the rules of any write: a move into the item's own subtree is refused,
    /// and someone else's comment changes only its resolved flag and reactions.
    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn diff_writes_keep_the_rules_of_writes() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = sqlx::PgPool::connect(&url).await.unwrap();
        let hub = Hub::default();
        let (w, author, other) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let (a, b, board, comment) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        sqlx::query("INSERT INTO workspaces (workspace_id, name) VALUES ($1, 'diff rules')").bind(w).execute(&db).await.unwrap();
        for (u, e) in [(author, "da@test.dev"), (other, "do@test.dev")] {
            sqlx::query("INSERT INTO users (user_id, idp_subject, email) VALUES ($1, $2, $3)").bind(u).bind(format!("test:{u}")).bind(e).execute(&db).await.unwrap();
        }
        let mk = |item_type: &str, id, parent, data: String| ItemWrite { item_id: id, parent_id: Some(parent), item_type: item_type.into(), data, title: String::new(), deleted: false, restore: false };
        let first = serde_json::json!(["^ ", "~:user-id", format!("~u{author}"), "~:text", "hi", "~:resolved", false]).to_string();
        let made = write_checked(&db, &hub, w, author, vec![
            mk("folder", a, w, "{}".into()), mk("folder", b, a, "{}".into()), mk("file", board, w, "{}".into()), mk("comment", comment, board, first),
        ]).await.unwrap();
        // A folder moved (by a diff) into its own subtree.
        let nothing = marker_of(made[0].stag, serde_json::json!(["^ ", "~:ow", ["^ ", "~:title", "A"]]));
        let cycle = write_checked(&db, &hub, w, author, vec![mk("folder", a, b, nothing)]).await;
        assert!(cycle.is_err(), "a cycle was written");
        // Someone else's comment: the resolved flag, yes; the text, no.
        let resolve = marker_of(made[3].stag, serde_json::json!(["^ ", "~:ow", ["^ ", "~:resolved", true]]));
        let ok = write_checked(&db, &hub, w, other, vec![mk("comment", comment, board, resolve)]).await.unwrap();
        assert!(ok[0].data.contains("true"), "{}", ok[0].data);
        let edit = marker_of(made[3].stag, serde_json::json!(["^ ", "~:ow", ["^ ", "~:text", "forged"]]));
        let refused = write_checked(&db, &hub, w, other, vec![mk("comment", comment, board, edit)]).await;
        assert!(matches!(refused, Err(ApiError::Forbidden(_))), "{refused:?}");
    }

    /// A write takes one stag per item (the later of two versions of an item
    /// in one batch wins), logs objects, keeps a deletion's time, and writes
    /// nothing when an item is another workspace's.
    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn a_write_is_one_statement_with_its_stags() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = sqlx::PgPool::connect(&url).await.unwrap();
        let hub = Hub::default();
        let (w, other, user, board, a, b) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        for ws in [w, other] {
            sqlx::query("INSERT INTO workspaces (workspace_id, name) VALUES ($1, 'write test')").bind(ws).execute(&db).await.unwrap();
        }
        sqlx::query("INSERT INTO users (user_id, idp_subject, email) VALUES ($1, $2, 'w@test.dev')").bind(user).bind(format!("test:{user}")).execute(&db).await.unwrap();
        let write = |item_id, parent_id: Option<Uuid>, item_type: &str, data: &str, deleted| ItemWrite { restore: false,
            item_id, parent_id, item_type: item_type.into(), data: data.into(), title: String::new(), deleted,
        };
        let last = |db: sqlx::PgPool, ws: Uuid| async move {
            sqlx::query_scalar::<_, i64>("SELECT last_stag FROM workspaces WHERE workspace_id = $1").bind(ws).fetch_one(&db).await.unwrap()
        };
        let start = last(db.clone(), w).await;
        let out = write_unchecked(&db, &hub, w, user, vec![
            write(board, Some(w), "file", "{}", false),
            write(a, Some(board), "object", "one", false),
            write(a, Some(board), "object", "two", false),
        ], None).await.unwrap();
        assert_eq!(out.iter().map(|i| (i.item_id, i.stag)).collect::<Vec<_>>(), vec![(board, start + 1), (a, start + 2)]);
        assert_eq!(out[1].data, "two");
        assert_eq!(last(db.clone(), w).await, start + 2);
        let logged: i64 = sqlx::query_scalar("SELECT count(*) FROM item_log WHERE workspace_id = $1").bind(w).fetch_one(&db).await.unwrap();
        assert_eq!(logged, 2, "the board and its object");
        // Deleted, and deleted again: the first time stays.
        let gone = write_unchecked(&db, &hub, w, user, vec![write(a, Some(board), "object", "two", true)], None).await.unwrap();
        let again = write_unchecked(&db, &hub, w, user, vec![write(a, Some(board), "object", "two", true)], None).await.unwrap();
        assert!(gone[0].deleted.is_some() && again[0].deleted == gone[0].deleted);
        let stays = write_unchecked(&db, &hub, w, user, vec![write(a, Some(board), "object", "three", false)], None).await.unwrap();
        assert!(stays[0].deleted.is_some(), "an edit undeleted the item");
        let mut restoring = write(a, Some(board), "object", "three", false);
        restoring.restore = true;
        let back = write_unchecked(&db, &hub, w, user, vec![restoring], None).await.unwrap();
        assert!(back[0].deleted.is_none());
        // An item of another workspace: nothing is written.
        write_unchecked(&db, &hub, other, user, vec![write(b, Some(other), "folder", "{}", false)], None).await.unwrap();
        let before = last(db.clone(), w).await;
        let err = write_unchecked(&db, &hub, w, user, vec![write(Uuid::new_v4(), Some(board), "object", "x", false), write(b, Some(w), "folder", "{}", false)], None).await;
        assert!(matches!(err, Err(ApiError::Forbidden(_))));
        assert_eq!(last(db.clone(), w).await, before);
        for ws in [w, other] {
            sqlx::query("DELETE FROM workspaces WHERE workspace_id = $1").bind(ws).execute(&db).await.unwrap();
        }
        sqlx::query("DELETE FROM users WHERE user_id = $1").bind(user).execute(&db).await.unwrap();
    }

    /// Needs a database (DATABASE_URL, migrated); skipped without one.
    #[tokio::test]
    async fn the_log_keeps_the_newest_version_and_forgets_old_ones() {
        let Ok(url) = std::env::var("DATABASE_URL") else { return };
        let db = sqlx::PgPool::connect(&url).await.unwrap();
        let (w, board, object, gone) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        sqlx::query("INSERT INTO workspaces (workspace_id, name) VALUES ($1, 'log test')").bind(w).execute(&db).await.unwrap();
        let old = Utc::now() - chrono::Duration::days(100);
        let recent = Utc::now() - chrono::Duration::days(1);
        // object: two old versions and one recent; gone: an old version, then an old tombstone.
        for (ktag, item, at, deleted) in [(1, object, old, false), (2, object, old, false), (3, object, recent, false),
                                          (4, gone, old, false), (5, gone, old, true)] {
            sqlx::query("INSERT INTO item_log (workspace_id, ktag, board_id, item_id, parent_id, item_type, data, created, updated, deleted)
                         VALUES ($1, $2, $3, $4, $3, 'object', '{}', $5, $5, CASE WHEN $6 THEN $5 END)")
                .bind(w).bind(ktag as i64).bind(board).bind(item).bind(at).bind(deleted)
                .execute(&db).await.unwrap();
        }
        let removed = purge_log(&db, 30, false).await.unwrap();
        assert!(removed >= 3);
        let left: Vec<i64> = sqlx::query_scalar("SELECT ktag FROM item_log WHERE workspace_id = $1 ORDER BY ktag").bind(w).fetch_all(&db).await.unwrap();
        assert_eq!(left, vec![3], "the newest version of the live item stays");
        sqlx::query("DELETE FROM workspaces WHERE workspace_id = $1").bind(w).execute(&db).await.unwrap();
    }
}

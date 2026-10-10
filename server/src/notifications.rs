//! Notifications (the original's inbox): a person is told when a comment
//! mentions them (by name, or through a team), when someone replies in a
//! thread they wrote in, when a task they follow gets a comment, and when a
//! task is assigned to them.
//!
//! They are made as items are written (`after_write`, called by
//! `items::write`), listed with `notifications.list` and read with
//! `notifications.get`, marked read with `notifications.set-read`, and
//! deleted (and brought back) with `notifications.delete` and
//! `notifications.undelete`. Everyone told hears of it on their account
//! channel (`{"type":"account","event":"notifications"}`).
//!
//! The same module answers who a comment may mention:
//! `items.comments.recipients` (the workspace's members and teams, and the
//! people who wrote in the thread) and `items.list-mention-suggestions`
//! (the same, filtered by what the person typed after the @).

use std::collections::BTreeSet;

use chrono::{DateTime, TimeZone, Utc};
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::{Event, Hub};
use crate::items::{self, Item};
use crate::state::AppState;
use crate::transit;
use crate::workspaces::{self as ws, Role};

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "notifications.list" | "notifications.get" | "notifications.set-read" | "notifications.delete"
            | "notifications.undelete" | "notifications.follow-board" | "notifications.get-followed-boards"
            | "items.comments.recipients" | "items.list-mention-suggestions"
    )
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn opt<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<Option<T>> {
    match p.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(v) => serde_json::from_value(v.clone()).map(Some).map_err(|e| ApiError::BadRequest(format!("{key}: {e}"))),
    }
}

// ---------------------------------------------------------------------------
// Reading comment data

/// The plain text of a comment's content (blocks of text and marks).
pub fn plain_text(content: &Value) -> String {
    fn walk(node: &Value, out: &mut String) {
        match node {
            Value::String(s) => out.push_str(s),
            Value::Array(items) => {
                // [":tag" {attrs}? children…]: the tag and attributes are not text.
                let start = usize::from(items.first().and_then(Value::as_str).is_some_and(|t| t.starts_with(':')));
                for n in items.iter().skip(start) {
                    if !n.is_object() {
                        walk(n, out);
                    }
                }
            }
            _ => {}
        }
    }
    let Some(blocks) = content.as_array() else { return String::new() };
    blocks
        .iter()
        .map(|b| {
            let mut s = String::new();
            walk(b, &mut s);
            s
        })
        .collect::<Vec<_>>()
        .join("\n")
}

/// The people and teams a comment's content mentions: its `[:ref {:user-id …}]`
/// and `[:ref {:team-id …}]` marks.
pub fn mentions(content: &Value) -> (BTreeSet<Uuid>, BTreeSet<Uuid>) {
    fn walk(node: &Value, users: &mut BTreeSet<Uuid>, teams: &mut BTreeSet<Uuid>) {
        if let Value::Array(items) = node {
            if items.first().and_then(Value::as_str) == Some(":ref") {
                if let Some(attrs) = items.get(1).filter(|a| a.is_object()) {
                    if let Some(u) = uuid_at(&attrs[":user-id"]) {
                        users.insert(u);
                    }
                    if let Some(t) = uuid_at(&attrs[":team-id"]) {
                        teams.insert(t);
                    }
                }
            }
            for n in items {
                walk(n, users, teams);
            }
        }
    }
    let (mut users, mut teams) = (BTreeSet::new(), BTreeSet::new());
    walk(content, &mut users, &mut teams);
    (users, teams)
}

fn uuid_at(v: &Value) -> Option<Uuid> {
    v.as_str().and_then(|s| Uuid::parse_str(s).ok())
}

/// The item a comment is attached to: its `:attached-to-id`, or for a comment on a part of
/// a sequence diagram (a pair `[diagram-id part-id]`) the diagram.
fn attached_id(v: &Value) -> Option<Uuid> {
    uuid_at(v).or_else(|| v.as_array().and_then(|pair| pair.first()).and_then(uuid_at))
}

/// The users in a transit set or list (`{"#set": […]}` or `[…]`).
fn uuid_set(v: &Value) -> Vec<Uuid> {
    let list = v["#set"].as_array().or_else(|| v.as_array());
    list.map(|l| l.iter().filter_map(uuid_at).collect()).unwrap_or_default()
}

// ---------------------------------------------------------------------------
// Making notifications

struct Draft {
    user: Uuid,
    reason: &'static str,
    item: Uuid,
    board: Option<Uuid>,
    comment: Option<Uuid>,
    thread: Option<Uuid>,
    excerpt: String,
}

async fn is_member(db: &PgPool, workspace: Uuid, user: Uuid) -> bool {
    matches!(ws::role(db, workspace, user).await, Ok(Some(_)))
}

async fn team_members(db: &PgPool, workspace: Uuid, team: Uuid) -> Vec<Uuid> {
    sqlx::query_scalar("SELECT tm.user_id FROM team_members tm JOIN teams t USING (team_id) WHERE tm.team_id = $1 AND t.workspace_id = $2")
        .bind(team)
        .bind(workspace)
        .fetch_all(db)
        .await
        .unwrap_or_default()
}

/// Called by `items::write` with each written item and what it was before
/// (its data and whether it was live), after the write committed.
pub async fn after_write(
    db: &PgPool,
    hub: &Hub,
    workspace: Uuid,
    actor: Uuid,
    changes: &[(&Item, Option<&(String, bool)>)],
) -> ApiResult<()> {
    let mut drafts: Vec<Draft> = vec![];
    for (item, before) in changes {
        // Only comments and tasks notify (the rest isn't decoded).
        if item.deleted.is_some() || !matches!(item.item_type.as_str(), "comment" | "task") {
            continue;
        }
        let data = transit::decode(&item.data);
        let old = before.filter(|(_, live)| *live).map(|(d, _)| transit::decode(d));
        match item.item_type.as_str() {
            "comment" => {
                comment_drafts(db, workspace, item, &data, old.as_ref(), &mut drafts).await?;
                crate::notify_mail::after_comment_write(db, workspace, actor, item.item_id, item.parent_id, &data, old.as_ref()).await;
            }
            "task" => {
                let assigned = uuid_at(&data[":assigned-to"]);
                let was = old.as_ref().and_then(|o| uuid_at(&o[":assigned-to"]));
                if let Some(u) = assigned.filter(|u| Some(*u) != was && *u != actor) {
                    drafts.push(Draft {
                        user: u,
                        reason: "assignment",
                        item: item.item_id,
                        board: board_of_task(db, item).await,
                        comment: None,
                        thread: None,
                        excerpt: item.title.clone(),
                    });
                }
            }
            _ => {}
        }
    }
    let mut told = BTreeSet::new();
    for d in drafts {
        if d.user == actor || !is_member(db, workspace, d.user).await {
            continue;
        }
        // Nobody is told of what they can't see (a private team's board).
        if let Some(audience) = crate::teams::private_audience(db, d.board.unwrap_or(d.item)).await? {
            if !audience.contains(&d.user) {
                continue;
            }
        }
        let done = sqlx::query(
            "INSERT INTO notifications (notification_id, workspace_id, user_id, reason, actor_id, item_id, board_id, comment_id, thread_id, excerpt)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) ON CONFLICT DO NOTHING",
        )
        .bind(Uuid::new_v4())
        .bind(workspace)
        .bind(d.user)
        .bind(d.reason)
        .bind(actor)
        .bind(d.item)
        .bind(d.board)
        .bind(d.comment)
        .bind(d.thread)
        .bind(d.excerpt.chars().take(300).collect::<String>())
        .execute(db)
        .await?;
        if done.rows_affected() > 0 {
            told.insert(d.user);
        }
    }
    for u in told {
        hub.publish(u, Event::Account { event: "notifications".into(), workspace_id: Some(workspace) });
    }
    Ok(())
}

/// The board a task card belongs to: its container's parent.
async fn board_of_task(db: &PgPool, task: &Item) -> Option<Uuid> {
    let container = task.parent_id?;
    sqlx::query_scalar("SELECT parent_id FROM items WHERE item_id = $1").bind(container).fetch_optional(db).await.ok()?.flatten()
}

async fn comment_drafts(
    db: &PgPool,
    workspace: Uuid,
    item: &Item,
    data: &Value,
    old: Option<&Value>,
    out: &mut Vec<Draft>,
) -> ApiResult<()> {
    let excerpt = plain_text(&data[":content"]);
    let attached = attached_id(&data[":attached-to-id"]);
    let board = item.parent_id;
    // What the comment is attached to: another comment makes it a reply.
    let target: Option<Item> = match attached {
        Some(a) => items::get(db, a).await.ok(),
        None => None,
    };
    let reply_to = target.as_ref().filter(|t| t.item_type == "comment");
    let thread = reply_to.map(|t| t.item_id).unwrap_or(item.item_id);
    let object = match (&target, reply_to) {
        (_, Some(root)) => attached_id(&transit::decode(&root.data)[":attached-to-id"]).unwrap_or(thread),
        (Some(t), None) => t.item_id,
        _ => board.unwrap_or(item.item_id),
    };
    let (users, teams) = mentions(&data[":content"]);
    let (old_users, old_teams) = old.map(|o| mentions(&o[":content"])).unwrap_or_default();
    let mut mentioned: BTreeSet<Uuid> = users.difference(&old_users).copied().collect();
    for t in teams.difference(&old_teams) {
        mentioned.extend(team_members(db, workspace, *t).await);
    }
    let draft = |user: Uuid, reason: &'static str| Draft {
        user,
        reason,
        item: object,
        board,
        comment: Some(item.item_id),
        thread: Some(thread),
        excerpt: excerpt.clone(),
    };
    for u in &mentioned {
        out.push(draft(*u, "mention"));
    }
    // Replies and comments tell people once, when the comment is new.
    if old.is_some() {
        return Ok(());
    }
    if let Some(root) = reply_to {
        // The thread's participants: who started it and who replied.
        let mut people = BTreeSet::new();
        people.extend(uuid_at(&transit::decode(&root.data)[":user-id"]));
        let rows: Vec<String> = sqlx::query_scalar("SELECT data FROM items WHERE parent_id = $1 AND workspace_id = $2 AND item_type = 'comment' AND deleted IS NULL")
            .bind(root.parent_id)
            .bind(root.workspace_id)
            .fetch_all(db)
            .await?;
        for d in rows {
            let d = transit::decode(&d);
            if uuid_at(&d[":attached-to-id"]) == Some(root.item_id) {
                people.extend(uuid_at(&d[":user-id"]));
            }
        }
        for u in people.difference(&mentioned) {
            out.push(draft(*u, "reply"));
        }
    } else if let Some(t) = target.as_ref().filter(|t| t.item_type == "task") {
        // A comment on a task: the people following it.
        for u in uuid_set(&transit::decode(&t.data)[":follower-ids"]) {
            if !mentioned.contains(&u) {
                out.push(draft(u, "comment"));
            }
        }
    }
    // The people who follow the board get every new comment (a reply or a task's
    // comment that already told them keeps its one notification).
    if let Some(b) = board {
        let followers: Vec<Uuid> = sqlx::query_scalar("SELECT user_id FROM board_follows WHERE board_id = $1").bind(b).fetch_all(db).await?;
        for u in followers {
            if !mentioned.contains(&u) && !out.iter().any(|d| d.user == u && d.comment == Some(item.item_id)) {
                out.push(draft(u, "comment"));
            }
        }
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// The actions

type Row = (Uuid, String, Option<Uuid>, Uuid, Option<Uuid>, Option<Uuid>, Option<Uuid>, String, DateTime<Utc>, Option<DateTime<Utc>>);

const COLUMNS: &str = "n.notification_id, n.reason, n.actor_id, n.item_id, n.board_id, n.comment_id, n.thread_id, n.excerpt, n.created, n.read";

async fn describe(db: &PgPool, rows: Vec<Row>) -> ApiResult<Vec<Value>> {
    let mut out = vec![];
    for (id, reason, actor, item, board, comment, thread, excerpt, created, read) in rows {
        let actor_json = match actor {
            Some(a) => {
                let name: Option<String> = sqlx::query_scalar("SELECT name FROM users WHERE user_id = $1").bind(a).fetch_optional(db).await?;
                json!([{ "user-id": a, "name": name.unwrap_or_default() }])
            }
            None => json!([]),
        };
        let target = title_of(db, item).await?;
        let board_title = match board {
            Some(b) => title_of(db, b).await?.map(|t| t.0),
            None => None,
        };
        out.push(json!({
            "notification-id": id,
            "notification-reason": reason,
            "actors": actor_json,
            "item-id": item,
            "item-type": target.as_ref().map(|t| t.1.clone()),
            "title": target.as_ref().map(|t| t.0.clone()),
            "board-id": board,
            "board-title": board_title,
            "comment-id": comment,
            "thread-id": thread,
            "excerpt": excerpt,
            "created": created.timestamp_millis(),
            "read": read.is_some(),
            // A notification whose target was deleted can't be opened.
            "removed": target.is_none(),
        }));
    }
    Ok(out)
}

async fn title_of(db: &PgPool, id: Uuid) -> ApiResult<Option<(String, String)>> {
    Ok(sqlx::query_as("SELECT title, item_type FROM items WHERE item_id = $1 AND deleted IS NULL").bind(id).fetch_optional(db).await?)
}

async fn counts(db: &PgPool, w: Uuid, me: Uuid) -> ApiResult<(i64, i64)> {
    let hidden: Vec<Uuid> = crate::teams::hidden_items(db, w, me).await?.into_iter().collect();
    Ok(sqlx::query_as(
        "SELECT count(*), count(*) FILTER (WHERE read IS NULL) FROM notifications
         WHERE workspace_id = $1 AND user_id = $2 AND deleted IS NULL AND (reason = 'share' OR NOT (item_id = ANY($3) OR board_id = ANY($3)))",
    )
    .bind(w)
    .bind(me)
    .bind(hidden)
    .fetch_one(db)
    .await?)
}

fn ids(p: &Value, key: &str) -> ApiResult<Vec<Uuid>> {
    Ok(opt::<Vec<Uuid>>(p, key)?.unwrap_or_default())
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    Ok(match action {
        "notifications.list" => {
            // Newest first, a page at a time: `cursor` is the `created` (ms) of
            // the last one seen.
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let limit: i64 = opt::<i64>(p, "limit")?.unwrap_or(100).clamp(1, 200);
            let before: Option<i64> = match opt(p, "cursor")? {
                Some(c) => Some(c),
                None => opt(p, "created-before")?,
            };
            let before: Option<DateTime<Utc>> = before.and_then(|ms| Utc.timestamp_millis_opt(ms).single());
            let rows: Vec<Row> = sqlx::query_as(&format!(
                "SELECT {COLUMNS} FROM notifications n WHERE n.workspace_id = $1 AND n.user_id = $2 AND n.deleted IS NULL
                 AND ($3::timestamptz IS NULL OR n.created < $3) AND (n.reason = 'share' OR NOT (n.item_id = ANY($5) OR n.board_id = ANY($5)))
                 ORDER BY n.created DESC LIMIT $4"
            ))
            .bind(w)
            .bind(me)
            .bind(before)
            .bind(limit + 1)
            .bind(crate::teams::hidden_items(db, w, me).await?.into_iter().collect::<Vec<Uuid>>())
            .fetch_all(db)
            .await?;
            let more = rows.len() as i64 > limit;
            let rows: Vec<Row> = rows.into_iter().take(limit as usize).collect();
            let cursor = rows.last().map(|r| r.8.timestamp_millis());
            let (total, unread) = counts(db, w, me).await?;
            json!({ "notifications": describe(db, rows).await?, "total-count": total, "unread-count": unread,
                    "has-more?": more, "cursor": cursor })
        }
        "notifications.get" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let rows: Vec<Row> = sqlx::query_as(&format!(
                "SELECT {COLUMNS} FROM notifications n WHERE n.workspace_id = $1 AND n.user_id = $2 AND n.notification_id = ANY($3)
                 AND (n.reason = 'share' OR NOT (n.item_id = ANY($4) OR n.board_id = ANY($4))) ORDER BY n.created DESC"
            ))
            .bind(w)
            .bind(me)
            .bind(ids(p, "notification-ids")?)
            .bind(crate::teams::hidden_items(db, w, me).await?.into_iter().collect::<Vec<Uuid>>())
            .fetch_all(db)
            .await?;
            let (total, unread) = counts(db, w, me).await?;
            json!({ "notifications": describe(db, rows).await?, "total-count": total, "unread-count": unread })
        }
        "notifications.set-read" => {
            // `flag` false marks them unread; `all?` is every notification of the workspace.
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let read = opt::<bool>(p, "flag")?.unwrap_or(true);
            let all = opt::<bool>(p, "all?")?.unwrap_or(false);
            sqlx::query(
                "UPDATE notifications SET read = CASE WHEN $4 THEN COALESCE(read, now()) END
                 WHERE workspace_id = $1 AND user_id = $2 AND ($5 OR notification_id = ANY($3))",
            )
            .bind(w)
            .bind(me)
            .bind(ids(p, "notification-ids")?)
            .bind(read)
            .bind(all)
            .execute(db)
            .await?;
            let (total, unread) = counts(db, w, me).await?;
            json!({ "total-count": total, "unread-count": unread })
        }
        "notifications.delete" | "notifications.undelete" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let delete = action == "notifications.delete";
            let all = delete && opt::<bool>(p, "all?")?.unwrap_or(false);
            sqlx::query(
                "UPDATE notifications SET deleted = CASE WHEN $4 THEN now() END
                 WHERE workspace_id = $1 AND user_id = $2 AND ($5 OR notification_id = ANY($3))",
            )
            .bind(w)
            .bind(me)
            .bind(ids(p, "notification-ids")?)
            .bind(delete)
            .bind(all)
            .execute(db)
            .await?;
            let (total, unread) = counts(db, w, me).await?;
            json!({ "total-count": total, "unread-count": unread })
        }
        "notifications.follow-board" => {
            // `flag` false stops following (the comments panel's switch).
            let board: Uuid = get(p, "board-id")?;
            let item = items::get(db, board).await?;
            if item.item_type != "file" {
                return Err(ApiError::BadRequest("a board".into()));
            }
            crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
            let follow = opt::<bool>(p, "flag")?.unwrap_or(true);
            if follow {
                sqlx::query("INSERT INTO board_follows (board_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING").bind(board).bind(me).execute(db).await?;
            } else {
                sqlx::query("DELETE FROM board_follows WHERE board_id = $1 AND user_id = $2").bind(board).bind(me).execute(db).await?;
            }
            json!({ "board-id": board, "following?": follow })
        }
        "notifications.get-followed-boards" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let ids: Vec<Uuid> = sqlx::query_scalar(
                "SELECT f.board_id FROM board_follows f JOIN items i ON i.item_id = f.board_id WHERE f.user_id = $1 AND i.workspace_id = $2 AND i.deleted IS NULL",
            )
            .bind(me)
            .bind(w)
            .fetch_all(db)
            .await?;
            let hidden = crate::teams::hidden_items(db, w, me).await?;
            let ids: Vec<Uuid> = ids.into_iter().filter(|b| !hidden.contains(b)).collect();
            json!({ "board-ids": ids })
        }
        "items.comments.recipients" => {
            // Who a comment on `item-id` (an object, a task, or a comment of
            // a thread) may mention: the workspace's members and teams and the
            // thread's participants. A guest of a shared board gets only the
            // participants.
            let id: Uuid = get(p, "item-id")?;
            let item = items::get(db, id).await?;
            crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
            recipients(st, user, &item, "").await?
        }
        "items.list-mention-suggestions" => {
            let id: Uuid = get(p, "item-id")?;
            let item = items::get(db, id).await?;
            crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
            let text: String = opt(p, "search-text")?.unwrap_or_default();
            let limit: usize = opt::<usize>(p, "limit")?.unwrap_or(20).min(100);
            let self_first = opt::<bool>(p, "self-first?")?.unwrap_or(false);
            let r = recipients(st, user, &item, &text).await?;
            let mut all: Vec<Value> = vec![];
            all.extend(r["members"].as_array().cloned().unwrap_or_default());
            all.extend(r["teams"].as_array().cloned().unwrap_or_default());
            let q = text.trim().to_lowercase();
            let participants: Vec<Value> = r["participant-ids"].as_array().cloned().unwrap_or_default();
            let score = |s: &Value| -> i32 {
                let name = s["name"].as_str().unwrap_or("").to_lowercase();
                let words_start = name.split_whitespace().any(|w| w.starts_with(&q));
                (if q.is_empty() { 0 } else if name.starts_with(&q) { 30 } else if words_start { 20 } else { 10 })
                    + if participants.contains(&s["user-id"]) { 10 } else { 0 }
                    + if self_first && s["user-id"] == json!(me) { 100 } else { 0 }
            };
            all.sort_by_key(|s| (-score(s), s["name"].as_str().unwrap_or("").to_lowercase()));
            all.truncate(limit);
            json!({ "suggestions": all })
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

/// The people and teams `user` may mention in a comment on `item`, whose
/// name or email contains `text` (all of them when it is empty).
async fn recipients(st: &AppState, user: &CurrentUser, item: &Item, text: &str) -> ApiResult<Value> {
    let db = &st.db;
    let q = format!("%{}%", text.trim().to_lowercase().replace('\\', "\\\\").replace('%', "\\%").replace('_', "\\_"));
    // The thread: the first comment, when `item` is a comment of one.
    let mut people: BTreeSet<Uuid> = BTreeSet::new();
    // The task commented on, whose followers a comment tells.
    let mut task: Option<Item> = (item.item_type == "task").then(|| item.clone());
    if item.item_type == "comment" {
        let d = transit::decode(&item.data);
        let root = match uuid_at(&d[":attached-to-id"]) {
            Some(a) => items::get(db, a).await.ok().filter(|r| r.item_type == "comment"),
            None => None,
        }
        .unwrap_or_else(|| item.clone());
        people.extend(uuid_at(&transit::decode(&root.data)[":user-id"]));
        if let Some(a) = attached_id(&transit::decode(&root.data)[":attached-to-id"]) {
            task = items::get(db, a).await.ok().filter(|t| t.item_type == "task");
        }
        for r in items::children(db, root.parent_id.unwrap_or(root.item_id)).await? {
            if r.item_type == "comment" {
                let rd = transit::decode(&r.data);
                if uuid_at(&rd[":attached-to-id"]) == Some(root.item_id) {
                    people.extend(uuid_at(&rd[":user-id"]));
                }
            }
        }
    }
    // Who a new comment there tells: the thread's people, and a task's followers.
    let mut notified = people.clone();
    if let Some(t) = &task {
        notified.extend(uuid_set(&transit::decode(&t.data)[":follower-ids"]));
    }
    let member = is_member(db, item.workspace_id, user.user_id).await;
    let members: Vec<(Uuid, String, String)> = if member {
        sqlx::query_as(
            "SELECT u.user_id, u.name, u.email FROM members m JOIN users u USING (user_id)
             WHERE m.workspace_id = $1 AND (lower(u.name) LIKE $2 OR lower(u.email) LIKE $2) ORDER BY u.name",
        )
        .bind(item.workspace_id)
        .bind(&q)
        .fetch_all(db)
        .await?
    } else {
        // A guest sees who has written in the thread, not the workspace.
        let ids: Vec<Uuid> = people.iter().copied().collect();
        sqlx::query_as("SELECT user_id, name, email FROM users WHERE user_id = ANY($1) AND (lower(name) LIKE $2 OR lower(email) LIKE $2) ORDER BY name")
            .bind(ids)
            .bind(&q)
            .fetch_all(db)
            .await?
    };
    // A comment in a private team's board mentions its members only, and no team.
    let audience = crate::teams::private_audience(db, item.item_id).await?;
    let members: Vec<(Uuid, String, String)> = match &audience {
        Some(a) => members.into_iter().filter(|m| a.contains(&m.0)).collect(),
        None => members,
    };
    let teams: Vec<(Uuid, String, i64)> = if member && audience.is_none() {
        sqlx::query_as(
            "SELECT t.team_id, t.name, count(tm.user_id) FROM teams t LEFT JOIN team_members tm USING (team_id)
             WHERE t.workspace_id = $1 AND lower(t.name) LIKE $2 GROUP BY t.team_id ORDER BY t.name",
        )
        .bind(item.workspace_id)
        .bind(&q)
        .fetch_all(db)
        .await?
    } else {
        vec![]
    };
    Ok(json!({
        "members": members.into_iter().map(|(id, name, email)| json!({"kind": "user", "user-id": id, "name": name, "email": email})).collect::<Vec<_>>(),
        "teams": teams.into_iter().map(|(id, name, n)| json!({"kind": "team", "team-id": id, "name": name, "member-count": n})).collect::<Vec<_>>(),
        "participant-ids": people,
        "notified-ids": notified,
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mentions_are_the_ref_marks_of_the_content() {
        let u = Uuid::new_v4();
        let t = Uuid::new_v4();
        let content = json!([[":p", "Hi ", [":ref", {":user-id": u.to_string()}, "@Ann"], " and ", [":ref", {":team-id": t.to_string()}, "@Design"]], [":p"]]);
        let (users, teams) = mentions(&content);
        assert_eq!(users.into_iter().collect::<Vec<_>>(), vec![u]);
        assert_eq!(teams.into_iter().collect::<Vec<_>>(), vec![t]);
        assert_eq!(plain_text(&content), "Hi @Ann and @Design\n");
    }
}

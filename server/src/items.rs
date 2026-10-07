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
}

/// An item as a client writes it.
#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub struct ItemWrite {
    pub item_id: Uuid,
    pub parent_id: Option<Uuid>,
    pub item_type: String,
    pub data: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub deleted: bool,
}

/// Item types a client may write into a workspace.
const WRITABLE_TYPES: &[&str] = &[
    "folder", "file", "object", "block", "section", "trash", "task-container", "task", "tag", "multipage", "user-item", "comment", "template", "timer", "theme",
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
    write_unchecked(db, hub, workspace, user, items, origin).await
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
    let mut tx = db.begin().await?;
    let last: i64 = sqlx::query_scalar(
        "UPDATE workspaces SET last_stag = last_stag + $2 WHERE workspace_id = $1 AND deleted IS NULL AND suspended IS NULL RETURNING last_stag",
    )
    .bind(workspace)
    .bind(items.len() as i64)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    let first = last - items.len() as i64 + 1;
    let mut out = Vec::with_capacity(items.len());
    // What each comment and task was before this write, for notifications.
    let mut before: Vec<Option<(String, bool)>> = Vec::with_capacity(items.len());
    for (i, it) in items.into_iter().enumerate() {
        // An item can't move between workspaces. (What it was matters only
        // to the notifications of comments and tasks: other items' data
        // isn't read back.)
        let notifying = matches!(it.item_type.as_str(), "comment" | "task");
        let other: Option<(Uuid, Option<String>, Option<DateTime<Utc>>)> =
            sqlx::query_as("SELECT workspace_id, CASE WHEN $2 THEN data END, deleted FROM items WHERE item_id = $1")
                .bind(it.item_id)
                .bind(notifying)
                .fetch_optional(&mut *tx)
                .await?;
        if other.as_ref().is_some_and(|(w, _, _)| *w != workspace) {
            return Err(ApiError::Forbidden("item belongs to another workspace".into()));
        }
        before.push(other.map(|(_, data, deleted)| (data.unwrap_or_default(), deleted.is_none())));
        let row: Item = sqlx::query_as(
            "INSERT INTO items (item_id, workspace_id, parent_id, item_type, data, title, stag, created_by, deleted)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8, CASE WHEN $9 THEN now() END)
             ON CONFLICT (item_id) DO UPDATE SET
               parent_id = EXCLUDED.parent_id, item_type = EXCLUDED.item_type, data = EXCLUDED.data,
               title = EXCLUDED.title, stag = EXCLUDED.stag, updated = now(),
               deleted = CASE WHEN $9 THEN COALESCE(items.deleted, now()) END
             RETURNING item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted",
        )
        .bind(it.item_id)
        .bind(workspace)
        .bind(it.parent_id)
        .bind(&it.item_type)
        .bind(&it.data)
        .bind(&it.title)
        .bind(first + i as i64)
        .bind(user)
        .bind(it.deleted)
        .fetch_one(&mut *tx)
        .await?;
        // The board's log (history mode): objects and boards.
        let board = match row.item_type.as_str() {
            "object" | "block" => row.parent_id,
            "file" => Some(row.item_id),
            _ => None,
        };
        if let Some(board) = board {
            sqlx::query(
                "INSERT INTO item_log (workspace_id, ktag, board_id, item_id, parent_id, item_type, data, title, created, updated, deleted, user_id)
                 VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12)",
            )
            .bind(workspace)
            .bind(row.stag)
            .bind(board)
            .bind(row.item_id)
            .bind(row.parent_id)
            .bind(&row.item_type)
            .bind(&row.data)
            .bind(&row.title)
            .bind(row.created)
            .bind(row.updated)
            .bind(row.deleted)
            .bind(user)
            .execute(&mut *tx)
            .await?;
        }
        out.push(row);
    }
    // Where each item lies, so that each connection decides whether it may
    // hear of it without asking the database (see ws). (Before the commit,
    // so that the next write, waiting on this one's stag, publishes after it.)
    let parents: Vec<Uuid> = {
        let mut p: Vec<Uuid> = out.iter().filter_map(|i| i.parent_id).collect();
        p.sort();
        p.dedup();
        p
    };
    let above = crate::sharing::lineages(&mut *tx, &parents).await?;
    let lineage = out
        .iter()
        .map(|i| match i.parent_id {
            None => vec![i.item_id],
            Some(p) => above.get(&p).map(|l| std::iter::once(i.item_id).chain(l.iter().copied()).collect()).unwrap_or_default(),
        })
        .collect();
    tx.commit().await?;
    hub.publish_with(workspace, Event::Items { stag: last, items: out.clone(), origin }, lineage);
    // Mentions, replies and assignments notify the people they name. A failure
    // here must not fail the write that already committed.
    let changes: Vec<(&Item, Option<&(String, bool)>)> = out.iter().zip(before.iter()).map(|(i, b)| (i, b.as_ref())).collect();
    if let Err(e) = crate::notifications::after_write(db, hub, workspace, user, &changes).await {
        eprintln!("notifications: {e}");
    }
    Ok(out)
}

/// Forgets the history older than `days`: every change superseded by a newer
/// one of the same item, and the old tombstones of deleted items. The newest
/// version of each live item is always kept, so a board's history still
/// starts from a complete state. Returns the rows removed.
pub async fn purge_log(db: &PgPool, days: u32) -> ApiResult<u64> {
    let cutoff = Utc::now() - chrono::Duration::days(days as i64);
    let mut removed = 0;
    for sql in [
        "DELETE FROM item_log WHERE ctid IN (
             SELECT l.ctid FROM item_log l WHERE l.updated < $1 AND EXISTS (
                 SELECT 1 FROM item_log n WHERE n.workspace_id = l.workspace_id AND n.item_id = l.item_id AND n.ktag > l.ktag)
             LIMIT 5000)",
        "DELETE FROM item_log WHERE ctid IN (SELECT ctid FROM item_log WHERE updated < $1 AND deleted IS NOT NULL LIMIT 5000)",
    ] {
        loop {
            let n = sqlx::query(sql).bind(cutoff).execute(db).await?.rows_affected();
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
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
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
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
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
        "SELECT item_id, workspace_id, parent_id, item_type, data, title, stag, created, updated, deleted
         FROM items WHERE parent_id = $1 AND deleted IS NULL",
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
    let item = |(ktag, _, item_id, parent_id, item_type, data, title, created, updated, deleted, workspace_id): Version| Item {
        item_id, workspace_id, parent_id, item_type, data, title, stag: ktag, created, updated, deleted,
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
mod tests {
    use super::*;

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
        let removed = purge_log(&db, 30).await.unwrap();
        assert!(removed >= 3);
        let left: Vec<i64> = sqlx::query_scalar("SELECT ktag FROM item_log WHERE workspace_id = $1 ORDER BY ktag").bind(w).fetch_all(&db).await.unwrap();
        assert_eq!(left, vec![3], "the newest version of the live item stays");
        sqlx::query("DELETE FROM workspaces WHERE workspace_id = $1").bind(w).execute(&db).await.unwrap();
    }
}

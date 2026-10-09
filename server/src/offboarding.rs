//! Offboarding (the original's user offboarding): a workspace may name an
//! offboarding folder (Security settings, `user-offboarding` {enabled?,
//! parent-id}). When a member leaves or is removed, what is in their
//! private section moves into a folder of their own there ("<name>'s
//! files"): now, after 72 hours, or never — the remove dialog's choice
//! (`offboarding-delay` move-now, move-later, leave-files; someone leaving
//! by themselves gets move-later). Without an offboarding folder nothing
//! moves: their section stays in the workspace, hidden from everyone.
//!
//! A move that is waiting is cancelled when they come back. Admins see the
//! waiting moves (`workspace.list-offboarding-moves`) and can run one now
//! or cancel it.

use std::time::Duration;

use chrono::{DateTime, Utc};
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::items::{self, ItemWrite};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// How long move-later waits.
pub const LATER_HOURS: i64 = 72;

pub fn handles(action: &str) -> bool {
    matches!(action, "workspace.list-offboarding-moves" | "workspace.run-offboarding-move" | "workspace.cancel-offboarding-move")
}

/// The workspace's offboarding folder, when offboarding is on.
pub async fn folder(db: &PgPool, w: Uuid) -> ApiResult<Option<Uuid>> {
    let settings: Option<Value> = sqlx::query_scalar("SELECT settings FROM workspaces WHERE workspace_id = $1").bind(w).fetch_optional(db).await?;
    let off = settings.map(|s| s["user-offboarding"].clone()).unwrap_or_default();
    if off["enabled?"].as_bool() != Some(true) {
        return Ok(None);
    }
    Ok(off["parent-id"].as_str().and_then(|s| s.parse().ok()))
}

/// Checks a folder chosen for offboarding: a folder or section of `w` that
/// every admin can see (not inside a private section or private team).
pub async fn check_folder(db: &PgPool, w: Uuid, admin: Uuid, id: Uuid) -> ApiResult<()> {
    let item = items::get(db, id).await.map_err(|_| ApiError::BadRequest("data: user-offboarding parent-id".into()))?;
    if item.workspace_id != w || item.deleted.is_some() || !["folder", "section"].contains(&item.item_type.as_str()) {
        return Err(ApiError::BadRequest("the offboarding folder must be a folder or section of this workspace".into()));
    }
    let lineage = crate::sharing::lineage(db, id).await?;
    let private: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM private_sections WHERE section_id = ANY($1))
             OR EXISTS (SELECT 1 FROM teams WHERE private AND section_id = ANY($1))",
    )
    .bind(&lineage)
    .fetch_one(db)
    .await?;
    if private || crate::teams::hidden_items(db, w, admin).await?.contains(&id) {
        return Err(ApiError::BadRequest("the offboarding folder can't be private".into()));
    }
    Ok(())
}

/// After `user` left `w` (or was removed by `by`): schedules the move of
/// their private section, as `delay` says (or move-later).
pub async fn schedule(st: &AppState, w: Uuid, user: Uuid, by: Uuid, delay: Option<&str>) -> ApiResult<Value> {
    let db = &st.db;
    let Some(_) = folder(db, w).await? else { return Ok(json!({ "offboarding": "off" })) };
    let delay = delay.map(|d| d.trim_start_matches(':')).unwrap_or("move-later");
    if delay == "leave-files" {
        return Ok(json!({ "offboarding": "leave-files" }));
    }
    let section: Option<Uuid> = sqlx::query_scalar("SELECT section_id FROM private_sections WHERE workspace_id = $1 AND user_id = $2")
        .bind(w)
        .bind(user)
        .fetch_optional(db)
        .await?;
    let Some(section) = section else { return Ok(json!({ "offboarding": "nothing" })) };
    let due = if delay == "move-now" { Utc::now() } else { Utc::now() + chrono::Duration::hours(LATER_HOURS) };
    let id = Uuid::new_v4();
    // One move waiting per person and workspace.
    sqlx::query("UPDATE offboarding_moves SET cancelled = now() WHERE workspace_id = $1 AND user_id = $2 AND done IS NULL AND cancelled IS NULL")
        .bind(w)
        .bind(user)
        .execute(db)
        .await?;
    sqlx::query("INSERT INTO offboarding_moves (move_id, workspace_id, user_id, section_id, requested_by, due) VALUES ($1, $2, $3, $4, $5, $6)")
        .bind(id)
        .bind(w)
        .bind(user)
        .bind(section)
        .bind(by)
        .bind(due)
        .execute(db)
        .await?;
    if delay == "move-now" {
        run_move(st, id).await?;
    }
    Ok(json!({ "offboarding": delay, "move-id": id, "due": due }))
}

/// Cancels the moves waiting for `user` in the workspaces they are in again.
pub async fn cancel_for_member(db: &PgPool, user: Uuid) -> ApiResult<()> {
    sqlx::query(
        "UPDATE offboarding_moves o SET cancelled = now() WHERE o.user_id = $1 AND o.done IS NULL AND o.cancelled IS NULL
           AND EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = o.workspace_id AND m.user_id = $1)",
    )
    .bind(user)
    .execute(db)
    .await?;
    Ok(())
}

/// Moves what is in the private section of move `id` into a new folder in
/// the offboarding folder (or, if that is gone, the shared section).
async fn run_move(st: &AppState, id: Uuid) -> ApiResult<Option<Uuid>> {
    let db = &st.db;
    let mut tx = db.begin().await?;
    let row: Option<(Uuid, Uuid, Uuid, Option<Uuid>)> = sqlx::query_as(
        "SELECT workspace_id, user_id, section_id, requested_by FROM offboarding_moves
         WHERE move_id = $1 AND done IS NULL AND cancelled IS NULL FOR UPDATE SKIP LOCKED",
    )
    .bind(id)
    .fetch_optional(&mut *tx)
    .await?;
    let Some((w, user, section, by)) = row else { return Ok(None) };
    // Back in the workspace: their files stay theirs.
    if ws::role(db, w, user).await?.is_some() {
        sqlx::query("UPDATE offboarding_moves SET cancelled = now() WHERE move_id = $1").bind(id).execute(&mut *tx).await?;
        tx.commit().await?;
        return Ok(None);
    }
    let target = match folder(db, w).await? {
        Some(f) if items::get(db, f).await.map(|i| i.deleted.is_none() && i.workspace_id == w).unwrap_or(false) => f,
        _ => {
            let shared: Option<Uuid> = sqlx::query_scalar(
                "SELECT i.item_id FROM items i WHERE i.workspace_id = $1 AND i.item_type = 'section' AND i.parent_id = i.workspace_id
                   AND i.deleted IS NULL AND NOT EXISTS (SELECT 1 FROM teams t WHERE t.section_id = i.item_id)
                   AND NOT EXISTS (SELECT 1 FROM private_sections p WHERE p.section_id = i.item_id) ORDER BY i.stag LIMIT 1",
            )
            .bind(w)
            .fetch_optional(db)
            .await?;
            match shared {
                Some(s) => s,
                None => return Ok(None),
            }
        }
    };
    let name: String = sqlx::query_scalar("SELECT coalesce(nullif(name, ''), email) FROM users WHERE user_id = $1")
        .bind(user)
        .fetch_optional(db)
        .await?
        .unwrap_or_else(|| "A former member".into());
    let new_folder = Uuid::new_v4();
    let title = format!("{name}'s files");
    let mut writes = vec![ItemWrite { restore: false,
        item_id: new_folder,
        parent_id: Some(target),
        item_type: "folder".into(),
        data: json!({ "title": title }).to_string(),
        title: title.clone(),
        deleted: false,
    }];
    for child in items::children(db, section).await? {
        writes.push(ItemWrite { restore: false,
            item_id: child.item_id,
            parent_id: Some(new_folder),
            item_type: child.item_type,
            data: child.data,
            title: child.title,
            deleted: false,
        });
    }
    items::write_unchecked(db, &st.hub, w, by.unwrap_or(user), writes, None).await?;
    sqlx::query("UPDATE offboarding_moves SET done = now(), folder_id = $2 WHERE move_id = $1").bind(id).bind(new_folder).execute(&mut *tx).await?;
    tx.commit().await?;
    // What was hidden is everyone's now: open pages read the workspace again.
    let members: Vec<Uuid> = sqlx::query_scalar("SELECT user_id FROM members WHERE workspace_id = $1").bind(w).fetch_all(db).await?;
    for m in members {
        st.hub.publish(m, Event::Account { event: "team-access".into(), workspace_id: Some(w) });
    }
    tracing::info!(workspace = %w, %user, folder = %new_folder, "offboarding moved a private section");
    Ok(Some(new_folder))
}

/// Runs the moves that are due.
pub async fn run_due(st: &AppState, now: DateTime<Utc>) -> ApiResult<usize> {
    let due: Vec<Uuid> = sqlx::query_scalar("SELECT move_id FROM offboarding_moves WHERE done IS NULL AND cancelled IS NULL AND due <= $1 ORDER BY due LIMIT 50")
        .bind(now)
        .fetch_all(&st.db)
        .await?;
    let mut n = 0;
    for id in due {
        if run_move(st, id).await?.is_some() {
            n += 1;
        }
    }
    Ok(n)
}

/// Checks for due moves every minute.
pub fn spawn_worker(st: AppState) {
    tokio::spawn(async move {
        loop {
            if let Err(e) = run_due(&st, Utc::now()).await {
                tracing::warn!(error = %e, "offboarding pass failed");
            }
            tokio::time::sleep(Duration::from_secs(60)).await;
        }
    });
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let id_param = |k: &str| p[k].as_str().and_then(|s| s.parse::<Uuid>().ok()).ok_or_else(|| ApiError::BadRequest(format!("{k} is required")));
    Ok(match action {
        "workspace.list-offboarding-moves" => {
            let w = id_param("workspace-id")?;
            ws::require(db, w, user, Role::Admin).await?;
            let rows: Vec<(Uuid, Uuid, String, DateTime<Utc>, Option<DateTime<Utc>>, Option<Uuid>)> = sqlx::query_as(
                "SELECT o.move_id, o.user_id, coalesce(nullif(u.name, ''), u.email, ''), o.due, o.done, o.folder_id
                   FROM offboarding_moves o LEFT JOIN users u USING (user_id)
                  WHERE o.workspace_id = $1 AND o.cancelled IS NULL ORDER BY o.created DESC LIMIT 100",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows
                .into_iter()
                .map(|(id, u, name, due, done, folder)| json!({ "move-id": id, "user-id": u, "name": name, "due": due, "done": done, "folder-id": folder }))
                .collect::<Vec<_>>())
        }
        "workspace.run-offboarding-move" | "workspace.cancel-offboarding-move" => {
            let id = id_param("move-id")?;
            let w: Uuid = sqlx::query_scalar("SELECT workspace_id FROM offboarding_moves WHERE move_id = $1")
                .bind(id)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("move".into()))?;
            ws::require(db, w, user, Role::Admin).await?;
            if action == "workspace.cancel-offboarding-move" {
                sqlx::query("UPDATE offboarding_moves SET cancelled = now() WHERE move_id = $1 AND done IS NULL").bind(id).execute(db).await?;
                json!({})
            } else {
                json!({ "folder-id": run_move(st, id).await? })
            }
        }
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

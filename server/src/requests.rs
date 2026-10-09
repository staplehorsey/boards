//! Asking for access: a viewer asks to become an editor of a workspace, and a
//! person who can't open a board or folder asks for it.
//!
//! Role changes (the original's `workspace.request-role-change`):
//! - `workspace.request-role-change {workspace-id, role?}` → `{}`: a viewer
//!   asks the admins for editor access (`role` is `editor`, the default).
//!   400 `already-editor` for anyone who can already edit. The admins hear it
//!   (account event `role-requests`, and an email with `SMTP_URL` unless
//!   they turned editor role request emails off).
//! - `workspace.get-role-request {workspace-id}` → `{requested}`: whether the
//!   caller has a request waiting.
//! - `workspace.list-role-requests {workspace-id}` (admins) →
//!   `[{user-id, name, email, role, created}]`, oldest first.
//! - `workspace.resolve-role-request {workspace-id, user-id, approve}`
//!   (admins) → `{}`: approving makes the viewer a member (an editor); the
//!   request is gone either way, and the person is emailed with `SMTP_URL`.
//!
//! Access to an item (the original's request-access page):
//! - `items.get-access-info {item-id}` → `{has-access, owners: [name], requested}`
//!   for a signed-in person: who to ask (the workspace's admins) and whether
//!   they asked already.
//! - `items.request-access {item-id, message?}` (up to 250 characters) → `{}`.
//! - `items.list-access-requests {item-id}` (editors of the item) →
//!   `[{request-id, user-id, name, email, message, created}]` still waiting.
//! - `items.resolve-access-request {request-id, approve, role?}` → `{}`:
//!   approving shares the item with the person (`viewer`, or `editor`).

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::account_events;
use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::items;
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "workspace.request-role-change"
            | "workspace.get-role-request"
            | "workspace.list-role-requests"
            | "workspace.resolve-role-request"
            | "items.get-access-info"
            | "items.request-access"
            | "items.list-access-requests"
            | "items.resolve-access-request"
    )
}

const MAX_MESSAGE: usize = 250;

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

/// The people who answer requests in `w`: its owners and admins.
async fn admins(st: &AppState, w: Uuid) -> ApiResult<Vec<(Uuid, String, String)>> {
    Ok(sqlx::query_as(
        "SELECT u.user_id, u.name, u.email FROM members m JOIN users u USING (user_id)
         WHERE m.workspace_id = $1 AND m.role IN ('owner', 'admin') ORDER BY (m.role = 'owner') DESC, u.name",
    )
    .bind(w)
    .fetch_all(&st.db)
    .await?)
}

fn requests_changed(st: &AppState, w: Uuid, kind: &str) {
    st.hub.publish(w, Event::Account { event: kind.into(), workspace_id: Some(w) });
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    Ok(match action {
        "workspace.request-role-change" => {
            let w: Uuid = get(p, "workspace-id")?;
            let role = ws::require(db, w, user, Role::Viewer).await?;
            if role >= Role::Member {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "already-editor", "You can already edit in this workspace.".into()));
            }
            match p.get("role").and_then(Value::as_str).unwrap_or("editor") {
                "editor" | "member" => {}
                other => return Err(ApiError::BadRequest(format!("role: viewers can ask to be an editor, not {other}"))),
            }
            sqlx::query(
                "INSERT INTO role_requests (workspace_id, user_id) VALUES ($1, $2)
                 ON CONFLICT (workspace_id, user_id) DO UPDATE SET created = now()",
            )
            .bind(w)
            .bind(me)
            .execute(db)
            .await?;
            requests_changed(st, w, "role-requests");
            let (name, email, wname): (String, String, String) = sqlx::query_as(
                "SELECT u.name, u.email, w.name FROM users u, workspaces w WHERE u.user_id = $1 AND w.workspace_id = $2",
            )
            .bind(me)
            .bind(w)
            .fetch_one(db)
            .await?;
            let link = format!("{}/?workspace={w}", st.config.public_url);
            crate::notify_mail::notify_admins(
                st,
                w,
                me,
                crate::notify_mail::Pref::RoleRequest,
                &format!("{name} asked for editor access to {wname}"),
                &format!("{name} ({email}) is a viewer of the {wname} workspace on Boards and asked to become an editor. Approve or deny it in the workspace's Members settings."),
                None,
                ("Open Boards", &link),
            )
            .await;
            json!({})
        }
        "workspace.get-role-request" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let requested: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM role_requests WHERE workspace_id = $1 AND user_id = $2)")
                .bind(w)
                .bind(me)
                .fetch_one(db)
                .await?;
            json!({ "requested": requested })
        }
        "workspace.list-role-requests" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Admin).await?;
            let rows: Vec<(Uuid, String, String, String, chrono::DateTime<chrono::Utc>)> = sqlx::query_as(
                "SELECT r.user_id, u.name, u.email, r.role, r.created FROM role_requests r JOIN users u USING (user_id)
                 WHERE r.workspace_id = $1 ORDER BY r.created",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows
                .into_iter()
                .map(|(id, name, email, role, created)| json!({ "user-id": id, "name": name, "email": email,
                    "role": if role == "member" { "editor" } else { role.as_str() }, "created": created }))
                .collect::<Vec<_>>())
        }
        "workspace.resolve-role-request" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Admin).await?;
            let target: Uuid = get(p, "user-id")?;
            let approve: bool = get(p, "approve")?;
            let role: Option<String> = sqlx::query_scalar("DELETE FROM role_requests WHERE workspace_id = $1 AND user_id = $2 RETURNING role")
                .bind(w)
                .bind(target)
                .fetch_optional(db)
                .await?;
            let role = role.ok_or_else(|| ApiError::NotFound("request".into()))?;
            if approve {
                // An editor needs a seat.
                let mut tx = db.begin().await?;
                crate::billing::seat_guard(st, &mut tx, w, target, Role::parse(&role)?).await?;
                sqlx::query("UPDATE members SET role = $3 WHERE workspace_id = $1 AND user_id = $2 AND role = 'viewer'")
                    .bind(w)
                    .bind(target)
                    .bind(&role)
                    .execute(&mut *tx)
                    .await?;
                tx.commit().await?;
                account_events::members_changed(&st.hub, w, &[target]);
            }
            requests_changed(st, w, "role-requests");
            if crate::mail::on(st) {
                let row: Option<(String, String)> = sqlx::query_as("SELECT u.email, w.name FROM users u, workspaces w WHERE u.user_id = $1 AND w.workspace_id = $2")
                    .bind(target)
                    .bind(w)
                    .fetch_optional(db)
                    .await?;
                if let Some((email, wname)) = row {
                    let (subject, body) = if approve {
                        (format!("You can now edit in {wname}"), format!("An admin approved your request: you are now an editor of the {wname} workspace on Boards.\n\n{}", st.config.public_url))
                    } else {
                        (format!("Your request for {wname} was denied"), format!("An admin denied your request to become an editor of the {wname} workspace on Boards."))
                    };
                    crate::mail::send(st, &email, &subject, &body).await;
                }
            }
            json!({})
        }

        "items.get-access-info" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            let has = crate::sharing::require_item(st, &item, user, Role::Viewer).await.is_ok();
            let owners: Vec<String> = if has { vec![] } else { admins(st, item.workspace_id).await?.into_iter().take(3).map(|(_, n, _)| n).collect() };
            let requested: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM access_requests WHERE item_id = $1 AND user_id = $2 AND status = 'pending')")
                .bind(item.item_id)
                .bind(me)
                .fetch_one(db)
                .await?;
            json!({ "has-access": has, "owners": owners, "requested": requested })
        }
        "items.request-access" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            if crate::sharing::require_item(st, &item, user, Role::Viewer).await.is_ok() {
                return Err(ApiError::BadRequest("You already have access.".into()));
            }
            let message = p.get("message").and_then(Value::as_str).unwrap_or("").trim().to_string();
            if message.chars().count() > MAX_MESSAGE {
                return Err(ApiError::BadRequest(format!("message: up to {MAX_MESSAGE} characters")));
            }
            sqlx::query(
                "INSERT INTO access_requests (request_id, item_id, user_id, message) VALUES ($1, $2, $3, $4)
                 ON CONFLICT (item_id, user_id) DO UPDATE SET message = EXCLUDED.message, status = 'pending', created = now()",
            )
            .bind(Uuid::new_v4())
            .bind(item.item_id)
            .bind(me)
            .bind(&message)
            .execute(db)
            .await?;
            requests_changed(st, item.workspace_id, "access-requests");
            let (name, email): (String, String) = sqlx::query_as("SELECT name, email FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let title = if item.title.is_empty() { "a board".to_string() } else { item.title.clone() };
            let link = format!("{}/?item={}", st.config.public_url, item.item_id);
            crate::notify_mail::notify_admins(
                st,
                item.workspace_id,
                me,
                crate::notify_mail::Pref::FileAccessRequest,
                &format!("{name} asked for access to {title}"),
                &format!("{name} ({email}) asked for access to {title}."),
                Some(&message),
                ("Review the request", &link),
            )
            .await;
            json!({})
        }
        "items.list-access-requests" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            crate::sharing::require_item(st, &item, user, Role::Member).await?;
            let rows: Vec<(Uuid, Uuid, String, String, String, chrono::DateTime<chrono::Utc>)> = sqlx::query_as(
                "SELECT r.request_id, r.user_id, u.name, u.email, r.message, r.created FROM access_requests r JOIN users u USING (user_id)
                 WHERE r.item_id = $1 AND r.status = 'pending' ORDER BY r.created",
            )
            .bind(item.item_id)
            .fetch_all(db)
            .await?;
            json!(rows
                .into_iter()
                .map(|(id, uid, name, email, message, created)| json!({ "request-id": id, "user-id": uid, "name": name,
                    "email": email, "message": message, "created": created }))
                .collect::<Vec<_>>())
        }
        "items.resolve-access-request" => {
            let id: Uuid = get(p, "request-id")?;
            let (item_id, requester): (Uuid, Uuid) = sqlx::query_as("SELECT item_id, user_id FROM access_requests WHERE request_id = $1 AND status = 'pending'")
                .bind(id)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("request".into()))?;
            let item = items::get(db, item_id).await?;
            let mine = crate::sharing::require_item(st, &item, user, Role::Member).await?;
            let approve: bool = get(p, "approve")?;
            if approve {
                let role = match p.get("role").and_then(Value::as_str).unwrap_or("viewer") {
                    "viewer" => Role::Viewer,
                    "editor" | "member" => Role::Member,
                    other => return Err(ApiError::BadRequest(format!("role: viewer or editor, not {other}"))),
                }
                .min(mine);
                sqlx::query(
                    "INSERT INTO shares (share_id, item_id, grantee_kind, grantee_id, role, created_by) VALUES ($1, $2, 'user', $3, $4, $5)
                     ON CONFLICT (item_id, grantee_kind, grantee_id) WHERE grantee_id IS NOT NULL DO UPDATE SET role = EXCLUDED.role",
                )
                .bind(Uuid::new_v4())
                .bind(item_id)
                .bind(requester)
                .bind(role.as_str())
                .bind(me)
                .execute(db)
                .await?;
            }
            sqlx::query("UPDATE access_requests SET status = $2 WHERE request_id = $1")
                .bind(id)
                .bind(if approve { "approved" } else { "denied" })
                .execute(db)
                .await?;
            requests_changed(st, item.workspace_id, "access-requests");
            if crate::mail::on(st) {
                let email: Option<String> = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(requester).fetch_optional(db).await?;
                if let Some(email) = email {
                    let (subject, body) = if approve {
                        ("Your request for access was approved".to_string(), format!("You can now open it:\n{}/?item={item_id}", st.config.public_url))
                    } else {
                        ("Your request for access was denied".to_string(), "The people who own it did not give you access.".to_string())
                    };
                    crate::mail::send(st, &email, &subject, &body).await;
                }
            }
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

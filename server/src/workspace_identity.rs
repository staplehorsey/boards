//! A workspace's URL key and avatar (the original's settings.workspace.key
//! and settings.workspace.avatar). workspace.update takes `workspace-key`,
//! `photo-url` (a small data URL, resized to 140×140 by the client) and
//! `remove-photo`; `workspace.validate-new-key {workspace-id,
//! workspace-key}` → `{state: available | taken | invalid | current}`.
//! `GET /w/{key}` opens the workspace; `GET /workspace-avatars/{id}` serves
//! the avatar to its members.

use axum::extract::{Path, State};
use axum::http::header;
use axum::response::{IntoResponse, Response};
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// Keys that would read as the app's own paths.
const RESERVED: &[&str] = &["admin", "api", "app", "assets", "auth", "invite", "login", "logout", "mcp", "new", "reset",
    "settings", "setup", "share", "embed", "static", "teams", "w", "www"];

/// Whether `key` may be a workspace key: 3 to 40 lowercase letters, digits
/// and dashes, not starting or ending with a dash, not reserved.
pub fn valid_key(key: &str) -> bool {
    (3..=40).contains(&key.len())
        && key.chars().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '-')
        && !key.starts_with('-')
        && !key.ends_with('-')
        && !RESERVED.contains(&key)
        && Uuid::parse_str(key).is_err()
}

async fn key_state(db: &PgPool, w: Uuid, key: &str) -> ApiResult<&'static str> {
    if !valid_key(key) {
        return Ok("invalid");
    }
    let owner: Option<Uuid> = sqlx::query_scalar("SELECT workspace_id FROM workspaces WHERE lower(workspace_key) = $1")
        .bind(key)
        .fetch_optional(db)
        .await?;
    Ok(match owner {
        Some(o) if o == w => "current",
        Some(_) => "taken",
        None => "available",
    })
}

pub fn handles(action: &str) -> bool {
    action == "workspace.validate-new-key"
}

pub async fn call(st: &AppState, user: &CurrentUser, _action: &str, p: &Value) -> ApiResult<Value> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
    ws::require(&st.db, w, user, Role::Admin).await?;
    let key = p["workspace-key"].as_str().unwrap_or_default().trim().to_lowercase();
    Ok(json!({ "state": key_state(&st.db, w, &key).await? }))
}

/// The key and avatar changes of workspace.update (an admin's, checked by
/// the caller): the fields changed, for the answer.
pub async fn update(st: &AppState, w: Uuid, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let mut out = json!({});
    if let Some(key) = p.get("workspace-key").filter(|k| !k.is_null()) {
        let key = key.as_str().unwrap_or_default().trim().to_lowercase();
        if key.is_empty() {
            sqlx::query("UPDATE workspaces SET workspace_key = NULL WHERE workspace_id = $1").bind(w).execute(db).await?;
            out["workspace-key"] = Value::Null;
        } else {
            match key_state(db, w, &key).await? {
                "invalid" => return Err(ApiError::BadRequest("Use 3 to 40 lowercase letters, numbers and dashes.".into())),
                "taken" => return Err(ApiError::BadRequest("That workspace URL is taken.".into())),
                _ => {}
            }
            sqlx::query("UPDATE workspaces SET workspace_key = $2 WHERE workspace_id = $1").bind(w).bind(&key).execute(db).await?;
            out["workspace-key"] = Value::String(key);
        }
    }
    if p["remove-photo"].as_bool() == Some(true) {
        sqlx::query("DELETE FROM workspace_photos WHERE workspace_id = $1").bind(w).execute(db).await?;
        out["photo-url"] = Value::Null;
    } else if let Some(url) = p["photo-url"].as_str() {
        let (ct, bytes) = crate::account_settings::decode_photo(url)?;
        let updated: chrono::DateTime<chrono::Utc> = sqlx::query_scalar(
            "INSERT INTO workspace_photos (workspace_id, content_type, bytes) VALUES ($1, $2, $3)
             ON CONFLICT (workspace_id) DO UPDATE SET content_type = $2, bytes = $3, updated = now() RETURNING updated",
        )
        .bind(w)
        .bind(ct)
        .bind(bytes)
        .fetch_one(db)
        .await?;
        out["photo-url"] = Value::String(photo_url(w, updated));
    }
    Ok(out)
}

pub fn photo_url(w: Uuid, updated: chrono::DateTime<chrono::Utc>) -> String {
    format!("/workspace-avatars/{w}?v={}", updated.timestamp_millis())
}

/// `GET /workspace-avatars/{id}`: the avatar, for the workspace's members.
pub async fn photo(State(st): State<AppState>, user: CurrentUser, Path(id): Path<Uuid>) -> ApiResult<Response> {
    if user.visitor || ws::role(&st.db, id, user.user_id).await?.is_none() {
        return Err(ApiError::NotFound("photo".into()));
    }
    let row: Option<(String, Vec<u8>)> = sqlx::query_as("SELECT content_type, bytes FROM workspace_photos WHERE workspace_id = $1")
        .bind(id)
        .fetch_optional(&st.db)
        .await?;
    let (ct, bytes) = row.ok_or_else(|| ApiError::NotFound("photo".into()))?;
    Ok((
        [
            (header::CONTENT_TYPE, ct),
            (header::CACHE_CONTROL, "private, max-age=31536000, immutable".into()),
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff".into()),
            (header::CONTENT_SECURITY_POLICY, "sandbox; default-src 'none'".into()),
        ],
        bytes,
    )
        .into_response())
}

/// `GET /w/{key}`: opens the workspace with that key (the app picks it from
/// `?workspace=`; someone who isn't a member lands in their own).
pub async fn open(State(st): State<AppState>, Path(key): Path<String>) -> ApiResult<Response> {
    let w: Option<Uuid> = sqlx::query_scalar("SELECT workspace_id FROM workspaces WHERE lower(workspace_key) = $1 AND deleted IS NULL")
        .bind(key.to_lowercase())
        .fetch_optional(&st.db)
        .await?;
    let w = w.ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    Ok(crate::oidc::redirect(&format!("/?workspace={w}")))
}

#[cfg(test)]
mod tests {
    #[test]
    fn keys() {
        assert!(super::valid_key("acme-co"));
        for bad in ["ab", "-acme", "acme-", "Acme", "ac me", "admin", "8f2c3a1e-0000-4000-8000-000000000000"] {
            assert!(!super::valid_key(bad), "{bad}");
        }
    }
}

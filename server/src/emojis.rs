//! Custom emojis: pictures a workspace's members add (the original's
//! `emoji.create`, `emoji.delete` and the `emojis?workspace-id=` list), for
//! reactions and the text editor's emoji picker (its "Custom" category).
//!
//! - `emoji.list {workspace-id}` → `[{emoji-id, name, url, created-by}]`,
//!   by name; any member (viewers too, they see the reactions).
//! - `emoji.create {workspace-id, name, asset-id}` → `{emoji}`: `asset-id` is
//!   an upload from `assets.presign` (the picture, PNG, JPEG, GIF or WebP up
//!   to 512 KB, in this workspace). `name` is 2-32 of `a-z 0-9 _ -`
//!   (the original's `^[a-z0-9_-]{2,32}$`); 409 `emoji-name-taken` when the
//!   workspace has one by that name. Member role or more.
//! - `emoji.delete {workspace-id, emoji-ids}` → `{deleted}`: an admin deletes
//!   any, a member the ones they added.
//!
//! Every change tells the workspace's connections (account event `emojis`),
//! which fetch the list again.

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

pub fn handles(action: &str) -> bool {
    matches!(action, "emoji.list" | "emoji.create" | "emoji.delete")
}

/// The most an emoji's picture can weigh.
const MAX_BYTES: i64 = 512 * 1024;
const TYPES: &[&str] = &["image/png", "image/jpeg", "image/gif", "image/webp"];

/// Whether `name` is a valid emoji name.
pub fn valid_name(name: &str) -> bool {
    (2..=32).contains(&name.len()) && name.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_' || b == b'-')
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn describe(st: &AppState, id: Uuid, name: &str, asset: Uuid, by: Option<Uuid>) -> Value {
    json!({ "emoji-id": id, "name": name, "url": format!("{}/assets/{asset}", st.config.public_url), "created-by": by })
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let w: Uuid = get(p, "workspace-id")?;
    Ok(match action {
        "emoji.list" => {
            ws::require(db, w, user, Role::Viewer).await?;
            let rows: Vec<(Uuid, String, Uuid, Option<Uuid>)> =
                sqlx::query_as("SELECT emoji_id, name, asset_id, created_by FROM emojis WHERE workspace_id = $1 ORDER BY lower(name)")
                    .bind(w)
                    .fetch_all(db)
                    .await?;
            json!(rows.into_iter().map(|(id, name, asset, by)| describe(st, id, &name, asset, by)).collect::<Vec<_>>())
        }
        "emoji.create" => {
            ws::require(db, w, user, Role::Member).await?;
            let name: String = get(p, "name")?;
            let name = name.trim().trim_matches(':').to_lowercase();
            if !valid_name(&name) {
                return Err(ApiError::BadRequest("Emoji names are 2 to 32 letters, numbers, dashes or underscores.".into()));
            }
            let asset: Uuid = get(p, "asset-id")?;
            let row: Option<(String, Option<i64>)> = sqlx::query_as(
                "SELECT content_type, size FROM assets WHERE asset_id = $1 AND workspace_id = $2 AND completed IS NOT NULL",
            )
            .bind(asset)
            .bind(w)
            .fetch_optional(db)
            .await?;
            let (content_type, size) = row.ok_or_else(|| ApiError::BadRequest("asset-id: upload the picture first".into()))?;
            if !TYPES.contains(&content_type.as_str()) {
                return Err(ApiError::BadRequest("An emoji is a PNG, JPEG, GIF or WebP picture.".into()));
            }
            if size.unwrap_or(0) > MAX_BYTES {
                return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "emoji-too-large", "An emoji picture can be up to 512 KB.".into()));
            }
            let id = Uuid::new_v4();
            let n = sqlx::query(
                "INSERT INTO emojis (emoji_id, workspace_id, name, asset_id, created_by) VALUES ($1, $2, $3, $4, $5)
                 ON CONFLICT DO NOTHING",
            )
            .bind(id)
            .bind(w)
            .bind(&name)
            .bind(asset)
            .bind(user.user_id)
            .execute(db)
            .await?
            .rows_affected();
            if n == 0 {
                return Err(ApiError::Coded(StatusCode::CONFLICT, "emoji-name-taken", format!("There is already an emoji named :{name}:.")));
            }
            changed(st, w);
            json!({ "emoji": describe(st, id, &name, asset, Some(user.user_id)) })
        }
        "emoji.delete" => {
            let role = ws::require(db, w, user, Role::Member).await?;
            let ids: Vec<Uuid> = get(p, "emoji-ids")?;
            let n = sqlx::query("DELETE FROM emojis WHERE workspace_id = $1 AND emoji_id = ANY($2) AND ($3 OR created_by = $4)")
                .bind(w)
                .bind(&ids)
                .bind(role >= Role::Admin)
                .bind(user.user_id)
                .execute(db)
                .await?
                .rows_affected();
            if n > 0 {
                changed(st, w);
            }
            json!({ "deleted": n })
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

fn changed(st: &AppState, w: Uuid) {
    st.hub.publish(w, Event::Account { event: "emojis".into(), workspace_id: Some(w) });
}

#[cfg(test)]
mod tests {
    use super::valid_name;

    #[test]
    fn names_follow_the_originals_pattern() {
        assert!(valid_name("party-parrot"));
        assert!(valid_name("a_1"));
        assert!(!valid_name("a"));
        assert!(!valid_name("Party"));
        assert!(!valid_name("has space"));
        assert!(!valid_name(&"x".repeat(33)));
    }
}

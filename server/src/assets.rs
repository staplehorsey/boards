//! Uploads: images and attachments on boards. Files live under
//! `STORAGE_DIR` (default `./data/assets`), by asset id.
//!
//! `assets.presign {workspace-id, content-type}` answers an upload URL (with
//! a one-time token) and the file's URL; the client PUTs the bytes there.
//! Asset URLs are unguessable ids, like the original's.

use axum::body::Bytes;
use axum::extract::{Path, Query, State};
use axum::http::{header, StatusCode};
use axum::response::{IntoResponse, Response};
use serde::Deserialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const MAX_BYTES: usize = 64 * 1024 * 1024;

pub(crate) fn dir() -> std::path::PathBuf {
    std::env::var("STORAGE_DIR").map(Into::into).unwrap_or_else(|_| "data/assets".into())
}

pub async fn presign(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(e.to_string()))?;
    ws::require(&st.db, w, user, Role::Member).await?;
    let content_type = p["content-type"].as_str().unwrap_or("application/octet-stream");
    let id = Uuid::new_v4();
    let token = new_secret();
    sqlx::query("INSERT INTO assets (asset_id, workspace_id, uploaded_by, content_type, upload_hash) VALUES ($1, $2, $3, $4, $5)")
        .bind(id)
        .bind(w)
        .bind(user.user_id)
        .bind(content_type)
        .bind(hash_secret(&token))
        .execute(&st.db)
        .await?;
    let base = &st.config.public_url;
    Ok(json!({ "asset-id": id, "upload-url": format!("{base}/assets/{id}?token={token}"), "url": format!("{base}/assets/{id}") }))
}

#[derive(Deserialize)]
pub struct UploadQuery {
    token: String,
}

/// `PUT /assets/{id}?token=…`
pub async fn upload(State(st): State<AppState>, Path(id): Path<Uuid>, Query(q): Query<UploadQuery>, body: Bytes) -> ApiResult<StatusCode> {
    if body.len() > MAX_BYTES {
        return Err(ApiError::BadRequest("files can be up to 64 MB".into()));
    }
    let n = sqlx::query("UPDATE assets SET completed = now(), size = $3, upload_hash = NULL WHERE asset_id = $1 AND upload_hash = $2")
        .bind(id)
        .bind(hash_secret(&q.token))
        .bind(body.len() as i64)
        .execute(&st.db)
        .await?
        .rows_affected();
    if n == 0 {
        return Err(ApiError::Forbidden("this upload link was used or is wrong".into()));
    }
    let d = dir();
    tokio::fs::create_dir_all(&d).await.map_err(|e| ApiError::Internal(e.into()))?;
    tokio::fs::write(d.join(id.to_string()), &body).await.map_err(|e| ApiError::Internal(e.into()))?;
    Ok(StatusCode::OK)
}

/// `GET /assets/{id}`
pub async fn download(State(st): State<AppState>, Path(id): Path<Uuid>) -> ApiResult<Response> {
    let ct: String = sqlx::query_scalar("SELECT content_type FROM assets WHERE asset_id = $1 AND completed IS NOT NULL")
        .bind(id)
        .fetch_optional(&st.db)
        .await?
        .ok_or_else(|| ApiError::NotFound("file".into()))?;
    let bytes = tokio::fs::read(dir().join(id.to_string())).await.map_err(|_| ApiError::NotFound("file".into()))?;
    Ok(([(header::CONTENT_TYPE, ct), (header::CACHE_CONTROL, "private, max-age=31536000, immutable".into())], bytes).into_response())
}

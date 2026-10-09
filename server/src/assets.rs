//! Uploads: images and attachments on boards. Files are kept by asset id in
//! the storage (storage.rs: a folder, `STORAGE_DIR`, or an S3-compatible
//! bucket), and always read through `GET /assets/{id}` and its access check.
//!
//! Two ways up, both ending in `GET /assets/{id}`:
//!
//! - `assets.presign {workspace-id, content-type}` (the original's
//!   `bucket.presign`) answers an upload URL (with a one-time token) and the
//!   file's URL; the client PUTs the bytes there. Used for thumbnails.
//! - `attachment.initiate-upload {workspace-id, attachment-id, content-type,
//!   file-name, file-size, num-of-parts}` answers one URL per part; the
//!   client PUTs each part (`?part=N`) and calls `attachment.complete-upload
//!   {workspace-id, attachment-id}`, which joins the parts into the file.
//!
//! `attachment.download {attachment-id}` answers the file's URL.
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

/// The largest file (and the largest single request).
const MAX_BYTES: usize = 64 * 1024 * 1024;

fn storage() -> &'static crate::storage::Storage {
    crate::storage::get()
}

fn workspace_of(p: &Value) -> ApiResult<Uuid> {
    serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))
}

/// The item an upload is for (`item-id`, optional): the board, doc or item it
/// is put into, whose access decides who reads the file. An item that exists
/// must be in the workspace and one the caller may edit; one that is not
/// stored yet (the first write of a new board is on its way) is taken as named.
async fn owning_item(st: &AppState, user: &CurrentUser, w: Uuid, p: &Value) -> ApiResult<Option<Uuid>> {
    let Some(id) = p.get("item-id").filter(|v| !v.is_null()) else { return Ok(None) };
    let id: Uuid = serde_json::from_value(id.clone()).map_err(|e| ApiError::BadRequest(format!("item-id: {e}")))?;
    match crate::items::get(&st.db, id).await {
        Ok(item) => {
            if item.workspace_id != w {
                return Err(ApiError::BadRequest("item-id is in another workspace".into()));
            }
            crate::sharing::require_item(st, &item, user, Role::Member).await?;
        }
        Err(ApiError::NotFound(_)) => {}
        Err(e) => return Err(e),
    }
    Ok(Some(id))
}

pub async fn presign(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w = workspace_of(p)?;
    ws::require(&st.db, w, user, Role::Member).await?;
    // `imager.presign-object-request` names the image it asks for (the image of the
    // objects a copy put on the clipboard); the page that reads it from the
    // clipboard finds it at `/assets/{request-key}`.
    let (id, content_type) = match p["request-key"].as_str().and_then(|s| Uuid::parse_str(s).ok()) {
        Some(id) => (id, "image/png"),
        None => (Uuid::new_v4(), p["content-type"].as_str().unwrap_or("application/octet-stream")),
    };
    let item = owning_item(st, user, w, p).await?;
    let token = new_secret();
    sqlx::query("INSERT INTO assets (asset_id, workspace_id, uploaded_by, content_type, upload_hash, item_id) VALUES ($1, $2, $3, $4, $5, $6)")
        .bind(id)
        .bind(w)
        .bind(user.user_id)
        .bind(content_type)
        .bind(hash_secret(&token))
        .bind(item)
        .execute(&st.db)
        .await?;
    let base = &st.config.public_url;
    Ok(json!({ "asset-id": id, "upload-url": format!("{base}/assets/{id}?token={token}"), "url": format!("{base}/assets/{id}") }))
}

/// `attachment.initiate-upload`: starts a file that comes in parts.
pub async fn initiate(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w = workspace_of(p)?;
    ws::require(&st.db, w, user, Role::Member).await?;
    let id: Uuid = serde_json::from_value(p["attachment-id"].clone()).map_err(|e| ApiError::BadRequest(format!("attachment-id: {e}")))?;
    let content_type = p["content-type"].as_str().unwrap_or("application/octet-stream");
    let file_name = p["file-name"].as_str().unwrap_or("file");
    let size = p["file-size"].as_i64().unwrap_or(0);
    let parts = p["num-of-parts"].as_i64().unwrap_or(1).clamp(1, 100) as i32;
    if size < 0 || size as usize > MAX_BYTES {
        return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "attachment-size-limit", "content-length limit exceeded".into()));
    }
    if !ws::settings(&st.db, w).await?.attachments {
        return Err(ApiError::Coded(StatusCode::FORBIDDEN, "uploads-disabled", "File uploads are turned off in this workspace.".into()));
    }
    crate::billing::check_upload(st, w, size).await?;
    let item = owning_item(st, user, w, p).await?;
    let token = new_secret();
    let n = sqlx::query(
        "INSERT INTO assets (asset_id, workspace_id, uploaded_by, content_type, upload_hash, file_name, num_parts, declared_size, item_id)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9) ON CONFLICT (asset_id) DO NOTHING",
    )
    .bind(id)
    .bind(w)
    .bind(user.user_id)
    .bind(content_type)
    .bind(hash_secret(&token))
    .bind(file_name)
    .bind(parts)
    .bind(size)
    .bind(item)
    .execute(&st.db)
    .await?
    .rows_affected();
    if n == 0 {
        return Err(ApiError::BadRequest("this upload was started already".into()));
    }
    let base = &st.config.public_url;
    let urls: Vec<Value> = (1..=parts).map(|n| json!({ "part-number": n, "url": format!("{base}/assets/{id}?token={token}&part={n}") })).collect();
    Ok(json!({ "attachment-id": id, "parts": urls }))
}

/// Stores a whole file made server-side (an agent's image): its asset, readable
/// at `/assets/{id}`, within the workspace's upload limits.
pub async fn store(st: &AppState, user: &CurrentUser, workspace: Uuid, item: Option<Uuid>, content_type: &str, file_name: &str, bytes: &[u8]) -> ApiResult<Uuid> {
    ws::require(&st.db, workspace, user, Role::Member).await?;
    if bytes.len() > MAX_BYTES {
        return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "attachment-size-limit", "files can be up to 64 MB".into()));
    }
    crate::billing::check_upload(st, workspace, bytes.len() as i64).await?;
    let id = Uuid::new_v4();
    storage().put(&id.to_string(), bytes).await.map_err(|e| ApiError::Internal(e))?;
    sqlx::query(
        "INSERT INTO assets (asset_id, workspace_id, uploaded_by, content_type, file_name, num_parts, declared_size, size, completed, item_id)
         VALUES ($1, $2, $3, $4, $5, 1, $6, $6, now(), $7)",
    )
    .bind(id)
    .bind(workspace)
    .bind(user.user_id)
    .bind(content_type)
    .bind(file_name)
    .bind(bytes.len() as i64)
    .bind(item)
    .execute(&st.db)
    .await?;
    Ok(id)
}

/// `attachment.complete-upload`: joins the parts into the file.
pub async fn complete(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let id: Uuid = serde_json::from_value(p["attachment-id"].clone()).map_err(|e| ApiError::BadRequest(format!("attachment-id: {e}")))?;
    let (w, parts, done, declared): (Uuid, i32, bool, Option<i64>) =
        sqlx::query_as("SELECT workspace_id, num_parts, completed IS NOT NULL, declared_size FROM assets WHERE asset_id = $1")
            .bind(id)
            .fetch_optional(&st.db)
            .await?
            .ok_or_else(|| ApiError::NotFound("upload".into()))?;
    ws::require(&st.db, w, user, Role::Member).await?;
    if done {
        return Ok(json!({}));
    }
    let mut joined: Vec<u8> = Vec::new();
    for n in 1..=parts {
        let part = storage()
            .read(&format!("{id}.part-{n}"))
            .await.map_err(|e| ApiError::Internal(e))?
            .ok_or_else(|| ApiError::BadRequest(format!("part {n} was not uploaded")))?;
        joined.extend_from_slice(&part);
        // No bigger than it said it would be (its storage was counted by that), nor than a file may be.
        if joined.len() > MAX_BYTES || declared.is_some_and(|d| joined.len() as i64 > d) {
            for n in 1..=parts {
                let _ = storage().delete(&format!("{id}.part-{n}")).await;
            }
            return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "attachment-size-limit", "content-length limit exceeded".into()));
        }
    }
    storage().put(&id.to_string(), &joined).await.map_err(|e| ApiError::Internal(e))?;
    for n in 1..=parts {
        let _ = storage().delete(&format!("{id}.part-{n}")).await;
    }
    sqlx::query("UPDATE assets SET completed = now(), size = $2, upload_hash = NULL WHERE asset_id = $1")
        .bind(id)
        .bind(joined.len() as i64)
        .execute(&st.db)
        .await?;
    Ok(json!({}))
}

/// Whether `user` (nobody, when signed out) may read asset `id`: anyone when it
/// has link access; else someone who can read the item it belongs to (a role,
/// a share or a share link, not what a private team hides), or, for a file with
/// no item, a member of its workspace. A file that isn't there, or isn't theirs,
/// is the same answer: not found.
pub async fn can_read(st: &AppState, user: Option<&CurrentUser>, id: Uuid) -> ApiResult<bool> {
    let row: Option<(Uuid, Option<Uuid>, bool)> =
        sqlx::query_as("SELECT workspace_id, item_id, link_access FROM assets WHERE asset_id = $1 AND completed IS NOT NULL")
            .bind(id)
            .fetch_optional(&st.db)
            .await?;
    let Some((w, item, link)) = row else { return Ok(false) };
    if link {
        return Ok(true);
    }
    let Some(user) = user else { return Ok(false) };
    if let Some(item) = item {
        if let Ok(item) = crate::items::get(&st.db, item).await {
            return Ok(crate::sharing::require_item(st, &item, user, Role::Viewer).await.is_ok());
        }
    }
    Ok(ws::require(&st.db, w, user, Role::Viewer).await.is_ok())
}

/// `attachment.download`: where to read an attachment from.
pub async fn download_url(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let id: Uuid = serde_json::from_value(p["attachment-id"].clone()).map_err(|e| ApiError::BadRequest(format!("attachment-id: {e}")))?;
    if !can_read(st, Some(user), id).await? {
        return Err(ApiError::NotFound("file".into()));
    }
    let name: Option<String> = sqlx::query_scalar("SELECT file_name FROM assets WHERE asset_id = $1").bind(id).fetch_one(&st.db).await?;
    Ok(json!({ "url": format!("{}/assets/{id}", st.config.public_url), "file-name": name }))
}

/// `assets.get-link-access {asset-id}` and `assets.set-link-access {asset-id
/// | asset-ids, on}`: whether anyone with the address may read the file(s), for
/// those who may edit the item they belong to. Answers `{link-access}`.
pub async fn link_access(st: &AppState, user: &CurrentUser, set: bool, p: &Value) -> ApiResult<Value> {
    let ids: Vec<Uuid> = match p.get("asset-ids") {
        Some(v) => serde_json::from_value(v.clone()).map_err(|e| ApiError::BadRequest(format!("asset-ids: {e}")))?,
        None => vec![serde_json::from_value(p["asset-id"].clone()).map_err(|e| ApiError::BadRequest(format!("asset-id: {e}")))?],
    };
    if ids.is_empty() || ids.len() > 20 {
        return Err(ApiError::BadRequest("one to twenty asset-ids".into()));
    }
    let on = p["on"].as_bool().unwrap_or(false);
    let min = if set { Role::Member } else { Role::Viewer };
    let mut state = false;
    for id in &ids {
        let row: Option<(Uuid, Option<Uuid>, bool)> = sqlx::query_as("SELECT workspace_id, item_id, link_access FROM assets WHERE asset_id = $1")
            .bind(id)
            .fetch_optional(&st.db)
            .await?;
        let not_found = || ApiError::NotFound("file".into());
        let (w, item, link) = row.ok_or_else(not_found)?;
        // Only a file that belongs to an item can be shared by link, by someone who can edit that item.
        let item = item.ok_or_else(not_found)?;
        let item = crate::items::get(&st.db, item).await.map_err(|_| not_found())?;
        if item.workspace_id != w {
            return Err(not_found());
        }
        crate::sharing::require_item(st, &item, user, min).await.map_err(|_| not_found())?;
        state = link;
        if set {
            sqlx::query("UPDATE assets SET link_access = $2 WHERE asset_id = $1").bind(id).bind(on).execute(&st.db).await?;
            state = on;
        }
    }
    Ok(json!({ "link-access": state }))
}

#[derive(Deserialize)]
pub struct UploadQuery {
    token: String,
    part: Option<i32>,
}

/// `PUT /assets/{id}?token=…` (a whole file, once) or `…&part=N` (one part
/// of a file started with `attachment.initiate-upload`, any number of times).
pub async fn upload(State(st): State<AppState>, Path(id): Path<Uuid>, Query(q): Query<UploadQuery>, body: Bytes) -> ApiResult<StatusCode> {
    if body.len() > MAX_BYTES {
        return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "attachment-size-limit", "files can be up to 64 MB".into()));
    }
    if let Some(part) = q.part {
        let parts: Option<i32> = sqlx::query_scalar("SELECT num_parts FROM assets WHERE asset_id = $1 AND upload_hash = $2 AND completed IS NULL")
            .bind(id)
            .bind(hash_secret(&q.token))
            .fetch_optional(&st.db)
            .await?;
        if !parts.is_some_and(|n| (1..=n).contains(&part)) {
            return Err(ApiError::Forbidden("this upload link was used or is wrong".into()));
        }
        storage().put(&format!("{id}.part-{part}"), &body).await.map_err(|e| ApiError::Internal(e))?;
        return Ok(StatusCode::OK);
    }
    // The link must be good before anything is kept; the file is kept before
    // the upload counts as complete, so a reader never finds it missing.
    let open: Option<Uuid> = sqlx::query_scalar("SELECT workspace_id FROM assets WHERE asset_id = $1 AND upload_hash = $2")
        .bind(id)
        .bind(hash_secret(&q.token))
        .fetch_optional(&st.db)
        .await?;
    let Some(w) = open else {
        return Err(ApiError::Forbidden("this upload link was used or is wrong".into()));
    };
    // The plan's file size and storage, by what really came (a link says nothing of its size).
    crate::billing::check_upload(&st, w, body.len() as i64).await?;
    storage().put(&id.to_string(), &body).await.map_err(|e| ApiError::Internal(e))?;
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
    Ok(StatusCode::OK)
}

/// `GET /assets/{id}`: readable by whoever may read what it belongs to
/// (`can_read`), or by anyone when it has link access.
pub async fn download(State(st): State<AppState>, user: Option<CurrentUser>, Path(id): Path<Uuid>) -> ApiResult<Response> {
    if !can_read(&st, user.as_ref(), id).await? {
        return Err(ApiError::NotFound("file".into()));
    }
    let (ct, w): (String, Uuid) = sqlx::query_as("SELECT content_type, workspace_id FROM assets WHERE asset_id = $1")
        .bind(id)
        .fetch_one(&st.db)
        .await?;
    let bytes = storage().read(&id.to_string()).await.map_err(|e| ApiError::Internal(e))?.ok_or_else(|| ApiError::NotFound("file".into()))?;
    crate::usage::egress(w, bytes.len());
    // Uploads are the users' files, served from the app's own origin: never
    // let one run as a page (an SVG or HTML file opened directly).
    Ok((
        [
            (header::CONTENT_TYPE, ct),
            (header::CACHE_CONTROL, "private, max-age=31536000, immutable".into()),
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff".into()),
            (header::CONTENT_SECURITY_POLICY, "sandbox; default-src 'none'; style-src 'unsafe-inline'; img-src data:".into()),
        ],
        bytes,
    )
        .into_response())
}

/// `attachment.top-list {workspace-id}` (admins): the workspace's largest
/// files and its storage use, for the Uploads settings (the original's
/// settings.uploads.state): `{attachments: [{attachment-id, item-id,
/// item-type, title, file-details {file-name, file-size, content-type},
/// uploaded-by, created}], used, limit}` (bytes; limit null without one).
pub async fn top_list(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w = workspace_of(p)?;
    ws::require(&st.db, w, user, Role::Admin).await?;
    #[allow(clippy::type_complexity)]
    let rows: Vec<(Uuid, Option<Uuid>, Option<String>, Option<String>, Option<String>, String, i64, Option<String>, chrono::DateTime<chrono::Utc>)> =
        sqlx::query_as(
            "SELECT a.asset_id, a.item_id, i.item_type, i.title, a.file_name, a.content_type, COALESCE(a.size, a.declared_size, 0),
                    u.email, a.created
             FROM assets a LEFT JOIN items i ON i.item_id = a.item_id AND i.deleted IS NULL
                           LEFT JOIN users u ON u.user_id = a.uploaded_by
             WHERE a.workspace_id = $1 AND a.completed IS NOT NULL
             ORDER BY COALESCE(a.size, a.declared_size, 0) DESC, a.created DESC LIMIT 20",
        )
        .bind(w)
        .fetch_all(&st.db)
        .await?;
    let used: i64 = sqlx::query_scalar("SELECT COALESCE(sum(COALESCE(size, declared_size, 0)), 0)::bigint FROM assets WHERE workspace_id = $1")
        .bind(w)
        .fetch_one(&st.db)
        .await?;
    let limit = crate::billing::storage_limit(st, w).await?;
    Ok(json!({
        "attachments": rows.into_iter().map(|(id, item, item_type, title, file_name, ct, size, by, created)| json!({
            "attachment-id": id, "item-id": item, "item-type": item_type, "title": title.filter(|t| !t.trim().is_empty()).unwrap_or_else(|| "Untitled".into()),
            "file-details": {"file-name": file_name.unwrap_or_else(|| "Image".into()), "file-size": size, "content-type": ct},
            "uploaded-by": by, "created": created,
        })).collect::<Vec<_>>(),
        "used": used,
        "limit": limit,
    }))
}

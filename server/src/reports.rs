//! Bug and abuse reports (the original's `app.report.bug.state` and
//! `app.report.abuse.state`), stored for the people who run the server.
//!
//! A bug report goes up in three steps, as in the original:
//!
//! - `account.presign-bug-report` → `{upload-url, url}`: a draft report and a
//!   one-time upload link for the client's state snapshot (gzipped EDN: the
//!   app state, recent events, the page URL, the browser and app version).
//! - `PUT /reports/{id}/state?token=…`: the snapshot.
//! - `account.notify-bug-report {url, sentry-id, description,
//!   allow-support-access?}` (and, from this client, `workspace-id` and
//!   `context`: page URL, user agent, app version): sends the report.
//!
//! An abuse report is one call: `items.report-abuse {parent-id, password,
//! description}`, about an item the reporter can see.
//!
//! Only Platform admins read reports (`platform.list-reports {kind?,
//! status?}`, `platform.get-report {report-id}`, `platform.update-report
//! {report-id, status, note?}`, and `GET /admin/reports/{id}/state` for a
//! snapshot). Reporting is rate limited per person, so nobody can fill the
//! table.

use std::time::Duration;

use axum::body::Bytes;
use axum::extract::{Path, Query, State};
use axum::http::{header, StatusCode};
use axum::response::{IntoResponse, Response};
use chrono::{DateTime, Utc};
use serde::Deserialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces as ws;

/// The longest description kept.
const MAX_DESCRIPTION: usize = 10_000;
/// The largest state snapshot (gzipped).
const MAX_STATE_BYTES: usize = 16 * 1024 * 1024;
/// Reports one person may start in a burst, and in a day.
const BURST: u32 = 5;
const BURST_WINDOW: Duration = Duration::from_secs(10 * 60);
const PER_DAY: i64 = 20;

pub fn handles(action: &str) -> bool {
    matches!(action, "account.presign-bug-report" | "account.notify-bug-report" | "items.report-abuse")
}

pub fn handles_admin(action: &str) -> bool {
    matches!(action, "platform.list-reports" | "platform.get-report" | "platform.update-report")
}

/// Where a report's snapshot is kept in the storage (storage.rs).
fn snapshot_key(id: Uuid) -> String {
    format!("reports/{id}.edn.gz")
}

fn limited() -> ApiError {
    ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "You've sent a lot of reports. Try again later.".into())
}

/// Whether `user` may start another report: a few in a burst (in memory) and
/// a cap per day (in the table, so restarts don't reset it).
async fn check_rate(st: &AppState, user: &CurrentUser) -> ApiResult<()> {
    if user.token_workspace.is_some() {
        return Err(ApiError::Forbidden("reports are sent from the app, not with an API token".into()));
    }
    if !st.limiter.allow(&format!("report:{}", user.user_id), BURST, BURST_WINDOW).await {
        return Err(limited());
    }
    let today: i64 = sqlx::query_scalar("SELECT count(*) FROM reports WHERE reporter_id = $1 AND created > now() - interval '1 day'")
        .bind(user.user_id)
        .fetch_one(&st.db)
        .await?;
    if today >= PER_DAY {
        return Err(limited());
    }
    Ok(())
}

fn description(p: &Value) -> String {
    let d = p["description"].as_str().unwrap_or_default().trim();
    d.chars().take(MAX_DESCRIPTION).collect()
}

/// The context a client sent along, kept small: a flat map of short strings.
fn context(p: &Value) -> Value {
    let mut out = serde_json::Map::new();
    if let Some(m) = p["context"].as_object() {
        for (k, v) in m.iter().take(20) {
            if let Some(s) = v.as_str() {
                out.insert(k.chars().take(40).collect(), Value::String(s.chars().take(2000).collect()));
            }
        }
    }
    Value::Object(out)
}

fn state_url(id: Uuid) -> String {
    format!("/admin/reports/{id}/state")
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    match action {
        "account.presign-bug-report" => {
            check_rate(st, user).await?;
            let id = Uuid::new_v4();
            let token = new_secret();
            sqlx::query("INSERT INTO reports (report_id, kind, status, reporter_id, upload_hash) VALUES ($1, 'bug', 'draft', $2, $3)")
                .bind(id)
                .bind(user.user_id)
                .bind(hash_secret(&token))
                .execute(db)
                .await?;
            Ok(json!({ "upload-url": format!("/reports/{id}/state?token={token}"), "url": state_url(id) }))
        }
        "account.notify-bug-report" => {
            let url = p["url"].as_str().unwrap_or_default();
            let id = url
                .strip_prefix("/admin/reports/")
                .and_then(|s| s.strip_suffix("/state"))
                .and_then(|s| Uuid::parse_str(s).ok())
                .ok_or_else(|| ApiError::BadRequest("url: not a bug report".into()))?;
            // The workspace the reporter was in, when they are a member of it.
            let w: Option<Uuid> = match p.get("workspace-id").and_then(|v| v.as_str()).and_then(|s| Uuid::parse_str(s).ok()) {
                Some(w) if ws::role(db, w, user.user_id).await?.is_some() => Some(w),
                _ => None,
            };
            let mut ctx = context(p);
            if let Some(s) = p["sentry-id"].as_str() {
                ctx["sentry-id"] = Value::String(s.chars().take(100).collect());
            }
            let n = sqlx::query(
                "UPDATE reports SET status = 'new', description = $3, allow_support_access = $4, workspace_id = $5,
                        context = $6, upload_hash = NULL, updated = now()
                 WHERE report_id = $1 AND reporter_id = $2 AND status = 'draft'",
            )
            .bind(id)
            .bind(user.user_id)
            .bind(description(p))
            .bind(p["allow-support-access?"].as_bool().unwrap_or(false))
            .bind(w)
            .bind(ctx)
            .execute(db)
            .await?
            .rows_affected();
            if n == 0 {
                return Err(ApiError::NotFound("bug report".into()));
            }
            tracing::info!(report = %id, user = %user.user_id, "bug report");
            Ok(json!({ "helpscout-url": null }))
        }
        "items.report-abuse" => {
            let item_id: Uuid = serde_json::from_value(p["parent-id"].clone()).map_err(|e| ApiError::BadRequest(format!("parent-id: {e}")))?;
            let item = crate::items::get(db, item_id).await?;
            // Only what the reporter can see: anything else reads as not found.
            crate::sharing::require_item(st, &item, user, ws::Role::Viewer)
                .await
                .map_err(|_| ApiError::NotFound("item".into()))?;
            let text = description(p);
            check_rate(st, user).await?;
            let mut ctx = context(p);
            ctx["item-title"] = Value::String(item.title.chars().take(300).collect());
            ctx["item-type"] = Value::String(item.item_type.clone());
            let id = Uuid::new_v4();
            sqlx::query(
                "INSERT INTO reports (report_id, kind, status, reporter_id, workspace_id, item_id, description, context)
                 VALUES ($1, 'abuse', 'new', $2, $3, $4, $5, $6)",
            )
            .bind(id)
            .bind(user.user_id)
            .bind(item.workspace_id)
            .bind(item.item_id)
            .bind(text)
            .bind(ctx)
            .execute(db)
            .await?;
            tracing::info!(report = %id, user = %user.user_id, item = %item.item_id, "abuse report");
            Ok(json!({}))
        }
        other => Err(ApiError::UnknownAction(other.to_string())),
    }
}

#[derive(sqlx::FromRow)]
struct Row {
    report_id: Uuid,
    kind: String,
    status: String,
    reporter_id: Option<Uuid>,
    reporter_email: Option<String>,
    reporter_name: Option<String>,
    workspace_id: Option<Uuid>,
    workspace_name: Option<String>,
    item_id: Option<Uuid>,
    description: String,
    allow_support_access: bool,
    context: Value,
    state_size: Option<i64>,
    admin_note: String,
    created: DateTime<Utc>,
    updated: DateTime<Utc>,
    handled_by: Option<String>,
}

const SELECT: &str = "SELECT r.report_id, r.kind, r.status, r.reporter_id, u.email AS reporter_email, u.name AS reporter_name,
        r.workspace_id, w.name AS workspace_name, r.item_id, r.description, r.allow_support_access, r.context, r.state_size,
        r.admin_note, r.created, r.updated, h.email AS handled_by
   FROM reports r
   LEFT JOIN users u ON u.user_id = r.reporter_id
   LEFT JOIN users h ON h.user_id = r.handled_by
   LEFT JOIN workspaces w ON w.workspace_id = r.workspace_id";

fn describe(r: Row) -> Value {
    json!({
        "report-id": r.report_id, "kind": r.kind, "status": r.status,
        "reporter-id": r.reporter_id, "reporter-email": r.reporter_email, "reporter-name": r.reporter_name,
        "workspace-id": r.workspace_id, "workspace-name": r.workspace_name, "item-id": r.item_id,
        "description": r.description, "allow-support-access?": r.allow_support_access, "context": r.context,
        "state-url": r.state_size.map(|_| state_url(r.report_id)), "state-size": r.state_size,
        "note": r.admin_note, "created": r.created, "updated": r.updated, "handled-by": r.handled_by,
    })
}

/// The Platform admin's report actions (the caller is checked by
/// `platform::call`).
pub async fn admin_call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    match action {
        "platform.list-reports" => {
            let kind = p["kind"].as_str().filter(|k| !k.is_empty());
            let status = p["status"].as_str().filter(|s| !s.is_empty());
            let rows: Vec<Row> = sqlx::query_as(&format!(
                "{SELECT} WHERE ($1::text IS NULL OR r.kind = $1)
                   AND (CASE WHEN $2::text IS NULL THEN r.status <> 'draft' ELSE r.status = $2 END)
                 ORDER BY r.created DESC LIMIT 500"
            ))
            .bind(kind)
            .bind(status)
            .fetch_all(db)
            .await?;
            let counts: Vec<(String, String, i64)> =
                sqlx::query_as("SELECT kind, status, count(*) FROM reports WHERE status <> 'draft' GROUP BY kind, status")
                    .fetch_all(db)
                    .await?;
            Ok(json!({
                "reports": rows.into_iter().map(describe).collect::<Vec<_>>(),
                "counts": counts.into_iter().map(|(k, s, n)| json!({"kind": k, "status": s, "count": n})).collect::<Vec<_>>(),
            }))
        }
        "platform.get-report" => {
            let id: Uuid = serde_json::from_value(p["report-id"].clone()).map_err(|e| ApiError::BadRequest(format!("report-id: {e}")))?;
            let row: Option<Row> = sqlx::query_as(&format!("{SELECT} WHERE r.report_id = $1")).bind(id).fetch_optional(db).await?;
            let mut out = describe(row.ok_or_else(|| ApiError::NotFound("report".into()))?);
            // What the reported item is now (an abuse report's item may have been deleted since).
            if let Some(item) = out["item-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()) {
                let now: Option<(String, Option<DateTime<Utc>>)> =
                    sqlx::query_as("SELECT title, deleted FROM items WHERE item_id = $1").bind(item).fetch_optional(db).await?;
                out["item"] = match now {
                    Some((title, deleted)) => json!({"title": title, "deleted": deleted}),
                    None => Value::Null,
                };
            }
            Ok(out)
        }
        "platform.update-report" => {
            let id: Uuid = serde_json::from_value(p["report-id"].clone()).map_err(|e| ApiError::BadRequest(format!("report-id: {e}")))?;
            let status = p["status"].as_str();
            if status.is_some_and(|s| !["new", "triaged", "resolved"].contains(&s)) {
                return Err(ApiError::BadRequest("status is new, triaged or resolved".into()));
            }
            let note = p["note"].as_str().map(|n| n.chars().take(MAX_DESCRIPTION).collect::<String>());
            let n = sqlx::query(
                "UPDATE reports SET status = coalesce($2, status), admin_note = coalesce($3, admin_note), handled_by = $4, updated = now()
                 WHERE report_id = $1 AND status <> 'draft'",
            )
            .bind(id)
            .bind(status)
            .bind(note)
            .bind(user.user_id)
            .execute(db)
            .await?
            .rows_affected();
            if n == 0 {
                return Err(ApiError::NotFound("report".into()));
            }
            tracing::info!(admin = %user.user_id, report = %id, status, "updated a report");
            Ok(json!({}))
        }
        other => Err(ApiError::UnknownAction(other.to_string())),
    }
}

#[derive(Deserialize)]
pub struct UploadQuery {
    token: String,
}

/// `PUT /reports/{id}/state?token=…`: a bug report's state snapshot, once.
pub async fn upload(State(st): State<AppState>, Path(id): Path<Uuid>, Query(q): Query<UploadQuery>, body: Bytes) -> ApiResult<StatusCode> {
    if body.len() > MAX_STATE_BYTES {
        return Err(ApiError::Coded(StatusCode::PAYLOAD_TOO_LARGE, "too-large", "the snapshot can be up to 16 MB".into()));
    }
    let n = sqlx::query("UPDATE reports SET upload_hash = NULL, state_size = $3 WHERE report_id = $1 AND upload_hash = $2 AND status = 'draft'")
        .bind(id)
        .bind(hash_secret(&q.token))
        .bind(body.len() as i64)
        .execute(&st.db)
        .await?
        .rows_affected();
    if n == 0 {
        return Err(ApiError::Forbidden("this upload link was used or is wrong".into()));
    }
    crate::storage::get().put(&snapshot_key(id), &body).await.map_err(|e| ApiError::Internal(e))?;
    Ok(StatusCode::OK)
}

/// `GET /admin/reports/{id}/state`: a bug report's snapshot, for Platform
/// admins only (a download: gzipped EDN).
pub async fn download(State(st): State<AppState>, user: Option<CurrentUser>, Path(id): Path<Uuid>) -> ApiResult<Response> {
    let Some(user) = user else { return Err(ApiError::Unauthorized) };
    if !crate::platform::is_admin(&st, &user).await? {
        return Err(ApiError::NotFound("report".into()));
    }
    let bytes = crate::storage::get()
        .read(&snapshot_key(id))
        .await.map_err(|e| ApiError::Internal(e))?
        .ok_or_else(|| ApiError::NotFound("snapshot".into()))?;
    Ok((
        [
            (header::CONTENT_TYPE, "application/gzip".to_string()),
            (header::CONTENT_DISPOSITION, format!("attachment; filename=\"bug-report-{id}.edn.gz\"")),
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff".into()),
            (header::CACHE_CONTROL, "private, no-store".into()),
        ],
        bytes,
    )
        .into_response())
}

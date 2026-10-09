//! The Platform admin page (`GET /admin`) and its actions, for the people
//! who run the server: the emails in `PLATFORM_ADMINS`.
//!
//! - `platform.list-workspaces` → `{workspaces: [{workspace-id, name, plan,
//!   plan-status, comped, suspended, suspended-reason, members, boards,
//!   owner-email, created, last-active, stripe-customer}], billing, plans}`
//! - `platform.comp-plan {workspace-id, plan}`: puts a workspace on `plan`
//!   (`free`, `solo` or `teams`) for free; Stripe leaves a comped plan
//!   alone. `platform.uncomp {workspace-id}` hands it back to Stripe (it
//!   changes again with the next subscription event).
//! - `platform.suspend {workspace-id, reason?}` / `platform.unsuspend
//!   {workspace-id}`: a suspended workspace can't be opened, synced or
//!   written by anyone (`workspace-suspended`, 403) until it's unsuspended.

use axum::extract::State;
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

pub fn handles(action: &str) -> bool {
    action.starts_with("platform.")
}

/// Whether `user` runs this server (and isn't calling with an API token).
pub async fn is_admin(st: &AppState, user: &CurrentUser) -> ApiResult<bool> {
    // An anonymous visitor runs nothing (visitors.rs).
    if user.visitor {
        return Ok(false);
    }
    if !st.config.platform() || user.token_workspace.is_some() || st.config.platform_admins.is_empty() {
        return Ok(false);
    }
    let email: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(user.user_id).fetch_one(&st.db).await?;
    Ok(st.config.platform_admins.contains(&email.to_lowercase()))
}

fn workspace_param(p: &Value) -> ApiResult<Uuid> {
    serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    if !is_admin(st, user).await? {
        return Err(ApiError::Forbidden("only the people who run this server (PLATFORM_ADMINS) can do this".into()));
    }
    if crate::reports::handles_admin(action) {
        return crate::reports::admin_call(st, user, action, p).await;
    }
    if crate::usage::handles_admin(action) {
        return crate::usage::admin_call(st, action, p).await;
    }
    let db = &st.db;
    let changed = |n: u64| if n == 0 { Err(ApiError::NotFound("workspace".into())) } else { Ok(json!({})) };
    match action {
        "platform.list-workspaces" => {
            #[allow(clippy::type_complexity)]
            let rows: Vec<(Uuid, String, String, String, bool, Option<chrono::DateTime<chrono::Utc>>, Option<String>,
                           chrono::DateTime<chrono::Utc>, bool, i64, i64, Option<String>, Option<chrono::DateTime<chrono::Utc>>)> =
                sqlx::query_as(
                    "SELECT w.workspace_id, w.name, w.plan, w.plan_status, w.comped, w.suspended, w.suspended_reason,
                            w.created, w.stripe_customer IS NOT NULL,
                            (SELECT count(*) FROM members m WHERE m.workspace_id = w.workspace_id),
                            (SELECT count(*) FROM items i WHERE i.workspace_id = w.workspace_id AND i.item_type = 'file' AND i.deleted IS NULL),
                            (SELECT u.email FROM members m JOIN users u USING (user_id)
                              WHERE m.workspace_id = w.workspace_id AND m.role = 'owner' ORDER BY m.joined LIMIT 1),
                            (SELECT max(m.last_active) FROM members m WHERE m.workspace_id = w.workspace_id)
                     FROM workspaces w WHERE w.deleted IS NULL ORDER BY w.created DESC",
                )
                .fetch_all(db)
                .await?;
            let list: Vec<Value> = rows
                .into_iter()
                .map(|(id, name, plan, status, comped, suspended, reason, created, customer, members, boards, owner, active)| {
                    json!({
                        "workspace-id": id, "name": name, "plan": plan, "plan-status": status, "comped": comped,
                        "suspended": suspended, "suspended-reason": reason, "created": created,
                        "stripe-customer": customer, "members": members, "boards": boards,
                        "owner-email": owner, "last-active": active,
                    })
                })
                .collect();
            // The custom (Enterprise) plans' terms.
            let custom: Vec<(Uuid, Option<i32>, Option<i32>, Option<i32>, Option<i64>, Option<String>, Option<chrono::DateTime<chrono::Utc>>)> = sqlx::query_as(
                "SELECT workspace_id, custom_seats, custom_storage_gb, custom_ai_credits, custom_price_cents, custom_note, trial_ends FROM workspaces WHERE deleted IS NULL",
            )
            .fetch_all(db)
            .await?;
            let terms: std::collections::HashMap<Uuid, Value> = custom
                .into_iter()
                .map(|(id, seats, gb, ai, cents, note, trial)| (id, json!({ "seats": seats, "storage-gb": gb, "ai-credits": ai, "price-cents": cents, "note": note, "trial-ends": trial })))
                .collect();
            let list: Vec<Value> = list
                .into_iter()
                .map(|mut w| {
                    let id = w["workspace-id"].as_str().and_then(|s| s.parse::<Uuid>().ok());
                    if let Some(t) = id.and_then(|id| terms.get(&id)) {
                        w["custom"] = t.clone();
                    }
                    w
                })
                .collect();
            Ok(json!({
                "workspaces": list,
                "billing": st.config.billing,
                "plans": ["trial", "solo", "teams", "custom"],
            }))
        }
        "platform.comp-plan" => {
            let w = workspace_param(p)?;
            let plan = p["plan"].as_str().unwrap_or_default();
            if !["trial", "solo", "teams"].contains(&plan) {
                return Err(ApiError::BadRequest("plan is trial, solo or teams (custom plans: platform.set-custom-plan)".into()));
            }
            // Comping the trial extends it 14 days; Solo and Team are free of charge until uncomped.
            let n = sqlx::query(
                "UPDATE workspaces SET plan = $2, plan_status = 'active', comped = ($2 <> 'trial'),
                        trial_ends = CASE WHEN $2 = 'trial' THEN now() + make_interval(days => $3) ELSE trial_ends END
                 WHERE workspace_id = $1 AND deleted IS NULL",
            )
            .bind(w)
            .bind(plan)
            .bind(crate::billing::TRIAL_DAYS as i32)
            .execute(db)
            .await?
            .rows_affected();
            tracing::info!(admin = %user.user_id, workspace = %w, plan, "comped a plan");
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        // A custom (Enterprise) plan, set by hand without Stripe: seats, and
        // optionally storage, AI credits a month, a yearly price (for the
        // cost table) and a note.
        "platform.set-custom-plan" => {
            let w = workspace_param(p)?;
            let int = |k: &str| p[k].as_i64().filter(|n| *n >= 0);
            let seats = int("seats").filter(|n| *n >= 1).ok_or_else(|| ApiError::BadRequest("seats (1 or more) is required".into()))?;
            let n = sqlx::query(
                "UPDATE workspaces SET plan = 'custom', plan_status = 'active', comped = false, custom_seats = $2, custom_storage_gb = $3,
                        custom_ai_credits = $4, custom_price_cents = $5, custom_note = $6
                 WHERE workspace_id = $1 AND deleted IS NULL",
            )
            .bind(w)
            .bind(seats as i32)
            .bind(int("storage-gb").map(|n| n as i32))
            .bind(int("ai-credits").map(|n| n as i32))
            .bind(int("price-cents"))
            .bind(p["note"].as_str().map(str::trim).filter(|s| !s.is_empty()))
            .execute(db)
            .await?
            .rows_affected();
            tracing::info!(admin = %user.user_id, workspace = %w, seats, "set a custom plan");
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        // Set when a trial ends: in `days` from now (0 ends it now: the workspace turns read-only).
        "platform.set-trial" => {
            let w = workspace_param(p)?;
            let days = p["days"].as_i64().filter(|d| (0..=365).contains(d)).ok_or_else(|| ApiError::BadRequest("days: 0 to 365".into()))?;
            let n = sqlx::query(
                "UPDATE workspaces SET plan = 'trial', comped = false, trial_ends = now() + make_interval(days => $2)
                 WHERE workspace_id = $1 AND deleted IS NULL AND plan IN ('trial', 'free')",
            )
            .bind(w)
            .bind(days as i32)
            .execute(db)
            .await?
            .rows_affected();
            tracing::info!(admin = %user.user_id, workspace = %w, days, "set a trial's end");
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        "platform.uncomp" => {
            let w = workspace_param(p)?;
            let n = sqlx::query("UPDATE workspaces SET comped = false WHERE workspace_id = $1 AND deleted IS NULL")
                .bind(w)
                .execute(db)
                .await?
                .rows_affected();
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        "platform.suspend" => {
            let w = workspace_param(p)?;
            let reason = p["reason"].as_str().map(str::trim).filter(|r| !r.is_empty());
            let n = sqlx::query(
                "UPDATE workspaces SET suspended = coalesce(suspended, now()), suspended_reason = $2
                 WHERE workspace_id = $1 AND deleted IS NULL",
            )
            .bind(w)
            .bind(reason)
            .execute(db)
            .await?
            .rows_affected();
            // Open clients drop back and find the workspace closed.
            st.hub.publish(w, crate::hub::Event::Closed);
            tracing::info!(admin = %user.user_id, workspace = %w, "suspended a workspace");
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        "platform.unsuspend" => {
            let w = workspace_param(p)?;
            let n = sqlx::query("UPDATE workspaces SET suspended = NULL, suspended_reason = NULL WHERE workspace_id = $1 AND deleted IS NULL")
                .bind(w)
                .execute(db)
                .await?
                .rows_affected();
            tracing::info!(admin = %user.user_id, workspace = %w, "unsuspended a workspace");
            crate::account_events::workspace_changed(st, w).await;
            changed(n)
        }
        other => Err(ApiError::UnknownAction(other.to_string())),
    }
}

/// `GET /admin`: the Platform admin page (sign in first; PLATFORM_ADMINS
/// only).
pub async fn page(State(st): State<AppState>, user: Option<CurrentUser>) -> ApiResult<Response> {
    let Some(user) = user else {
        return Ok(crate::oidc::redirect("/auth/login?next=%2Fadmin"));
    };
    if !is_admin(&st, &user).await? {
        return Ok((StatusCode::FORBIDDEN, axum::response::Html(
            "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Platform admin</title>\
             <p style='font:15px system-ui;margin:40px auto;max-width:420px;padding:0 16px'>This page is for the people who run this \
             Boards server (<code>PLATFORM_ADMINS</code>). <a href='/'>Back to Boards</a></p>",
        ))
            .into_response());
    }
    Ok(crate::pages::admin())
}

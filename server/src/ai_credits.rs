//! AI credits: each plan's monthly allowance (Free 5, Solo 25, Teams 25 per
//! editor, pooled), and credits bought on top ($8 per 100, one-time, kept
//! until used). A month's use comes out of its allowance first, then out of
//! the bought credits.
//!
//! How many credits a workspace used comes from the AI meter
//! (`ai_usage::credits_used`, lane S). Before each AI turn the meter asks
//! `billing::ai_credits_left`; at zero it answers 402 `ai-credits-exhausted`.
//!
//! - `workspace.get-ai-credits {workspace-id}`: allowance, used this month,
//!   bought credits left, total left, when the allowance renews.
//! - `workspace.buy-ai-credits {workspace-id, packs}`: a Stripe Checkout (payment
//!   mode) for `packs` × 100 credits; the webhook adds them
//!   (`checkout.session.completed` with metadata kind ai-credits).

use chrono::{DateTime, Datelike, TimeZone, Utc};
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::billing::{self, f, stripe, stripe_post, AI_CREDITS_PER_PACK};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

pub fn handles(action: &str) -> bool {
    matches!(action, "workspace.get-ai-credits" | "workspace.buy-ai-credits")
}

/// The first moment of this month (UTC) and of the next.
fn month_bounds(now: DateTime<Utc>) -> (DateTime<Utc>, DateTime<Utc>) {
    let start = Utc.with_ymd_and_hms(now.year(), now.month(), 1, 0, 0, 0).unwrap();
    let (y, m) = if now.month() == 12 { (now.year() + 1, 1) } else { (now.year(), now.month() + 1) };
    (start, Utc.with_ymd_and_hms(y, m, 1, 0, 0, 0).unwrap())
}

/// The monthly allowance of `w`: None (no limit) with billing off. Solo
/// and the trial 25; Team 25 per purchased seat, pooled; custom as set.
pub async fn allowance(st: &AppState, w: Uuid) -> ApiResult<Option<i64>> {
    Ok(billing::entitlement(st, w).await?.ai_credits)
}

/// The state of `w`'s credits: (allowance, used this month, bought left).
/// Also records this month's use beyond the allowance, which is what the
/// bought credits paid for.
/// (On connection `c`: the AI meter reads it holding the workspace's credit
/// lock, ai_usage::reserve.)
pub async fn state(c: &mut sqlx::PgConnection, w: Uuid, allowance: i64) -> ApiResult<(f64, f64)> {
    let (start, _) = month_bounds(Utc::now());
    let used: f64 = sqlx::query_scalar("SELECT COALESCE(sum(credits), 0)::float8 FROM ai_usage WHERE workspace_id = $1 AND created >= $2")
        .bind(w)
        .bind(start)
        .fetch_one(&mut *c)
        .await?;
    let overflow = (used - allowance as f64).max(0.0);
    if overflow > 0.0 {
        sqlx::query(
            "INSERT INTO ai_credit_overflow (workspace_id, month, overflow) VALUES ($1, $2, $3)
             ON CONFLICT (workspace_id, month) DO UPDATE SET overflow = greatest(ai_credit_overflow.overflow, EXCLUDED.overflow)",
        )
        .bind(w)
        .bind(start.date_naive())
        .bind(overflow)
        .execute(&mut *c)
        .await?;
    }
    let (bought, spent): (f64, f64) = sqlx::query_as(
        "SELECT (SELECT coalesce(sum(credits), 0)::float8 FROM ai_credit_grants WHERE workspace_id = $1),
                (SELECT coalesce(sum(overflow), 0)::float8 FROM ai_credit_overflow WHERE workspace_id = $1)",
    )
    .bind(w)
    .fetch_one(&mut *c)
    .await?;
    Ok((used, (bought - spent).max(0.0)))
}

/// The credits `w` has left: this month's allowance not used yet plus the
/// bought ones. None: no limit (billing off).
pub async fn left(st: &AppState, w: Uuid) -> ApiResult<Option<f64>> {
    let Some(allowance) = allowance(st, w).await? else { return Ok(None) };
    let (used, bought_left) = state(&mut *st.db.acquire().await?, w, allowance).await?;
    Ok(Some((allowance as f64 - used).max(0.0) + bought_left))
}

/// What the Usage and Billing pages show.
pub async fn info(st: &AppState, w: Uuid) -> ApiResult<Value> {
    let Some(allowance) = allowance(st, w).await? else {
        return Ok(json!({ "unlimited?": true }));
    };
    let (used, bought_left) = state(&mut *st.db.acquire().await?, w, allowance).await?;
    let (_, next) = month_bounds(Utc::now());
    Ok(json!({
        "unlimited?": false,
        "allowance": allowance,
        "used": used,
        "allowance-left": (allowance as f64 - used).max(0.0),
        "bought-left": bought_left,
        "left": (allowance as f64 - used).max(0.0) + bought_left,
        "renews": next,
        "pack-credits": AI_CREDITS_PER_PACK,
        "pack-cents": billing::AI_CREDITS_CENTS,
        "can-buy?": st.config.stripe.as_ref().is_some_and(|s| s.price_ai_credits.is_some()),
    }))
}

/// Adds the credits of a paid Checkout session (once per session).
/// (In the webhook's transaction: billing::handle_event.) The workspace it added to.
pub async fn grant_from_checkout(tx: &mut sqlx::PgConnection, session: &Value) -> ApiResult<Option<Uuid>> {
    if session["payment_status"].as_str() != Some("paid") {
        return Ok(None);
    }
    let Some(w) = session["metadata"]["workspace_id"].as_str().and_then(|s| s.parse::<Uuid>().ok()) else { return Ok(None) };
    let credits: f64 = session["metadata"]["credits"].as_str().and_then(|s| s.parse().ok()).unwrap_or(0.0);
    if !(credits > 0.0 && credits.is_finite()) {
        return Ok(None);
    }
    let by: Option<Uuid> = session["metadata"]["user_id"].as_str().and_then(|s| s.parse().ok());
    sqlx::query(
        "INSERT INTO ai_credit_grants (grant_id, workspace_id, credits, stripe_session, granted_by) VALUES ($1, $2, $3, $4, $5)
         ON CONFLICT (stripe_session) DO NOTHING",
    )
    .bind(Uuid::new_v4())
    .bind(w)
    .bind(credits)
    .bind(session["id"].as_str())
    .bind(by)
    .execute(&mut *tx)
    .await?;
    Ok(Some(w))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let w: Uuid = p["workspace-id"].as_str().and_then(|s| s.parse().ok()).ok_or_else(|| ApiError::BadRequest("workspace-id is required".into()))?;
    Ok(match action {
        "workspace.get-ai-credits" => {
            ws::require(&st.db, w, user, Role::Viewer).await?;
            info(st, w).await?
        }
        "workspace.buy-ai-credits" => {
            ws::require(&st.db, w, user, Role::Admin).await?;
            if !st.config.billing {
                return Err(ApiError::BadRequest("Billing is off on this server: AI isn't metered.".into()));
            }
            let packs = p["packs"].as_i64().unwrap_or(1);
            if !(1..=50).contains(&packs) {
                return Err(ApiError::BadRequest("Buy between 1 and 50 packs of 100 credits.".into()));
            }
            let price = stripe(st)?
                .price_ai_credits
                .clone()
                .ok_or_else(|| ApiError::BadRequest("AI credits aren't for sale on this server".into()))?;
            let customer = billing::ensure_customer(st, w, user.user_id).await?;
            let base = &st.config.public_url;
            let session = stripe_post(
                st,
                "checkout/sessions",
                &[
                    f("mode", "payment"),
                    f("customer", &customer),
                    f("client_reference_id", w),
                    f("line_items[0][price]", price),
                    f("line_items[0][quantity]", packs),
                    f("metadata[kind]", "ai-credits"),
                    f("metadata[workspace_id]", w),
                    f("metadata[user_id]", user.user_id),
                    f("metadata[credits]", packs * AI_CREDITS_PER_PACK),
                    f("success_url", format!("{base}/?checkout=ai-credits")),
                    f("cancel_url", format!("{base}/?checkout=canceled")),
                ],
            )
            .await?;
            json!({ "url": session["url"] })
        }
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn months() {
        let (a, b) = month_bounds(Utc.with_ymd_and_hms(2026, 12, 15, 10, 0, 0).unwrap());
        assert_eq!(a, Utc.with_ymd_and_hms(2026, 12, 1, 0, 0, 0).unwrap());
        assert_eq!(b, Utc.with_ymd_and_hms(2027, 1, 1, 0, 0, 0).unwrap());
    }
}

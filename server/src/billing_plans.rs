//! Billing details in the app (the original's `workspace.state.sub` and
//! `settings.plans.*`), for the plans of docs/PRICING.md ("Chosen
//! pricing"): Solo by the year; Teams per editor, by the month or the year;
//! extra storage in blocks of 100 GB, billed with the plan.
//!
//! - `workspace.get-billing-info {workspace-id}`: the subscription (plan,
//!   interval, editors billed, status, the period's end, whether it cancels
//!   then, a downgrade waiting for it), the prices, the editors and the
//!   free viewers, storage blocks, AI credits, and where to ask for invoicing.
//! - `workspace.preview-plan {workspace-id, plan, interval}`: what a change
//!   would do. An upgrade (Solo to Teams, Teams monthly to yearly) happens
//!   now and charges the prorated difference: Stripe's invoice preview gives
//!   the amount due, the tax and the lines. A downgrade happens when the
//!   period ends, without a refund.
//! - `workspace.confirm-switch-plan`, `workspace.downgrade-subscription`,
//!   `workspace.cancel-downgrade`, `workspace.cancel`, `workspace.resume`.
//! - `workspace.set-storage-blocks {workspace-id, blocks}`: extra storage.
//!
//! Teams' quantity is the number of editors (owner, admins, members), never
//! less than one: viewers, commenters and guests are free. It follows the
//! workspace (`seats_changed` from every membership change, and a worker that
//! syncs it): more editors are charged now, prorated; fewer apply from the
//! next renewal.
//!
//! Owners and admins only.

use std::collections::HashSet;
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::billing::{f, plan_of, stripe, stripe_get, stripe_post, PLANS, SOLO_YEAR_CENTS, TEAMS_MONTH_CENTS, TEAMS_YEAR_CENTS};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// A block of extra storage: 100 GB for $1.30 a month (Hetzner's object
/// storage and egress, Stripe's fee and a thin margin; docs/PRICING.md).
pub const STORAGE_BLOCK_GB: i64 = 100;
pub const STORAGE_BLOCK_MONTH_CENTS: i64 = 130;

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "workspace.get-billing-info"
            | "workspace.preview-plan"
            | "workspace.confirm-switch-plan"
            | "workspace.downgrade-subscription"
            | "workspace.cancel-downgrade"
            | "workspace.cancel"
            | "workspace.resume"
            | "workspace.set-storage-blocks"
    )
}

fn rank(plan: &str) -> i32 {
    match plan {
        "teams" => 2,
        "solo" => 1,
        _ => 0,
    }
}

/// Whether moving from (plan, interval) to the other is an upgrade (now) or
/// a downgrade (at the period's end): a bigger plan, or the same plan by the
/// year instead of the month.
pub fn is_upgrade(from: (&str, &str), to: (&str, &str)) -> bool {
    let year = |i: &str| i32::from(i == "year");
    rank(to.0) > rank(from.0) || (rank(to.0) == rank(from.0) && year(to.1) > year(from.1))
}

/// The configured Stripe price of `plan` paid every `interval`. Solo is
/// yearly only.
pub(crate) fn price_id(st: &AppState, plan: &str, interval: &str) -> ApiResult<String> {
    let s = stripe(st)?;
    let id = match (plan, interval) {
        ("solo", "year") => s.price_solo_annual.clone(),
        ("solo", _) => return Err(ApiError::BadRequest("Solo is billed by the year.".into())),
        ("teams", "month") => s.price_teams.clone(),
        ("teams", "year") => s.price_teams_annual.clone(),
        _ => return Err(ApiError::BadRequest(format!("unknown plan {plan} ({interval})"))),
    };
    id.ok_or_else(|| ApiError::BadRequest(format!("{plan} isn't offered by the {interval} on this server")))
}

/// The price of `plan` (per editor for Teams) in cents.
pub fn plan_cents(plan: &str, interval: &str) -> i64 {
    match (plan, interval) {
        ("solo", _) => SOLO_YEAR_CENTS,
        ("teams", "year") => TEAMS_YEAR_CENTS,
        ("teams", _) => TEAMS_MONTH_CENTS,
        _ => 0,
    }
}

/// Which plan and interval a Stripe price id is.
fn plan_of_price(st: &AppState, price: &str) -> Option<(&'static str, &'static str)> {
    let s = st.config.stripe.as_ref()?;
    [(&s.price_solo_annual, ("solo", "year")), (&s.price_teams, ("teams", "month")), (&s.price_teams_annual, ("teams", "year"))]
        .into_iter()
        .find(|(id, _)| id.as_deref() == Some(price))
        .map(|(_, p)| p)
}

/// The storage block price that goes with a subscription paid every `interval`.
fn storage_price(st: &AppState, interval: &str) -> ApiResult<String> {
    let s = stripe(st)?;
    let id = if interval == "year" { s.price_storage_annual.clone() } else { s.price_storage.clone() };
    id.ok_or_else(|| ApiError::BadRequest("Extra storage isn't offered on this server.".into()))
}

fn is_storage_price(st: &AppState, price: &str) -> bool {
    st.config.stripe.as_ref().is_some_and(|s| s.price_storage.as_deref() == Some(price) || s.price_storage_annual.as_deref() == Some(price))
}

/// How many of `plan` to bill workspace `w`: its editors for Teams (at
/// least one), one for Solo.
pub async fn seats(st: &AppState, w: Uuid, plan: &str) -> ApiResult<i64> {
    Ok(if plan == "teams" { crate::billing::editors(&st.db, w).await?.max(1) } else { 1 })
}

fn str_param(p: &Value, key: &str) -> ApiResult<String> {
    p[key].as_str().map(str::to_string).ok_or_else(|| ApiError::BadRequest(format!("{key} is required")))
}

/// The plan and interval asked for (`plan`, or the original's `plan-id`).
/// Solo's interval is always the year.
fn target(p: &Value) -> ApiResult<(String, String)> {
    let plan = p["plan"].as_str().or(p["plan-id"].as_str()).ok_or_else(|| ApiError::BadRequest("plan is required".into()))?;
    let interval = if plan == "solo" { "year" } else { p["interval"].as_str().unwrap_or("month") };
    if !["solo", "teams"].contains(&plan) || !["month", "year"].contains(&interval) {
        return Err(ApiError::BadRequest("plan is solo or teams, interval month or year".into()));
    }
    Ok((plan.to_string(), interval.to_string()))
}

/// A workspace's Stripe subscription as the app needs it.
struct Sub {
    id: String,
    customer: String,
    item: String,
    price: String,
    quantity: i64,
    plan: String,
    interval: String,
    status: String,
    cancel_at_period_end: bool,
    period_start: i64,
    period_end: i64,
    amount: i64,
    schedule: Option<String>,
    /// The extra storage item, if any: (item id, blocks).
    storage: Option<(String, i64)>,
}

async fn subscription(st: &AppState, w: Uuid) -> ApiResult<Option<Sub>> {
    let id: Option<String> = sqlx::query_scalar("SELECT stripe_subscription FROM workspaces WHERE workspace_id = $1")
        .bind(w)
        .fetch_optional(&st.db)
        .await?
        .flatten();
    let Some(id) = id else { return Ok(None) };
    let s = stripe_get(st, &format!("subscriptions/{id}"), &[]).await?;
    let items: Vec<Value> = s["items"]["data"].as_array().cloned().unwrap_or_default();
    let price_of = |i: &Value| i["price"]["id"].as_str().unwrap_or_default().to_string();
    let item = items.iter().find(|i| !is_storage_price(st, &price_of(i))).cloned().unwrap_or(Value::Null);
    let storage = items
        .iter()
        .find(|i| is_storage_price(st, &price_of(i)))
        .map(|i| (i["id"].as_str().unwrap_or_default().to_string(), i["quantity"].as_i64().unwrap_or(0)));
    let price = price_of(&item);
    let (plan, interval) = plan_of_price(st, &price).map(|(p, i)| (p.to_string(), i.to_string())).unwrap_or_else(|| {
        (s["metadata"]["plan"].as_str().unwrap_or("solo").to_string(), item["price"]["recurring"]["interval"].as_str().unwrap_or("year").to_string())
    });
    // Newer Stripe API versions keep the period on the item.
    let period = |k: &str| s[k].as_i64().or(item[k].as_i64()).unwrap_or(0);
    let quantity = item["quantity"].as_i64().unwrap_or(1);
    Ok(Some(Sub {
        id,
        customer: s["customer"].as_str().unwrap_or_default().to_string(),
        item: item["id"].as_str().unwrap_or_default().to_string(),
        price,
        quantity,
        plan,
        interval,
        status: s["status"].as_str().unwrap_or_default().to_string(),
        cancel_at_period_end: s["cancel_at_period_end"].as_bool().unwrap_or(false),
        period_start: period("current_period_start"),
        period_end: period("current_period_end"),
        amount: item["price"]["unit_amount"].as_i64().unwrap_or(0) * quantity,
        schedule: s["schedule"].as_str().map(str::to_string),
        storage,
    }))
}

async fn require_sub(st: &AppState, w: Uuid) -> ApiResult<Sub> {
    let sub = subscription(st, w).await?.ok_or_else(|| ApiError::BadRequest("This workspace has no subscription: upgrade first.".into()))?;
    if sub.status == "canceled" {
        return Err(ApiError::BadRequest("This subscription has ended: upgrade again.".into()));
    }
    Ok(sub)
}

/// The plan a schedule moves to when the period ends, if any.
async fn pending_change(st: &AppState, sub: &Sub) -> ApiResult<Option<Value>> {
    let Some(schedule) = &sub.schedule else { return Ok(None) };
    let s = stripe_get(st, &format!("subscription_schedules/{schedule}"), &[]).await?;
    if !matches!(s["status"].as_str(), Some("active" | "not_started")) {
        return Ok(None);
    }
    let Some(next) = s["phases"].as_array().and_then(|p| p.get(1)) else { return Ok(None) };
    let price = next["items"][0]["price"].as_str().or(next["items"][0]["price"]["id"].as_str()).unwrap_or_default();
    Ok(plan_of_price(st, price).map(|(plan, interval)| json!({ "plan": plan, "interval": interval, "starts": next["start_date"] })))
}

/// Teams to Solo: Solo has one editor (viewers and commenters may stay).
async fn check_fits(st: &AppState, w: Uuid, plan: &str) -> ApiResult<()> {
    if plan == "solo" && crate::billing::editors(&st.db, w).await? > 1 {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "too-many-editors",
            "Solo has one editor: make the others viewers or commenters (they're free), or remove them, first.".into(),
        ));
    }
    Ok(())
}

/// Releases a schedule (a downgrade waiting), keeping the subscription.
async fn release(st: &AppState, sub: &Sub) -> ApiResult<()> {
    if let Some(schedule) = &sub.schedule {
        stripe_post(st, &format!("subscription_schedules/{schedule}/release"), &[]).await?;
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// Seats follow the editors

fn dirty() -> &'static Mutex<HashSet<Uuid>> {
    static DIRTY: OnceLock<Mutex<HashSet<Uuid>>> = OnceLock::new();
    DIRTY.get_or_init(|| Mutex::new(HashSet::new()))
}

/// Workspace `w`'s members changed: its Teams quantity is checked soon.
pub fn seats_changed(w: Uuid) {
    dirty().lock().unwrap().insert(w);
}

/// Sets the Teams quantity of `w` to its editors: more are charged now,
/// prorated; fewer apply from the next renewal (no credit for the period
/// already paid). Answers the quantity billed, if it changed.
pub async fn sync_seats(st: &AppState, w: Uuid) -> ApiResult<Option<i64>> {
    let Some(sub) = subscription(st, w).await? else { return Ok(None) };
    if sub.plan != "teams" || sub.status == "canceled" {
        return Ok(None);
    }
    let want = seats(st, w, "teams").await?;
    if want == sub.quantity {
        return Ok(None);
    }
    let behavior = if want > sub.quantity { "always_invoice" } else { "none" };
    stripe_post(
        st,
        &format!("subscriptions/{}", sub.id),
        &[f("items[0][id]", &sub.item), f("items[0][quantity]", want), f("proration_behavior", behavior)],
    )
    .await?;
    sqlx::query("UPDATE workspaces SET billed_quantity = $2 WHERE workspace_id = $1").bind(w).bind(want as i32).execute(&st.db).await?;
    tracing::info!(workspace = %w, from = sub.quantity, to = want, "Teams editors billed changed");
    Ok(Some(want))
}

/// Syncs the seats of the workspaces whose members changed, every few seconds.
pub fn spawn_seat_worker(st: AppState) {
    if !st.config.billing || st.config.stripe.is_none() {
        return;
    }
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_secs(2)).await;
            let batch: Vec<Uuid> = dirty().lock().unwrap().drain().collect();
            for w in batch {
                if let Err(e) = sync_seats(&st, w).await {
                    tracing::warn!(workspace = %w, error = %e, "couldn't sync the Teams editors billed");
                    seats_changed(w);
                }
            }
        }
    });
}

// ---------------------------------------------------------------------------

fn contact_url(st: &AppState) -> Option<String> {
    std::env::var("BILLING_CONTACT_URL")
        .ok()
        .filter(|s| !s.is_empty())
        .or_else(|| st.config.platform_admins.first().map(|e| format!("mailto:{e}")))
}

pub async fn call(st: &AppState, user: &crate::auth::CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let w: Uuid = str_param(p, "workspace-id")?.parse().map_err(|_| ApiError::BadRequest("workspace-id".into()))?;
    crate::workspaces::require(&st.db, w, user, crate::workspaces::Role::Admin).await?;
    if !st.config.billing {
        return Err(ApiError::BadRequest("Billing is off on this server.".into()));
    }
    Ok(match action {
        "workspace.get-billing-info" => {
            let plan = plan_of(st, w).await?;
            let mut prices = vec![];
            for (id, name) in PLANS {
                for interval in ["month", "year"] {
                    if price_id(st, id, interval).is_ok() {
                        prices.push(json!({ "plan": id, "name": name, "interval": interval, "price-cents": plan_cents(id, interval),
                            "per-editor": *id == "teams", "editors": if *id == "solo" { json!(1) } else { Value::Null } }));
                    }
                }
            }
            let editors = crate::billing::editors(&st.db, w).await?;
            let members = crate::workspaces::member_count(&st.db, w).await?;
            let sub = subscription(st, w).await?;
            let pending = match &sub {
                Some(s) => pending_change(st, s).await?,
                None => None,
            };
            let blocks: i32 = sqlx::query_scalar("SELECT storage_blocks FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(&st.db).await?;
            let s = stripe(st)?;
            json!({
                "plan": plan.plan, "comped": plan.comped, "prices": prices,
                "annual?": prices.iter().any(|p| p["interval"] == "year"),
                "editors": editors, "free-members": members - editors,
                "subscription": sub.as_ref().map(|s| json!({
                    "plan": s.plan, "interval": s.interval, "status": s.status, "amount-cents": s.amount, "quantity": s.quantity,
                    "cancel-at-period-end": s.cancel_at_period_end, "period-end": s.period_end,
                })),
                "pending-change": pending,
                "storage": {
                    "blocks": blocks, "block-gb": STORAGE_BLOCK_GB, "block-month-cents": STORAGE_BLOCK_MONTH_CENTS,
                    "limit": crate::billing::storage_limit(st, w).await?,
                    "can-buy?": s.price_storage.is_some() && sub.as_ref().is_some_and(|s| s.status != "canceled"),
                },
                "ai-credits": crate::ai_credits::info(st, w).await?,
                "contact-url": contact_url(st),
            })
        }
        "workspace.preview-plan" => {
            let (plan, interval) = target(p)?;
            let sub = require_sub(st, w).await?;
            let new_price = price_id(st, &plan, &interval)?;
            if new_price == sub.price {
                return Err(ApiError::BadRequest("That's the current plan.".into()));
            }
            let fits = check_fits(st, w, &plan).await;
            let quantity = seats(st, w, &plan).await?;
            let next_cents = plan_cents(&plan, &interval) * quantity;
            if is_upgrade((&sub.plan, &sub.interval), (&plan, &interval)) {
                let inv = stripe_post(
                    st,
                    "invoices/create_preview",
                    &[
                        f("customer", &sub.customer),
                        f("subscription", &sub.id),
                        f("subscription_details[items][0][id]", &sub.item),
                        f("subscription_details[items][0][price]", &new_price),
                        f("subscription_details[items][0][quantity]", quantity),
                        f("subscription_details[proration_behavior]", "always_invoice"),
                    ],
                )
                .await?;
                let tax: i64 = inv["total_taxes"]
                    .as_array()
                    .or(inv["total_tax_amounts"].as_array())
                    .map(|t| t.iter().filter_map(|x| x["amount"].as_i64()).sum())
                    .or(inv["tax"].as_i64())
                    .unwrap_or(0);
                let lines: Vec<Value> = inv["lines"]["data"]
                    .as_array()
                    .map(|l| l.iter().map(|x| json!({ "description": x["description"], "amount-cents": x["amount"] })).collect())
                    .unwrap_or_default();
                json!({
                    "when": "now", "plan": plan, "interval": interval, "quantity": quantity,
                    "amount-due-cents": inv["amount_due"], "subtotal-cents": inv["subtotal"], "tax-cents": tax,
                    "total-cents": inv["total"], "currency": inv["currency"], "lines": lines,
                    "next-amount-cents": next_cents, "next-date": inv["period_end"].as_i64().filter(|e| *e > 0).unwrap_or(sub.period_end),
                    "blocked": fits.err().map(|e| e.to_string()),
                })
            } else {
                json!({
                    "when": "period-end", "plan": plan, "interval": interval, "quantity": quantity, "amount-due-cents": 0,
                    "starts": sub.period_end, "next-amount-cents": next_cents, "current-amount-cents": sub.amount,
                    "blocked": fits.err().map(|e| e.to_string()),
                })
            }
        }
        "workspace.confirm-switch-plan" => {
            let (plan, interval) = target(p)?;
            let sub = require_sub(st, w).await?;
            if !is_upgrade((&sub.plan, &sub.interval), (&plan, &interval)) {
                return Err(ApiError::BadRequest("That's a downgrade: it happens at the end of the period.".into()));
            }
            check_fits(st, w, &plan).await?;
            let new_price = price_id(st, &plan, &interval)?;
            if sub.storage.is_some() && interval != sub.interval {
                return Err(ApiError::BadRequest("Remove the extra storage before changing how often you pay, then add it again.".into()));
            }
            // A downgrade waiting would undo this one at the period's end.
            release(st, &sub).await?;
            let updated = stripe_post(
                st,
                &format!("subscriptions/{}", sub.id),
                &[
                    f("items[0][id]", &sub.item),
                    f("items[0][price]", &new_price),
                    f("items[0][quantity]", seats(st, w, &plan).await?),
                    f("proration_behavior", "always_invoice"),
                    // The card is charged now; if it's declined nothing changes.
                    f("payment_behavior", "error_if_incomplete"),
                    f("cancel_at_period_end", "false"),
                    f("metadata[plan]", &plan),
                    f("metadata[workspace_id]", w),
                ],
            )
            .await?;
            if updated["status"].as_str() == Some("active") || updated["status"].as_str() == Some("trialing") {
                sqlx::query(
                    "UPDATE workspaces SET plan = $2, plan_status = 'active', billing_interval = $3, billed_quantity = $4 WHERE workspace_id = $1 AND NOT comped",
                )
                .bind(w)
                .bind(&plan)
                .bind(&interval)
                .bind(seats(st, w, &plan).await? as i32)
                .execute(&st.db)
                .await?;
                crate::account_events::workspace_changed(st, w).await;
            }
            json!({ "plan": plan, "interval": interval })
        }
        "workspace.downgrade-subscription" => {
            let (plan, interval) = target(p)?;
            let sub = require_sub(st, w).await?;
            if is_upgrade((&sub.plan, &sub.interval), (&plan, &interval)) || price_id(st, &plan, &interval)? == sub.price {
                return Err(ApiError::BadRequest("That isn't a downgrade.".into()));
            }
            check_fits(st, w, &plan).await?;
            let new_price = price_id(st, &plan, &interval)?;
            release(st, &sub).await?;
            let schedule = stripe_post(st, "subscription_schedules", &[f("from_subscription", &sub.id)]).await?;
            let id = schedule["id"].as_str().unwrap_or_default().to_string();
            stripe_post(
                st,
                &format!("subscription_schedules/{id}"),
                &[
                    f("end_behavior", "release"),
                    f("phases[0][items][0][price]", &sub.price),
                    f("phases[0][items][0][quantity]", sub.quantity),
                    f("phases[0][start_date]", sub.period_start),
                    f("phases[0][end_date]", sub.period_end),
                    f("phases[1][items][0][price]", &new_price),
                    f("phases[1][items][0][quantity]", seats(st, w, &plan).await?),
                    f("phases[1][metadata][plan]", &plan),
                    f("phases[1][metadata][workspace_id]", w),
                    f("phases[1][proration_behavior]", "none"),
                ],
            )
            .await?;
            json!({ "plan": plan, "interval": interval, "starts": sub.period_end })
        }
        "workspace.cancel-downgrade" => {
            let sub = require_sub(st, w).await?;
            if sub.schedule.is_none() {
                return Err(ApiError::BadRequest("No downgrade is waiting.".into()));
            }
            release(st, &sub).await?;
            json!({})
        }
        "workspace.cancel" => {
            let sub = require_sub(st, w).await?;
            release(st, &sub).await?;
            stripe_post(st, &format!("subscriptions/{}", sub.id), &[f("cancel_at_period_end", "true")]).await?;
            json!({ "period-end": sub.period_end })
        }
        "workspace.resume" => {
            let sub = require_sub(st, w).await?;
            stripe_post(st, &format!("subscriptions/{}", sub.id), &[f("cancel_at_period_end", "false")]).await?;
            json!({})
        }
        "workspace.set-storage-blocks" => {
            let blocks = p["blocks"].as_i64().filter(|b| (0..=100).contains(b)).ok_or_else(|| ApiError::BadRequest("blocks: 0 to 100".into()))?;
            let sub = require_sub(st, w).await?;
            let current = sub.storage.as_ref().map(|s| s.1).unwrap_or(0);
            if blocks != current {
                // More now, prorated; fewer from the next renewal.
                let behavior = if blocks > current { "always_invoice" } else { "none" };
                let mut form = vec![f("proration_behavior", behavior)];
                match (&sub.storage, blocks) {
                    (Some((item, _)), 0) => {
                        form.push(f("items[0][id]", item));
                        form.push(f("items[0][deleted]", "true"));
                    }
                    (Some((item, _)), n) => {
                        form.push(f("items[0][id]", item));
                        form.push(f("items[0][quantity]", n));
                    }
                    (None, n) => {
                        form.push(f("items[0][price]", storage_price(st, &sub.interval)?));
                        form.push(f("items[0][quantity]", n));
                    }
                }
                if blocks > current {
                    form.push(f("payment_behavior", "error_if_incomplete"));
                }
                stripe_post(st, &format!("subscriptions/{}", sub.id), &form).await?;
            }
            sqlx::query("UPDATE workspaces SET storage_blocks = $2 WHERE workspace_id = $1").bind(w).bind(blocks as i32).execute(&st.db).await?;
            crate::account_events::workspace_changed(st, w).await;
            json!({ "blocks": blocks, "limit": crate::billing::storage_limit(st, w).await? })
        }
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn upgrades_and_downgrades() {
        assert!(is_upgrade(("solo", "year"), ("teams", "month")), "a bigger plan, by the month");
        assert!(is_upgrade(("teams", "month"), ("teams", "year")));
        assert!(!is_upgrade(("teams", "year"), ("teams", "month")));
        assert!(!is_upgrade(("teams", "month"), ("solo", "year")));
        assert!(!is_upgrade(("solo", "year"), ("solo", "year")));
    }

    #[test]
    fn prices() {
        assert_eq!(plan_cents("solo", "year"), 4800);
        assert_eq!(plan_cents("teams", "month"), 800);
        assert_eq!(plan_cents("teams", "year"), 7200);
    }
}

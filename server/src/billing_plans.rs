//! Billing details in the app (the original's `workspace.state.sub` and
//! `settings.plans.*`): compare the plans, pay by the month or the year,
//! change plan with a summary of what changes, downgrade or cancel at the
//! end of the period. A workspace without a subscription still starts one
//! through Stripe Checkout (`workspace.checkout`).
//!
//! - `workspace.get-billing-info {workspace-id}`: the subscription (plan,
//!   interval, status, the period's end, whether it cancels then, a
//!   downgrade waiting for it) and the prices of each plan and interval.
//! - `workspace.preview-plan {workspace-id, plan, interval}`: what a change
//!   would do. An upgrade (a bigger plan, or monthly to yearly) happens now
//!   and charges the prorated difference: Stripe's invoice preview gives the
//!   amount due, the tax and the lines. A downgrade happens when the period
//!   ends, without a refund.
//! - `workspace.confirm-switch-plan {workspace-id, plan, interval}`: an upgrade.
//! - `workspace.downgrade-subscription {workspace-id, plan, interval}`: a
//!   downgrade, through a Stripe subscription schedule;
//!   `workspace.cancel-downgrade` undoes it.
//! - `workspace.cancel` (at the period's end) and `workspace.resume`.
//!
//! Owners and admins only. Prices come from Stripe (STRIPE_PRICE_SOLO,
//! STRIPE_PRICE_TEAMS and the yearly STRIPE_PRICE_SOLO_ANNUAL,
//! STRIPE_PRICE_TEAMS_ANNUAL).

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::billing::{f, plan_of, stripe, stripe_get, stripe_post, PLANS};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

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
    )
}

/// How big a plan is, to tell upgrades from downgrades.
fn rank(plan: &str) -> i32 {
    match plan {
        "teams" => 2,
        "solo" => 1,
        _ => 0,
    }
}

fn interval_rank(interval: &str) -> i32 {
    if interval == "year" {
        1
    } else {
        0
    }
}

/// Whether moving from (plan, interval) to the other is an upgrade (now) or
/// a downgrade (at the period's end). A bigger plan is an upgrade even when
/// paid by the month instead of the year.
pub fn is_upgrade(from: (&str, &str), to: (&str, &str)) -> bool {
    let (fp, fi) = (rank(from.0), interval_rank(from.1));
    let (tp, ti) = (rank(to.0), interval_rank(to.1));
    tp > fp || (tp == fp && ti > fi)
}

/// The configured Stripe price of `plan` paid every `interval`.
pub(crate) fn price_id(st: &AppState, plan: &str, interval: &str) -> ApiResult<String> {
    let s = stripe(st)?;
    let id = match (plan, interval) {
        ("solo", "month") => s.price_solo.clone(),
        ("teams", "month") => s.price_teams.clone(),
        ("solo", "year") => s.price_solo_annual.clone(),
        ("teams", "year") => s.price_teams_annual.clone(),
        _ => return Err(ApiError::BadRequest(format!("unknown plan {plan} ({interval})"))),
    };
    id.ok_or_else(|| ApiError::BadRequest(format!("{plan} isn't offered by the {interval} on this server")))
}

/// Which plan and interval a Stripe price id is.
fn plan_of_price(st: &AppState, price: &str) -> Option<(&'static str, &'static str)> {
    let s = st.config.stripe.as_ref()?;
    [
        (&s.price_solo, ("solo", "month")),
        (&s.price_teams, ("teams", "month")),
        (&s.price_solo_annual, ("solo", "year")),
        (&s.price_teams_annual, ("teams", "year")),
    ]
    .into_iter()
    .find(|(id, _)| id.as_deref() == Some(price))
    .map(|(_, p)| p)
}

fn str_param(p: &Value, key: &str) -> ApiResult<String> {
    p[key].as_str().map(str::to_string).ok_or_else(|| ApiError::BadRequest(format!("{key} is required")))
}

/// The plan and interval asked for (`plan`, or the original's `plan-id`).
fn target(p: &Value) -> ApiResult<(String, String)> {
    let plan = p["plan"].as_str().or(p["plan-id"].as_str()).ok_or_else(|| ApiError::BadRequest("plan is required".into()))?;
    let interval = p["interval"].as_str().unwrap_or("month");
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
    plan: String,
    interval: String,
    status: String,
    cancel_at_period_end: bool,
    period_start: i64,
    period_end: i64,
    amount: i64,
    schedule: Option<String>,
}

async fn subscription(st: &AppState, w: Uuid) -> ApiResult<Option<Sub>> {
    let id: Option<String> = sqlx::query_scalar("SELECT stripe_subscription FROM workspaces WHERE workspace_id = $1")
        .bind(w)
        .fetch_optional(&st.db)
        .await?
        .flatten();
    let Some(id) = id else { return Ok(None) };
    let s = stripe_get(st, &format!("subscriptions/{id}"), &[]).await?;
    let item = &s["items"]["data"][0];
    let price = item["price"]["id"].as_str().unwrap_or_default().to_string();
    let (plan, interval) = plan_of_price(st, &price)
        .map(|(p, i)| (p.to_string(), i.to_string()))
        .unwrap_or_else(|| (s["metadata"]["plan"].as_str().unwrap_or("solo").to_string(), item["price"]["recurring"]["interval"].as_str().unwrap_or("month").to_string()));
    // Newer Stripe API versions keep the period on the item.
    let period = |k: &str| s[k].as_i64().or(item[k].as_i64()).unwrap_or(0);
    Ok(Some(Sub {
        id,
        customer: s["customer"].as_str().unwrap_or_default().to_string(),
        item: item["id"].as_str().unwrap_or_default().to_string(),
        price,
        plan,
        interval,
        status: s["status"].as_str().unwrap_or_default().to_string(),
        cancel_at_period_end: s["cancel_at_period_end"].as_bool().unwrap_or(false),
        period_start: period("current_period_start"),
        period_end: period("current_period_end"),
        amount: item["price"]["unit_amount"].as_i64().unwrap_or(0) * item["quantity"].as_i64().unwrap_or(1),
        schedule: s["schedule"].as_str().map(str::to_string),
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

/// The amount of a Stripe price, in cents.
async fn price_cents(st: &AppState, id: &str) -> ApiResult<i64> {
    Ok(stripe_get(st, &format!("prices/{id}"), &[]).await?["unit_amount"].as_i64().unwrap_or(0))
}

/// Teams to Solo: Solo is for one member.
async fn check_fits(st: &AppState, w: Uuid, plan: &str) -> ApiResult<()> {
    if plan == "solo" && crate::workspaces::member_count(&st.db, w).await? > 1 {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "too-many-members",
            "Solo is for one member: remove the others from the workspace first.".into(),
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
            for (id, name, _) in PLANS {
                for interval in ["month", "year"] {
                    if let Ok(price) = price_id(st, id, interval) {
                        prices.push(json!({ "plan": id, "name": name, "interval": interval, "price-cents": price_cents(st, &price).await?,
                            "members": if *id == "solo" { json!(1) } else { Value::Null } }));
                    }
                }
            }
            let sub = subscription(st, w).await?;
            let pending = match &sub {
                Some(s) => pending_change(st, s).await?,
                None => None,
            };
            json!({
                "plan": plan.plan, "comped": plan.comped, "prices": prices,
                "annual?": prices.iter().any(|p| p["interval"] == "year"),
                "subscription": sub.map(|s| json!({
                    "plan": s.plan, "interval": s.interval, "status": s.status, "amount-cents": s.amount,
                    "cancel-at-period-end": s.cancel_at_period_end, "period-end": s.period_end,
                })),
                "pending-change": pending,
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
            let next_cents = price_cents(st, &new_price).await?;
            if is_upgrade((&sub.plan, &sub.interval), (&plan, &interval)) {
                let inv = stripe_post(
                    st,
                    "invoices/create_preview",
                    &[
                        f("customer", &sub.customer),
                        f("subscription", &sub.id),
                        f("subscription_details[items][0][id]", &sub.item),
                        f("subscription_details[items][0][price]", &new_price),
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
                    "when": "now", "plan": plan, "interval": interval,
                    "amount-due-cents": inv["amount_due"], "subtotal-cents": inv["subtotal"], "tax-cents": tax,
                    "total-cents": inv["total"], "currency": inv["currency"], "lines": lines,
                    "next-amount-cents": next_cents, "next-date": inv["period_end"].as_i64().filter(|e| *e > 0).unwrap_or(sub.period_end),
                    "blocked": fits.err().map(|e| e.to_string()),
                })
            } else {
                json!({
                    "when": "period-end", "plan": plan, "interval": interval, "amount-due-cents": 0,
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
            // A downgrade waiting would undo this one at the period's end.
            release(st, &sub).await?;
            let updated = stripe_post(
                st,
                &format!("subscriptions/{}", sub.id),
                &[
                    f("items[0][id]", &sub.item),
                    f("items[0][price]", &new_price),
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
                sqlx::query("UPDATE workspaces SET plan = $2, plan_status = 'active' WHERE workspace_id = $1 AND NOT comped")
                    .bind(w)
                    .bind(&plan)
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
                    f("phases[0][start_date]", sub.period_start),
                    f("phases[0][end_date]", sub.period_end),
                    f("phases[1][items][0][price]", &new_price),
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
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn upgrades_and_downgrades() {
        assert!(is_upgrade(("solo", "month"), ("teams", "month")));
        assert!(is_upgrade(("solo", "year"), ("teams", "month")), "a bigger plan, by the month");
        assert!(is_upgrade(("teams", "month"), ("teams", "year")));
        assert!(!is_upgrade(("teams", "year"), ("teams", "month")));
        assert!(!is_upgrade(("teams", "month"), ("solo", "year")));
        assert!(!is_upgrade(("solo", "month"), ("solo", "month")));
    }
}

//! Billing in the app (the original's `workspace.state.sub` and
//! `settings.plans.*`), for the plans of docs/PRICING.md ("Chosen pricing"):
//! Solo ($48 a year) and Team ($600 a year with 10 editor seats, and
//! 10-seat packs at $500 a year up to 250 seats), both annual; extra storage
//! in blocks of 100 GB billed with the plan.
//!
//! - `workspace.get-billing-info {workspace-id}`: the plan and what it
//!   allows (seats used and purchased, the trial's end), the subscription
//!   (status, the period's end, whether it cancels then, a change waiting
//!   for the renewal), the prices, storage, AI credits, and the contact link
//!   once a workspace nears the 250-seat cap.
//! - `workspace.set-seat-packs {workspace-id, packs}`: Team's packs. More
//!   are charged now, prorated to the renewal; fewer go at the renewal
//!   (until then the seats stay).
//! - `workspace.preview-plan {workspace-id, plan}`: Solo to Team is an
//!   upgrade, now, prorated (Stripe's invoice preview: amount due, tax,
//!   lines); Team to Solo waits for the renewal.
//! - `workspace.confirm-switch-plan`, `workspace.downgrade-subscription`,
//!   `workspace.cancel-downgrade`, `workspace.cancel`, `workspace.resume`.
//! - `workspace.set-storage-blocks {workspace-id, blocks}`: extra storage.
//!
//! Owners and admins only. A workspace without a subscription (its trial,
//! or after it lapsed) starts one through Checkout (`workspace.checkout`).

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::billing::{
    editors, entitlement, f, plan_of, stripe, stripe_get, stripe_post, MAX_TEAM_SEATS, PLANS, SEATS_PER_PACK, SOLO_YEAR_CENTS, TEAM_BASE_SEATS,
    TEAM_PACK_YEAR_CENTS, TEAM_YEAR_CENTS,
};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// A block of extra storage: 100 GB for $1.30 a month, billed by the year
/// with the plan ($15.60): Hetzner's object storage and egress, Stripe's
/// fee and a thin margin (docs/PRICING.md).
pub const STORAGE_BLOCK_GB: i64 = 100;
pub const STORAGE_BLOCK_MONTH_CENTS: i64 = 130;
pub const STORAGE_BLOCK_YEAR_CENTS: i64 = STORAGE_BLOCK_MONTH_CENTS * 12;

/// The packs a Team may have: up to 250 seats in all.
pub const MAX_PACKS: i64 = (MAX_TEAM_SEATS - TEAM_BASE_SEATS) / SEATS_PER_PACK;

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
            | "workspace.set-seat-packs"
    )
}

/// Checks a number of packs for a Team with `editors` editors.
pub fn check_packs(packs: i64, editors: i64) -> ApiResult<i64> {
    if !(0..=MAX_PACKS).contains(&packs) {
        return Err(ApiError::BadRequest(format!("Team has up to {MAX_TEAM_SEATS} seats ({MAX_PACKS} packs); contact us for more.")));
    }
    if TEAM_BASE_SEATS + SEATS_PER_PACK * packs < editors {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "seats-in-use",
            format!("{editors} editors need more seats: make some of them viewers or commenters (they're free) first."),
        ));
    }
    Ok(packs)
}

/// The packs a Team needs for its editors now.
pub fn packs_for(editors: i64) -> i64 {
    ((editors - TEAM_BASE_SEATS).max(0) + SEATS_PER_PACK - 1) / SEATS_PER_PACK
}

/// The plan's price in cents a year (Team with `packs`).
pub fn plan_cents(plan: &str, packs: i64) -> i64 {
    match plan {
        "solo" => SOLO_YEAR_CENTS,
        "teams" => TEAM_YEAR_CENTS + TEAM_PACK_YEAR_CENTS * packs,
        _ => 0,
    }
}

fn price(st: &AppState, which: &str) -> ApiResult<String> {
    let s = stripe(st)?;
    match which {
        "solo" => s.price_solo_annual.clone(),
        "teams" => s.price_team.clone(),
        "pack" => s.price_team_pack.clone(),
        "storage" => s.price_storage.clone(),
        _ => None,
    }
    .ok_or_else(|| ApiError::BadRequest(format!("{which} isn't offered on this server")))
}

fn str_param(p: &Value, key: &str) -> ApiResult<String> {
    p[key].as_str().map(str::to_string).ok_or_else(|| ApiError::BadRequest(format!("{key} is required")))
}

fn target(p: &Value) -> ApiResult<String> {
    let plan = p["plan"].as_str().or(p["plan-id"].as_str()).ok_or_else(|| ApiError::BadRequest("plan is required".into()))?;
    let plan = if plan == "team" { "teams" } else { plan };
    if !["solo", "teams"].contains(&plan) {
        return Err(ApiError::BadRequest("plan is solo or team".into()));
    }
    Ok(plan.to_string())
}

/// A subscription item: (id, quantity).
type ItemQ = (String, i64);

/// A workspace's Stripe subscription as the app needs it.
struct Sub {
    id: String,
    customer: String,
    plan: String,
    /// The plan's item (Solo, or Team's base).
    item: ItemQ,
    pack: Option<ItemQ>,
    storage: Option<ItemQ>,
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
    let cfg = stripe(st)?;
    let items: Vec<Value> = s["items"]["data"].as_array().cloned().unwrap_or_default();
    let of = |p: &Option<String>| -> Option<(ItemQ, Value)> {
        let p = p.as_deref()?;
        items
            .iter()
            .find(|i| i["price"]["id"].as_str() == Some(p))
            .map(|i| ((i["id"].as_str().unwrap_or_default().to_string(), i["quantity"].as_i64().unwrap_or(1)), i.clone()))
    };
    let (plan, main) = match (of(&cfg.price_team), of(&cfg.price_solo_annual)) {
        (Some(t), _) => ("teams", t),
        (None, Some(s_)) => ("solo", s_),
        _ => {
            let first = items.first().cloned().unwrap_or(Value::Null);
            (
                if s["metadata"]["plan"] == "teams" { "teams" } else { "solo" },
                ((first["id"].as_str().unwrap_or_default().to_string(), first["quantity"].as_i64().unwrap_or(1)), first),
            )
        }
    };
    let pack = of(&cfg.price_team_pack).map(|p| p.0);
    let storage = of(&cfg.price_storage).map(|p| p.0);
    let amount: i64 = items.iter().map(|i| i["price"]["unit_amount"].as_i64().unwrap_or(0) * i["quantity"].as_i64().unwrap_or(1)).sum();
    // Newer Stripe API versions keep the period on the item.
    let period = |k: &str| s[k].as_i64().or(main.1[k].as_i64()).unwrap_or(0);
    Ok(Some(Sub {
        id,
        customer: s["customer"].as_str().unwrap_or_default().to_string(),
        plan: plan.to_string(),
        item: main.0,
        pack,
        storage,
        status: s["status"].as_str().unwrap_or_default().to_string(),
        cancel_at_period_end: s["cancel_at_period_end"].as_bool().unwrap_or(false),
        period_start: period("current_period_start"),
        period_end: period("current_period_end"),
        amount,
        schedule: s["schedule"].as_str().map(str::to_string),
    }))
}

async fn require_sub(st: &AppState, w: Uuid) -> ApiResult<Sub> {
    let sub = subscription(st, w).await?.ok_or_else(|| ApiError::BadRequest("This workspace has no subscription: choose a plan first.".into()))?;
    if sub.status == "canceled" {
        return Err(ApiError::BadRequest("This subscription has ended: choose a plan again.".into()));
    }
    Ok(sub)
}

/// The plan a schedule moves to at the renewal, if any.
async fn pending_change(st: &AppState, sub: &Sub) -> ApiResult<Option<Value>> {
    let Some(schedule) = &sub.schedule else { return Ok(None) };
    let s = stripe_get(st, &format!("subscription_schedules/{schedule}"), &[]).await?;
    if !matches!(s["status"].as_str(), Some("active" | "not_started")) {
        return Ok(None);
    }
    let Some(next) = s["phases"].as_array().and_then(|p| p.get(1)) else { return Ok(None) };
    let first = next["items"][0]["price"].as_str().or(next["items"][0]["price"]["id"].as_str()).unwrap_or_default();
    let cfg = stripe(st)?;
    let plan = if cfg.price_solo_annual.as_deref() == Some(first) { "solo" } else { "teams" };
    Ok(Some(json!({ "plan": plan, "interval": "year", "starts": next["start_date"] })))
}

/// Team to Solo: Solo has one editor (viewers and commenters may stay).
async fn check_fits(st: &AppState, w: Uuid, plan: &str) -> ApiResult<()> {
    if plan == "solo" && editors(&st.db, w).await? > 1 {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "too-many-editors",
            "Solo has one editor: make the others viewers or commenters (they're free), or remove them, first.".into(),
        ));
    }
    Ok(())
}

async fn release(st: &AppState, sub: &Sub) -> ApiResult<()> {
    if let Some(schedule) = &sub.schedule {
        stripe_post(st, &format!("subscription_schedules/{schedule}/release"), &[]).await?;
    }
    Ok(())
}

fn contact_url(st: &AppState) -> Option<String> {
    std::env::var("BILLING_CONTACT_URL")
        .ok()
        .filter(|s| !s.is_empty())
        .or_else(|| st.config.platform_admins.first().map(|e| format!("mailto:{e}")))
}

/// Sets Team's packs: more now (prorated to the renewal), fewer at the
/// renewal (the seats stay until then).
async fn set_packs(st: &AppState, w: Uuid, sub: &Sub, packs: i64) -> ApiResult<Value> {
    let current = sub.pack.as_ref().map(|p| p.1).unwrap_or(0);
    let packs = check_packs(packs, editors(&st.db, w).await?)?;
    if packs == current {
        return Ok(json!({ "packs": packs }));
    }
    let more = packs > current;
    let mut form = vec![f("proration_behavior", if more { "always_invoice" } else { "none" })];
    match (&sub.pack, packs) {
        (Some((item, _)), 0) => {
            form.push(f("items[0][id]", item));
            form.push(f("items[0][deleted]", "true"));
        }
        (Some((item, _)), n) => {
            form.push(f("items[0][id]", item));
            form.push(f("items[0][quantity]", n));
        }
        (None, n) => {
            form.push(f("items[0][price]", price(st, "pack")?));
            form.push(f("items[0][quantity]", n));
        }
    }
    if more {
        // The card is charged now; if it's declined nothing changes.
        form.push(f("payment_behavior", "error_if_incomplete"));
    }
    stripe_post(st, &format!("subscriptions/{}", sub.id), &form).await?;
    if more {
        sqlx::query("UPDATE workspaces SET seat_packs = $2, seat_packs_next = NULL, seat_packs_change = NULL WHERE workspace_id = $1")
            .bind(w)
            .bind(packs as i32)
            .execute(&st.db)
            .await?;
    } else {
        let at = chrono::DateTime::from_timestamp(sub.period_end, 0).unwrap_or_else(chrono::Utc::now);
        sqlx::query("UPDATE workspaces SET seat_packs = greatest(seat_packs, $2), seat_packs_next = $3, seat_packs_change = $4 WHERE workspace_id = $1")
            .bind(w)
            .bind(current as i32)
            .bind(packs as i32)
            .bind(at)
            .execute(&st.db)
            .await?;
    }
    crate::account_events::workspace_changed(st, w).await;
    Ok(json!({ "packs": packs, "from": if more { Value::Null } else { json!(sub.period_end) } }))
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
            let e = entitlement(st, w).await?;
            let cfg = stripe(st)?;
            let mut prices = vec![];
            for (id, name) in PLANS {
                if price(st, if *id == "teams" { "teams" } else { "solo" }).is_ok() {
                    prices.push(json!({ "plan": id, "name": name, "interval": "year", "price-cents": plan_cents(id, 0),
                        "seats": if *id == "solo" { 1 } else { TEAM_BASE_SEATS } }));
                }
            }
            let editors = editors(&st.db, w).await?;
            let members = crate::workspaces::member_count(&st.db, w).await?;
            let sub = subscription(st, w).await?;
            let pending = match &sub {
                Some(s) => pending_change(st, s).await?,
                None => None,
            };
            let active_sub = sub.as_ref().is_some_and(|s| s.status != "canceled");
            json!({
                "plan": e.plan, "comped": plan.comped, "prices": prices,
                "pack": { "cents": TEAM_PACK_YEAR_CENTS, "seats": SEATS_PER_PACK, "max-seats": MAX_TEAM_SEATS,
                          "can-buy?": cfg.price_team_pack.is_some() && active_sub && e.plan == "teams" },
                "seats": { "used": editors, "purchased": e.seats, "packs": e.packs,
                           "packs-next": e.packs_next.map(|(n, at)| json!({ "packs": n, "from": at })) },
                "trial-ends": e.trial_ends, "lapsed": e.lapsed,
                "editors": editors, "free-members": members - editors,
                "subscription": sub.as_ref().map(|s| json!({
                    "plan": s.plan, "interval": "year", "status": s.status, "amount-cents": s.amount,
                    "packs": s.pack.as_ref().map(|p| p.1).unwrap_or(0),
                    "cancel-at-period-end": s.cancel_at_period_end, "period-end": s.period_end,
                })),
                "pending-change": pending,
                "storage": {
                    "blocks": e.storage_blocks, "block-gb": STORAGE_BLOCK_GB, "block-month-cents": STORAGE_BLOCK_MONTH_CENTS,
                    "limit": e.storage_bytes,
                    "can-buy?": cfg.price_storage.is_some() && active_sub,
                },
                "ai-credits": crate::ai_credits::info(st, w).await?,
                // Near the cap (or past it on a custom plan): Enterprise is a conversation.
                "contact-url": contact_url(st),
                "near-cap?": e.seats.is_some_and(|s| s >= MAX_TEAM_SEATS - 2 * SEATS_PER_PACK) || editors >= MAX_TEAM_SEATS - 2 * SEATS_PER_PACK,
            })
        }
        "workspace.set-seat-packs" => {
            let sub = require_sub(st, w).await?;
            if sub.plan != "teams" {
                return Err(ApiError::BadRequest("Seat packs are for Team.".into()));
            }
            set_packs(st, w, &sub, p["packs"].as_i64().ok_or_else(|| ApiError::BadRequest("packs is required".into()))?).await?
        }
        "workspace.preview-plan" => {
            let plan = target(p)?;
            let sub = require_sub(st, w).await?;
            if plan == sub.plan {
                return Err(ApiError::BadRequest("That's the current plan.".into()));
            }
            let fits = check_fits(st, w, &plan).await;
            let packs = packs_for(editors(&st.db, w).await?);
            let next_cents = plan_cents(&plan, if plan == "teams" { packs } else { 0 });
            if plan == "teams" {
                let mut form = vec![
                    f("customer", &sub.customer),
                    f("subscription", &sub.id),
                    f("subscription_details[items][0][id]", &sub.item.0),
                    f("subscription_details[items][0][price]", price(st, "teams")?),
                    f("subscription_details[items][0][quantity]", 1),
                    f("subscription_details[proration_behavior]", "always_invoice"),
                ];
                if packs > 0 {
                    form.push(f("subscription_details[items][1][price]", price(st, "pack")?));
                    form.push(f("subscription_details[items][1][quantity]", packs));
                }
                let inv = stripe_post(st, "invoices/create_preview", &form).await?;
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
                    "when": "now", "plan": plan, "interval": "year", "packs": packs,
                    "amount-due-cents": inv["amount_due"], "subtotal-cents": inv["subtotal"], "tax-cents": tax,
                    "total-cents": inv["total"], "currency": inv["currency"], "lines": lines,
                    "next-amount-cents": next_cents, "next-date": inv["period_end"].as_i64().filter(|e| *e > 0).unwrap_or(sub.period_end),
                    "blocked": fits.err().map(|e| e.to_string()),
                })
            } else {
                json!({
                    "when": "period-end", "plan": plan, "interval": "year", "amount-due-cents": 0,
                    "starts": sub.period_end, "next-amount-cents": next_cents, "current-amount-cents": sub.amount,
                    "blocked": fits.err().map(|e| e.to_string()),
                })
            }
        }
        "workspace.confirm-switch-plan" => {
            let plan = target(p)?;
            let sub = require_sub(st, w).await?;
            if !(sub.plan == "solo" && plan == "teams") {
                return Err(ApiError::BadRequest("Only Solo to Team happens now; Team to Solo waits for the renewal.".into()));
            }
            let packs = packs_for(editors(&st.db, w).await?);
            release(st, &sub).await?;
            let mut form = vec![
                f("items[0][id]", &sub.item.0),
                f("items[0][price]", price(st, "teams")?),
                f("items[0][quantity]", 1),
                f("proration_behavior", "always_invoice"),
                f("payment_behavior", "error_if_incomplete"),
                f("cancel_at_period_end", "false"),
                f("metadata[plan]", "teams"),
                f("metadata[workspace_id]", w),
            ];
            if packs > 0 {
                form.push(f("items[1][price]", price(st, "pack")?));
                form.push(f("items[1][quantity]", packs));
            }
            let updated = stripe_post(st, &format!("subscriptions/{}", sub.id), &form).await?;
            if updated["status"].as_str() == Some("active") || updated["status"].as_str() == Some("trialing") {
                sqlx::query(
                    "UPDATE workspaces SET plan = 'teams', plan_status = 'active', billing_interval = 'year', seat_packs = $2,
                            seat_packs_next = NULL, seat_packs_change = NULL WHERE workspace_id = $1 AND NOT comped",
                )
                .bind(w)
                .bind(packs as i32)
                .execute(&st.db)
                .await?;
                crate::account_events::workspace_changed(st, w).await;
            }
            json!({ "plan": "teams", "packs": packs })
        }
        "workspace.downgrade-subscription" => {
            let plan = target(p)?;
            let sub = require_sub(st, w).await?;
            if !(sub.plan == "teams" && plan == "solo") {
                return Err(ApiError::BadRequest("That isn't a downgrade.".into()));
            }
            check_fits(st, w, &plan).await?;
            release(st, &sub).await?;
            let schedule = stripe_post(st, "subscription_schedules", &[f("from_subscription", &sub.id)]).await?;
            let id = schedule["id"].as_str().unwrap_or_default().to_string();
            let mut form = vec![
                f("end_behavior", "release"),
                f("phases[0][items][0][price]", price(st, "teams")?),
                f("phases[0][items][0][quantity]", 1),
                f("phases[0][start_date]", sub.period_start),
                f("phases[0][end_date]", sub.period_end),
                f("phases[1][items][0][price]", price(st, "solo")?),
                f("phases[1][items][0][quantity]", 1),
                f("phases[1][metadata][plan]", "solo"),
                f("phases[1][metadata][workspace_id]", w),
                f("phases[1][proration_behavior]", "none"),
            ];
            if let Some((_, n)) = sub.pack {
                form.push(f("phases[0][items][1][price]", price(st, "pack")?));
                form.push(f("phases[0][items][1][quantity]", n));
            }
            stripe_post(st, &format!("subscription_schedules/{id}"), &form).await?;
            json!({ "plan": plan, "starts": sub.period_end })
        }
        "workspace.cancel-downgrade" => {
            let sub = require_sub(st, w).await?;
            if sub.schedule.is_none() {
                return Err(ApiError::BadRequest("No change is waiting.".into()));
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
                // More now, prorated to the renewal; fewer from the renewal.
                let more = blocks > current;
                let mut form = vec![f("proration_behavior", if more { "always_invoice" } else { "none" })];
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
                        form.push(f("items[0][price]", price(st, "storage")?));
                        form.push(f("items[0][quantity]", n));
                    }
                }
                if more {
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
    fn packs() {
        assert_eq!(packs_for(1), 0);
        assert_eq!(packs_for(10), 0);
        assert_eq!(packs_for(11), 1);
        assert_eq!(packs_for(250), 24);
        assert_eq!(MAX_PACKS, 24);
        assert!(check_packs(25, 1).is_err());
        assert!(check_packs(0, 11).is_err(), "11 editors don't fit in 10 seats");
        assert_eq!(check_packs(1, 11).unwrap(), 1);
    }

    #[test]
    fn prices() {
        assert_eq!(plan_cents("solo", 0), 4800);
        assert_eq!(plan_cents("teams", 0), 60000);
        assert_eq!(plan_cents("teams", 2), 160000);
        assert_eq!(STORAGE_BLOCK_YEAR_CENTS, 1560);
    }
}

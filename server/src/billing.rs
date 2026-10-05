//! Stripe billing: two plans, Solo ($2.99/month, one member) and Teams
//! ($299/month, unlimited members). Checkout and the customer portal are
//! Stripe-hosted; webhooks keep each workspace's plan in step.
//! With billing off (self-hosting), every workspace has everything.

use axum::body::Bytes;
use axum::extract::State;
use axum::http::{HeaderMap, StatusCode};
use hmac::{Hmac, Mac};
use serde_json::{json, Value};
use sha2::Sha256;
use uuid::Uuid;

use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces;

pub const PLANS: &[(&str, &str, i64)] = &[
    // (plan, product name, monthly price in cents)
    ("solo", "Boards Solo", 299),
    ("teams", "Boards Teams", 29900),
];

fn stripe(st: &AppState) -> ApiResult<&crate::config::Stripe> {
    st.config.stripe.as_ref().ok_or_else(|| ApiError::BadRequest("billing isn't configured".into()))
}

async fn stripe_post(st: &AppState, path: &str, form: &[(String, String)]) -> ApiResult<Value> {
    let s = stripe(st)?;
    let res = st
        .http
        .post(format!("https://api.stripe.com/v1/{path}"))
        .basic_auth(&s.secret_key, Some(""))
        .form(form)
        .send()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    let status = res.status();
    let body: Value = res.json().await.map_err(|e| ApiError::Internal(e.into()))?;
    if !status.is_success() {
        return Err(ApiError::Internal(anyhow::anyhow!("stripe {path}: {status} {body}")));
    }
    Ok(body)
}

fn f(k: &str, v: impl ToString) -> (String, String) {
    (k.to_string(), v.to_string())
}

struct Plan {
    plan: String,
    status: String,
    customer: Option<String>,
    comped: bool,
}

async fn plan_of(st: &AppState, w: Uuid) -> ApiResult<Plan> {
    let (plan, status, customer, comped): (String, String, Option<String>, bool) =
        sqlx::query_as("SELECT plan, plan_status, stripe_customer, comped FROM workspaces WHERE workspace_id = $1")
            .bind(w)
            .fetch_optional(&st.db)
            .await?
            .ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    Ok(Plan { plan, status, customer, comped })
}

pub async fn plan_info(st: &AppState, w: Uuid) -> ApiResult<Value> {
    let p = plan_of(st, w).await?;
    let members = workspaces::member_count(&st.db, w).await?;
    Ok(json!({
        "billing": st.config.billing,
        "plan": if st.config.billing { p.plan.clone() } else { "teams".into() },
        "status": p.status,
        "comped": p.comped,
        "members": members,
        "max-members": max_members(st, &p),
        "plans": PLANS.iter().map(|(plan, name, cents)| json!({"plan": plan, "name": name, "price-cents": cents, "interval": "month"})).collect::<Vec<_>>(),
    }))
}

fn max_members(st: &AppState, p: &Plan) -> Option<i64> {
    if !st.config.billing {
        return None;
    }
    match p.plan.as_str() {
        "teams" => None,
        _ => Some(1),
    }
}

/// Adding a member needs the Teams plan (unless billing is off).
pub async fn check_can_add_member(st: &AppState, w: Uuid) -> ApiResult<()> {
    let p = plan_of(st, w).await?;
    if let Some(max) = max_members(st, &p) {
        if workspaces::member_count(&st.db, w).await? >= max {
            return Err(ApiError::PaymentRequired("inviting people needs the Teams plan".into()));
        }
    }
    Ok(())
}

/// A workspace whose paid plan lapsed is read-only.
pub async fn check_writable(st: &AppState, w: Uuid) -> ApiResult<()> {
    if !st.config.billing {
        return Ok(());
    }
    let p = plan_of(st, w).await?;
    if p.plan != "free" && p.status == "canceled" {
        return Err(ApiError::PaymentRequired("this workspace's subscription has ended".into()));
    }
    Ok(())
}

/// A Stripe Checkout URL for moving workspace `w` to `plan`.
pub async fn checkout(st: &AppState, w: Uuid, user: Uuid, plan: &str) -> ApiResult<String> {
    let s = stripe(st)?;
    let price = match plan {
        "solo" => s.price_solo.clone(),
        "teams" => s.price_teams.clone(),
        _ => return Err(ApiError::BadRequest(format!("unknown plan {plan}"))),
    }
    .ok_or_else(|| ApiError::BadRequest(format!("no Stripe price set for {plan}")))?;
    let p = plan_of(st, w).await?;
    let customer = match p.customer {
        Some(c) => c,
        None => {
            let email: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(user).fetch_one(&st.db).await?;
            let c = stripe_post(st, "customers", &[f("email", email), f("metadata[workspace_id]", w)]).await?;
            let id = c["id"].as_str().unwrap_or_default().to_string();
            sqlx::query("UPDATE workspaces SET stripe_customer = $2 WHERE workspace_id = $1").bind(w).bind(&id).execute(&st.db).await?;
            id
        }
    };
    let base = &st.config.public_url;
    let session = stripe_post(
        st,
        "checkout/sessions",
        &[
            f("mode", "subscription"),
            f("customer", &customer),
            f("client_reference_id", w),
            f("line_items[0][price]", price),
            f("line_items[0][quantity]", 1),
            f("subscription_data[metadata][workspace_id]", w),
            f("subscription_data[metadata][plan]", plan),
            f("success_url", format!("{base}/?checkout=success")),
            f("cancel_url", format!("{base}/?checkout=canceled")),
        ],
    )
    .await?;
    Ok(session["url"].as_str().unwrap_or_default().to_string())
}

pub async fn portal(st: &AppState, w: Uuid) -> ApiResult<String> {
    let customer = plan_of(st, w).await?.customer.ok_or_else(|| ApiError::BadRequest("no subscription yet".into()))?;
    let session = stripe_post(
        st,
        "billing_portal/sessions",
        &[f("customer", customer), f("return_url", &st.config.public_url)],
    )
    .await?;
    Ok(session["url"].as_str().unwrap_or_default().to_string())
}

/// Checks a `Stripe-Signature` header (t=…,v1=…) against `payload`.
fn verify(secret: &str, header: &str, payload: &[u8]) -> bool {
    let mut t = None;
    let mut sigs = vec![];
    for part in header.split(',') {
        match part.split_once('=') {
            Some(("t", v)) => t = Some(v),
            Some(("v1", v)) => sigs.push(v),
            _ => {}
        }
    }
    let Some(t) = t else { return false };
    if let Ok(ts) = t.parse::<i64>() {
        if (chrono::Utc::now().timestamp() - ts).abs() > 300 {
            return false;
        }
    }
    let mut mac = Hmac::<Sha256>::new_from_slice(secret.as_bytes()).expect("hmac key");
    mac.update(t.as_bytes());
    mac.update(b".");
    mac.update(payload);
    let expected = hex::encode(mac.finalize().into_bytes());
    sigs.iter().any(|s| *s == expected)
}

/// `POST /stripe/webhook`.
pub async fn webhook(State(st): State<AppState>, headers: HeaderMap, body: Bytes) -> StatusCode {
    let Some(s) = st.config.stripe.as_ref() else { return StatusCode::NOT_FOUND };
    let Some(secret) = s.webhook_secret.as_deref() else { return StatusCode::NOT_FOUND };
    let sig = headers.get("stripe-signature").and_then(|v| v.to_str().ok()).unwrap_or("");
    if !verify(secret, sig, &body) {
        return StatusCode::BAD_REQUEST;
    }
    let Ok(event) = serde_json::from_slice::<Value>(&body) else { return StatusCode::BAD_REQUEST };
    match handle_event(&st, &event).await {
        Ok(()) => StatusCode::OK,
        Err(e) => {
            tracing::error!(error = %e, "stripe webhook failed");
            StatusCode::INTERNAL_SERVER_ERROR
        }
    }
}

async fn handle_event(st: &AppState, event: &Value) -> ApiResult<()> {
    let id = event["id"].as_str().unwrap_or_default();
    let fresh = sqlx::query("INSERT INTO stripe_events (event_id) VALUES ($1) ON CONFLICT DO NOTHING")
        .bind(id)
        .execute(&st.db)
        .await?
        .rows_affected()
        > 0;
    if !fresh {
        return Ok(());
    }
    let obj = &event["data"]["object"];
    match event["type"].as_str().unwrap_or_default() {
        "customer.subscription.created" | "customer.subscription.updated" | "customer.subscription.deleted" => {
            let Some(w) = obj["metadata"]["workspace_id"].as_str().and_then(|s| s.parse::<Uuid>().ok()) else {
                return Ok(());
            };
            let plan = obj["metadata"]["plan"].as_str().unwrap_or("solo");
            let status = match obj["status"].as_str().unwrap_or_default() {
                "active" | "trialing" => "active",
                "past_due" | "unpaid" | "incomplete" => "past_due",
                _ => "canceled",
            };
            let status = if event["type"] == "customer.subscription.deleted" { "canceled" } else { status };
            sqlx::query(
                // A plan the operator comped (Platform admin) stays as it is.
                "UPDATE workspaces SET plan = $2, plan_status = $3, stripe_subscription = $4 WHERE workspace_id = $1 AND NOT comped",
            )
            .bind(w)
            .bind(plan)
            .bind(status)
            .bind(obj["id"].as_str())
            .execute(&st.db)
            .await?;
        }
        _ => {}
    }
    Ok(())
}

/// `boards-server stripe-setup`: creates the two products and their monthly
/// prices in the configured Stripe account and prints the price ids.
pub async fn setup(st: &AppState) -> anyhow::Result<()> {
    for (plan, name, cents) in PLANS {
        let product = stripe_post(st, "products", &[f("name", name), f("metadata[plan]", plan)])
            .await
            .map_err(|e| anyhow::anyhow!("{e}"))?;
        let price = stripe_post(
            st,
            "prices",
            &[
                f("product", product["id"].as_str().unwrap_or_default()),
                f("currency", "usd"),
                f("unit_amount", cents),
                f("recurring[interval]", "month"),
                f("metadata[plan]", plan),
            ],
        )
        .await
        .map_err(|e| anyhow::anyhow!("{e}"))?;
        println!("STRIPE_PRICE_{}={}", plan.to_uppercase(), price["id"].as_str().unwrap_or_default());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verifies_signatures() {
        let payload = br#"{"id":"evt_1"}"#;
        let t = chrono::Utc::now().timestamp().to_string();
        let mut mac = Hmac::<Sha256>::new_from_slice(b"whsec_test").unwrap();
        mac.update(t.as_bytes());
        mac.update(b".");
        mac.update(payload);
        let sig = hex::encode(mac.finalize().into_bytes());
        assert!(verify("whsec_test", &format!("t={t},v1={sig}"), payload));
        assert!(!verify("whsec_other", &format!("t={t},v1={sig}"), payload));
        assert!(!verify("whsec_test", &format!("t={t},v1={sig}"), b"tampered"));
    }
}

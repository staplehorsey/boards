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

pub(crate) fn stripe(st: &AppState) -> ApiResult<&crate::config::Stripe> {
    st.config.stripe.as_ref().ok_or_else(|| ApiError::BadRequest("billing isn't configured".into()))
}

pub(crate) async fn stripe_post(st: &AppState, path: &str, form: &[(String, String)]) -> ApiResult<Value> {
    let s = stripe(st)?;
    let req = st.http.post(format!("{}/v1/{path}", s.api_base)).basic_auth(&s.secret_key, Some("")).form(form);
    stripe_send(path, req).await
}

pub(crate) async fn stripe_get(st: &AppState, path: &str, query: &[(String, String)]) -> ApiResult<Value> {
    let s = stripe(st)?;
    let req = st.http.get(format!("{}/v1/{path}", s.api_base)).basic_auth(&s.secret_key, Some("")).query(query);
    stripe_send(path, req).await
}

async fn stripe_send(path: &str, req: reqwest::RequestBuilder) -> ApiResult<Value> {
    let res = req.send().await.map_err(|e| ApiError::Internal(e.into()))?;
    let status = res.status();
    let body: Value = res.json().await.map_err(|e| ApiError::Internal(e.into()))?;
    if !status.is_success() {
        // A card that was declined, a plan that can't change now…: Stripe's message is for the person.
        if status.is_client_error() {
            if let Some(m) = body["error"]["message"].as_str() {
                if body["error"]["type"] == "card_error" || body["error"]["type"] == "invalid_request_error" {
                    tracing::warn!(%path, %status, "stripe refused: {m}");
                    return Err(ApiError::Coded(StatusCode::PAYMENT_REQUIRED, "stripe-refused", m.to_string()));
                }
            }
        }
        return Err(ApiError::Internal(anyhow::anyhow!("stripe {path}: {status} {body}")));
    }
    Ok(body)
}

pub(crate) fn f(k: &str, v: impl ToString) -> (String, String) {
    (k.to_string(), v.to_string())
}

pub(crate) struct Plan {
    pub plan: String,
    pub status: String,
    pub customer: Option<String>,
    pub comped: bool,
}

pub(crate) async fn plan_of(st: &AppState, w: Uuid) -> ApiResult<Plan> {
    let (plan, status, customer, comped): (String, String, Option<String>, bool) =
        sqlx::query_as("SELECT plan, plan_status, stripe_customer, comped FROM workspaces WHERE workspace_id = $1")
            .bind(w)
            .fetch_optional(&st.db)
            .await?
            .ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    Ok(Plan { plan, status, customer, comped })
}

/// Board objects a free workspace may create each month (the original's free
/// plan: "up to 50 board objects per month").
pub const FREE_OBJECT_LIMIT: i64 = 50;

/// What a plan restricts, on top of everything the client allows locally
/// (`plan-features` in the client's local library): with billing off nothing
/// is restricted; Solo has no teams; the free plan also has smaller uploads.
pub fn plan_features(billing: bool, plan: &str) -> Value {
    if !billing {
        return json!({});
    }
    match plan {
        "teams" => json!({}),
        "solo" => json!({ "team-limit": 0, "private-teams": false, "attachment-storage-limit": 10 * 1024 }),
        _ => json!({
            "team-limit": 0,
            "private-teams": false,
            "attachment-size-limit": 10,
            "attachment-storage-limit": 1024,
        }),
    }
}

/// The largest upload (in bytes) and the storage a workspace may fill.
fn upload_limits(billing: bool, plan: &str) -> (i64, i64) {
    let f = plan_features(billing, plan);
    let mib = |k: &str, default: i64| f[k].as_i64().unwrap_or(default) * 1024 * 1024;
    (mib("attachment-size-limit", 64), mib("attachment-storage-limit", 1024 * 1024))
}

/// Workspace `w`'s storage limit in bytes (none while billing is off).
pub async fn storage_limit(st: &AppState, w: Uuid) -> ApiResult<Option<i64>> {
    if !st.config.billing {
        return Ok(None);
    }
    let p = plan_of(st, w).await?;
    Ok(Some(upload_limits(true, &p.plan).1))
}

/// Whether an upload of `size` bytes fits workspace `w`'s plan: 413
/// `attachment-size-limit` for a file that is too large, 402
/// `attachment-storage-limit` when the workspace's storage is full.
pub async fn check_upload(st: &AppState, w: Uuid, size: i64) -> ApiResult<()> {
    let p = plan_of(st, w).await?;
    let (max_file, max_storage) = upload_limits(st.config.billing, &p.plan);
    if size > max_file {
        return Err(ApiError::Coded(
            axum::http::StatusCode::PAYLOAD_TOO_LARGE,
            "attachment-size-limit",
            "content-length limit exceeded".into(),
        ));
    }
    let used: i64 = sqlx::query_scalar("SELECT COALESCE(sum(COALESCE(size, declared_size, 0)), 0)::bigint FROM assets WHERE workspace_id = $1")
        .bind(w)
        .fetch_one(&st.db)
        .await?;
    if used + size > max_storage {
        return Err(ApiError::Coded(
            axum::http::StatusCode::PAYMENT_REQUIRED,
            "attachment-storage-limit",
            "Storage limit exceeded".into(),
        ));
    }
    Ok(())
}

/// The limits that apply to workspace `w` now, as the client keeps them
/// under the workspace's `limits`: `{object: {used, limit}}` for a workspace
/// without a paid plan when billing is on, else `{}`.
pub async fn limits(st: &AppState, w: Uuid, plan: &str) -> ApiResult<Value> {
    if !st.config.billing || plan != "free" {
        return Ok(json!({}));
    }
    let used: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM items WHERE workspace_id = $1 AND item_type = 'object' AND created >= date_trunc('month', now())",
    )
    .bind(w)
    .fetch_one(&st.db)
    .await?;
    Ok(json!({ "object": { "used": used, "limit": FREE_OBJECT_LIMIT } }))
}

/// Refuses writes that would create more objects than the plan allows
/// (402 `object-limit-reached`).
pub async fn check_object_limit(st: &AppState, w: Uuid, writes: &[crate::items::ItemWrite]) -> ApiResult<()> {
    let ids: Vec<Uuid> = writes.iter().filter(|i| i.item_type == "object" && !i.deleted).map(|i| i.item_id).collect();
    check_objects(st, w, &ids).await
}

/// `check_object_limit` for the ids of the objects about to be written.
pub async fn check_objects(st: &AppState, w: Uuid, ids: &[Uuid]) -> ApiResult<()> {
    if !st.config.billing {
        return Ok(());
    }
    if ids.is_empty() {
        return Ok(());
    }
    let p = plan_of(st, w).await?;
    let current = limits(st, w, &p.plan).await?;
    let Some(limit) = current["object"]["limit"].as_i64() else { return Ok(()) };
    let existing: i64 = sqlx::query_scalar("SELECT count(*) FROM items WHERE item_id = ANY($1)").bind(ids).fetch_one(&st.db).await?;
    let new = ids.len() as i64 - existing;
    if new > 0 && current["object"]["used"].as_i64().unwrap_or(0) + new > limit {
        return Err(ApiError::Coded(
            axum::http::StatusCode::PAYMENT_REQUIRED,
            "object-limit-reached",
            "Free object limit reached. Upgrade to create unlimited board objects.".into(),
        ));
    }
    Ok(())
}

/// A workspace as `account.get-user` lists it: its row, with the plan's
/// restrictions and limits.
pub async fn describe(st: &AppState, info: workspaces::WorkspaceInfo) -> ApiResult<Value> {
    let limits = limits(st, info.workspace_id, &info.plan).await?;
    let features = plan_features(st.config.billing, &info.plan);
    let mut v = serde_json::to_value(&info).map_err(|e| ApiError::Internal(e.into()))?;
    v["data"] = workspaces::Settings::from_value(&info.settings).to_value();
    v["photo-url"] = json!(info.photo_updated.map(|u| crate::workspace_identity::photo_url(info.workspace_id, u)));
    v["limits"] = limits;
    v["plan-features"] = features;
    Ok(v)
}

pub async fn plan_info(st: &AppState, w: Uuid) -> ApiResult<Value> {
    let p = plan_of(st, w).await?;
    let members = workspaces::member_count(&st.db, w).await?;
    Ok(json!({
        "limits": limits(st, w, &p.plan).await?,
        "plan-features": plan_features(st.config.billing, &p.plan),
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
pub async fn checkout(st: &AppState, w: Uuid, user: Uuid, plan: &str, interval: &str) -> ApiResult<String> {
    let price = crate::billing_plans::price_id(st, plan, interval)?;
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
                "UPDATE workspaces SET plan = $2, plan_status = $3, stripe_subscription = $4,
                        stripe_customer = coalesce(stripe_customer, $5) WHERE workspace_id = $1 AND NOT comped",
            )
            .bind(w)
            .bind(plan)
            .bind(status)
            .bind(obj["id"].as_str())
            .bind(obj["customer"].as_str())
            .execute(&st.db)
            .await?;
            crate::account_events::workspace_changed(st, w).await;
        }
        _ => {}
    }
    Ok(())
}

/// `boards-server stripe-setup`: creates the two products with their monthly
/// prices and yearly ones (ten months' price) in the configured Stripe
/// account and prints the price ids.
pub async fn setup(st: &AppState) -> anyhow::Result<()> {
    for (plan, name, cents) in PLANS {
        let product = stripe_post(st, "products", &[f("name", name), f("metadata[plan]", plan)])
            .await
            .map_err(|e| anyhow::anyhow!("{e}"))?;
        for (interval, amount, suffix) in [("month", *cents, ""), ("year", cents * 10, "_ANNUAL")] {
            let price = stripe_post(
                st,
                "prices",
                &[
                    f("product", product["id"].as_str().unwrap_or_default()),
                    f("currency", "usd"),
                    f("unit_amount", amount),
                    f("recurring[interval]", interval),
                    f("metadata[plan]", plan),
                ],
            )
            .await
            .map_err(|e| anyhow::anyhow!("{e}"))?;
            println!("STRIPE_PRICE_{}{suffix}={}", plan.to_uppercase(), price["id"].as_str().unwrap_or_default());
        }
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

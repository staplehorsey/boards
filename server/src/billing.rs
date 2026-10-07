//! Stripe billing (docs/PRICING.md, "Chosen pricing"): few plans, everything
//! included, viewers free.
//!
//! - Free: one editor, 10 MB files, 1 GB, 5 AI credits a month.
//! - Solo: $48 a year (annual only), one editor, 10 GB, 25 AI credits.
//! - Teams: $6 per editor per month billed yearly ($72), or $8 monthly; no
//!   seat minimum. Only editors count (viewers, commenters and guests are
//!   free). SSO, full history, 10 GB and 25 AI credits per editor, pooled.
//! - Extra AI credits: $8 per 100, one-time, kept until used (ai_credits.rs).
//!
//! Checkout and the customer portal are Stripe-hosted; webhooks keep each
//! workspace's plan in step; the plan changes in the app are in
//! billing_plans.rs. With billing off (self-hosting), every workspace has
//! everything.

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

/// The paid plans: (plan, product name).
pub const PLANS: &[(&str, &str)] = &[("solo", "Boards Solo"), ("teams", "Boards Teams")];

/// Prices in cents: Solo by the year; Teams per editor by the month and the
/// year; 100 AI credits.
pub const SOLO_YEAR_CENTS: i64 = 4800;
pub const TEAMS_MONTH_CENTS: i64 = 800;
pub const TEAMS_YEAR_CENTS: i64 = 7200;
pub const AI_CREDITS_CENTS: i64 = 800;
pub const AI_CREDITS_PER_PACK: i64 = 100;

/// AI credits a month: Free 5, Solo 25, Teams 25 per editor (pooled).
pub const FREE_AI_CREDITS: i64 = 5;
pub const PAID_AI_CREDITS: i64 = 25;

/// Storage in MB: Free 1 GB, Solo 10 GB, Teams 10 GB per editor (pooled).
const FREE_STORAGE_MB: i64 = 1024;
const PAID_STORAGE_MB: i64 = 10 * 1024;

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

/// What a plan restricts, on top of everything the client allows locally
/// (`plan-features` in the client's local library): with billing off nothing
/// is restricted. Every plan has every feature; Free has smaller uploads and
/// storage, Solo more storage (Teams' grows with its editors: `storage_limit`).
pub fn plan_features(billing: bool, plan: &str) -> Value {
    if !billing {
        return json!({});
    }
    match plan {
        "teams" => json!({}),
        "solo" => json!({ "attachment-storage-limit": PAID_STORAGE_MB }),
        _ => json!({ "attachment-size-limit": 10, "attachment-storage-limit": FREE_STORAGE_MB }),
    }
}

/// Whether workspace `w`'s plan is paid and current (Solo or Teams, not
/// lapsed), or comped by the operator.
pub fn paid(p: &Plan) -> bool {
    p.comped || (p.plan != "free" && p.status != "canceled")
}

/// The editors of `w`: members who can change things (owner, admins,
/// members). Viewers and commenters are free.
pub async fn editors(db: &sqlx::PgPool, w: Uuid) -> ApiResult<i64> {
    Ok(sqlx::query_scalar("SELECT count(*) FROM members WHERE workspace_id = $1 AND role IN ('owner', 'admin', 'member')")
        .bind(w)
        .fetch_one(db)
        .await?)
}

/// The largest upload and the storage `w` may fill, in bytes.
async fn upload_limits(st: &AppState, w: Uuid) -> ApiResult<(i64, i64)> {
    if !st.config.billing {
        return Ok((64 * 1024 * 1024, i64::MAX));
    }
    let p = plan_of(st, w).await?;
    let mb = 1024 * 1024;
    // Extra storage bought in blocks (billing_plans.rs), on a paid plan.
    let blocks: i32 = sqlx::query_scalar("SELECT storage_blocks FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(&st.db).await?;
    let extra = if paid(&p) { blocks as i64 * crate::billing_plans::STORAGE_BLOCK_GB * 1024 * mb } else { 0 };
    Ok(match p.plan.as_str() {
        "teams" if paid(&p) => (64 * mb, PAID_STORAGE_MB * mb * editors(&st.db, w).await?.max(1) + extra),
        "solo" if paid(&p) => (64 * mb, PAID_STORAGE_MB * mb + extra),
        _ if p.comped => (64 * mb, PAID_STORAGE_MB * mb * editors(&st.db, w).await?.max(1) + extra),
        _ => (10 * mb, FREE_STORAGE_MB * mb),
    })
}

/// Workspace `w`'s storage limit in bytes (none while billing is off).
pub async fn storage_limit(st: &AppState, w: Uuid) -> ApiResult<Option<i64>> {
    if !st.config.billing {
        return Ok(None);
    }
    Ok(Some(upload_limits(st, w).await?.1))
}

/// Whether an upload of `size` bytes fits workspace `w`'s plan: 413
/// `attachment-size-limit` for a file that is too large, 402
/// `attachment-storage-limit` when the workspace's storage is full.
pub async fn check_upload(st: &AppState, w: Uuid, size: i64) -> ApiResult<()> {
    let (max_file, max_storage) = upload_limits(st, w).await?;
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
    if used.saturating_add(size) > max_storage {
        return Err(ApiError::Coded(
            axum::http::StatusCode::PAYMENT_REQUIRED,
            "attachment-storage-limit",
            "Storage limit exceeded".into(),
        ));
    }
    Ok(())
}

/// The limits that apply to workspace `w` now, as the client keeps them
/// under the workspace's `limits`. Boards and their objects are unlimited on
/// every plan, so there are none to count.
pub async fn limits(_st: &AppState, _w: Uuid, _plan: &str) -> ApiResult<Value> {
    Ok(json!({}))
}

/// Writes may create any number of objects on every plan.
pub async fn check_object_limit(_st: &AppState, _w: Uuid, _writes: &[crate::items::ItemWrite]) -> ApiResult<()> {
    Ok(())
}

/// `check_object_limit` for the ids of the objects about to be written.
pub async fn check_objects(_st: &AppState, _w: Uuid, _ids: &[Uuid]) -> ApiResult<()> {
    Ok(())
}

/// Whether `w` may use single sign-on (OIDC, SAML): Teams on the hosted
/// service; everyone with billing off.
pub async fn sso_allowed(st: &AppState, w: Uuid) -> ApiResult<bool> {
    if !st.config.billing {
        return Ok(true);
    }
    let p = plan_of(st, w).await?;
    Ok(p.comped || (p.plan == "teams" && p.status != "canceled"))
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
    let editors = editors(&st.db, w).await?;
    Ok(json!({
        "limits": limits(st, w, &p.plan).await?,
        "plan-features": plan_features(st.config.billing, &p.plan),
        "billing": st.config.billing,
        "plan": if st.config.billing { p.plan.clone() } else { "teams".into() },
        "status": p.status,
        "comped": p.comped,
        "members": members,
        "editors": editors,
        "max-editors": max_editors(st, &p),
        "storage-limit": storage_limit(st, w).await?,
        "plans": [
            {"plan": "free", "name": "Free", "price-cents": 0, "interval": "month", "editors": 1},
            {"plan": "solo", "name": "Boards Solo", "price-cents": SOLO_YEAR_CENTS, "interval": "year", "editors": 1},
            {"plan": "teams", "name": "Boards Teams", "price-cents": TEAMS_MONTH_CENTS, "interval": "month", "per-editor": true},
            {"plan": "teams", "name": "Boards Teams", "price-cents": TEAMS_YEAR_CENTS, "interval": "year", "per-editor": true},
        ],
    }))
}

/// How many editors `p` allows: one on Free and Solo; any number on Teams.
/// Viewers and commenters never count.
fn max_editors(st: &AppState, p: &Plan) -> Option<i64> {
    if !st.config.billing || p.comped {
        return None;
    }
    match p.plan.as_str() {
        "teams" if p.status != "canceled" => None,
        _ => Some(1),
    }
}

/// Whether someone may join `w` (or be made) with `role`: viewers and
/// commenters always; a second editor needs Teams (402, "Teams plan").
pub async fn check_can_add(st: &AppState, w: Uuid, role: workspaces::Role) -> ApiResult<()> {
    if role < workspaces::Role::Member {
        return Ok(());
    }
    let p = plan_of(st, w).await?;
    if let Some(max) = max_editors(st, &p) {
        if editors(&st.db, w).await? >= max {
            return Err(ApiError::Coded(
                StatusCode::PAYMENT_REQUIRED,
                "editor-limit",
                "A second editor needs the Teams plan. Viewers and commenters are free.".into(),
            ));
        }
    }
    Ok(())
}

/// `check_can_add` for an editor (a member joining by email domain or single sign-on).
pub async fn check_can_add_member(st: &AppState, w: Uuid) -> ApiResult<()> {
    check_can_add(st, w, workspaces::Role::Member).await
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
    let customer = ensure_customer(st, w, user).await?;
    let base = &st.config.public_url;
    let session = stripe_post(
        st,
        "checkout/sessions",
        &[
            f("mode", "subscription"),
            f("customer", &customer),
            f("client_reference_id", w),
            f("line_items[0][price]", price),
            // Teams is per editor; Solo is one.
            f("line_items[0][quantity]", crate::billing_plans::seats(st, w, plan).await?),
            f("subscription_data[metadata][workspace_id]", w),
            f("subscription_data[metadata][plan]", plan),
            f("success_url", format!("{base}/?checkout=success")),
            f("cancel_url", format!("{base}/?checkout=canceled")),
        ],
    )
    .await?;
    Ok(session["url"].as_str().unwrap_or_default().to_string())
}

/// Workspace `w`'s Stripe customer, made (with `user`'s email) the first time.
pub async fn ensure_customer(st: &AppState, w: Uuid, user: Uuid) -> ApiResult<String> {
    if let Some(c) = plan_of(st, w).await?.customer {
        return Ok(c);
    }
    let email: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(user).fetch_one(&st.db).await?;
    let c = stripe_post(st, "customers", &[f("email", email), f("metadata[workspace_id]", w)]).await?;
    let id = c["id"].as_str().unwrap_or_default().to_string();
    sqlx::query("UPDATE workspaces SET stripe_customer = $2 WHERE workspace_id = $1").bind(w).bind(&id).execute(&st.db).await?;
    Ok(id)
}

/// The AI credits `w` has left (this month's allowance not used plus bought
/// credits); None: no limit (billing off). The AI meter (lane S) asks
/// before each turn and answers 402 `ai-credits-exhausted` at zero.
#[allow(dead_code)]
pub async fn ai_credits_left(st: &AppState, w: Uuid) -> ApiResult<Option<f64>> {
    crate::ai_credits::left(st, w).await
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
        // A one-time purchase of AI credits (ai_credits.rs).
        "checkout.session.completed" if obj["metadata"]["kind"] == "ai-credits" => {
            crate::ai_credits::grant_from_checkout(st, obj).await?;
        }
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
            // What it pays, for the cost and revenue table (usage.rs).
            let storage = |i: &&Value| {
                let id = i["price"]["id"].as_str().unwrap_or_default();
                st.config.stripe.as_ref().is_some_and(|s| s.price_storage.as_deref() == Some(id) || s.price_storage_annual.as_deref() == Some(id))
            };
            let items: Vec<&Value> = obj["items"]["data"].as_array().map(|a| a.iter().collect()).unwrap_or_default();
            if let Some(item) = items.iter().find(|i| !storage(i)) {
                sqlx::query("UPDATE workspaces SET billed_quantity = $2, billing_interval = $3 WHERE workspace_id = $1")
                    .bind(w)
                    .bind(item["quantity"].as_i64().unwrap_or(1) as i32)
                    .bind(item["price"]["recurring"]["interval"].as_str())
                    .execute(&st.db)
                    .await?;
            }
            crate::account_events::workspace_changed(st, w).await;
        }
        _ => {}
    }
    Ok(())
}

/// `boards-server stripe-setup`: creates the products and prices in the
/// configured Stripe account and prints the price ids: Solo $48 a year,
/// Teams $8 per editor a month and $72 per editor a year, 100 AI credits
/// for $8 (one-time), and 100 GB of extra storage ($1.30 a month, $15.60 a
/// year).
pub async fn setup(st: &AppState) -> anyhow::Result<()> {
    let e = |e: ApiError| anyhow::anyhow!("{e}");
    let product = |name: &'static str, plan: &'static str| async move {
        stripe_post(st, "products", &[f("name", name), f("metadata[plan]", plan)]).await
    };
    let solo = product("Boards Solo", "solo").await.map_err(e)?;
    let teams = product("Boards Teams", "teams").await.map_err(e)?;
    let credits = product("Boards AI credits (100)", "ai-credits").await.map_err(e)?;
    let storage = product("Boards extra storage (100 GB)", "storage").await.map_err(e)?;
    let id = |v: &Value| v["id"].as_str().unwrap_or_default().to_string();
    for (env, prod, plan, cents, interval) in [
        ("STRIPE_PRICE_SOLO_ANNUAL", &solo, "solo", SOLO_YEAR_CENTS, Some("year")),
        ("STRIPE_PRICE_TEAMS", &teams, "teams", TEAMS_MONTH_CENTS, Some("month")),
        ("STRIPE_PRICE_TEAMS_ANNUAL", &teams, "teams", TEAMS_YEAR_CENTS, Some("year")),
        ("STRIPE_PRICE_AI_CREDITS", &credits, "ai-credits", AI_CREDITS_CENTS, None),
        ("STRIPE_PRICE_STORAGE", &storage, "storage", crate::billing_plans::STORAGE_BLOCK_MONTH_CENTS, Some("month")),
        ("STRIPE_PRICE_STORAGE_ANNUAL", &storage, "storage", crate::billing_plans::STORAGE_BLOCK_MONTH_CENTS * 12, Some("year")),
    ] {
        let mut form = vec![f("product", id(prod)), f("currency", "usd"), f("unit_amount", cents), f("metadata[plan]", plan)];
        if let Some(i) = interval {
            form.push(f("recurring[interval]", i));
            form.push(f("recurring[usage_type]", "licensed"));
        }
        let price = stripe_post(st, "prices", &form).await.map_err(e)?;
        println!("{env}={}", id(&price));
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

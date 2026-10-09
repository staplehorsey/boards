//! Stripe billing (docs/PRICING.md, "Chosen pricing"): simple, annual plans
//! with editor seats; viewers, commenters and guests are always free.
//!
//! - **Trial**: a new hosted workspace has 14 days of Team, trial-sized (3
//!   editors, 5 GB, 25 AI credits), no card. Then it chooses Solo or Team,
//!   or turns read-only (nothing is deleted).
//! - **Solo**: $48 a year; one editor, 10 GB, 25 AI credits a month.
//! - **Team**: $600 a year with 10 editor seats, and 10-seat packs at $500 a
//!   year, up to 250 seats; SSO, full history, 10 GB and 25 AI credits a
//!   month per seat, pooled. A pack added mid-term is prorated to the
//!   renewal; packs removed go at the renewal.
//! - **Custom** (Enterprise, above 250 seats): set by a platform admin, no Stripe.
//! - Extra AI credits ($8 per 100, one-time; ai_credits.rs) and storage
//!   blocks (100 GB, $15.60 a year) on top.
//!
//! Checkout and the customer portal are Stripe-hosted; webhooks keep each
//! workspace's plan in step; the changes in the app are in
//! billing_plans.rs. With billing off (self-hosting) nothing is limited.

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

/// The plans bought through Stripe: (plan, product name).
pub const PLANS: &[(&str, &str)] = &[("solo", "Boards Solo"), ("teams", "Boards Team")];

/// Prices in cents, all by the year.
pub const SOLO_YEAR_CENTS: i64 = 4800;
pub const TEAM_YEAR_CENTS: i64 = 60000;
pub const TEAM_PACK_YEAR_CENTS: i64 = 50000;
pub const AI_CREDITS_CENTS: i64 = 800;
pub const AI_CREDITS_PER_PACK: i64 = 100;

/// Team's seats: 10 with the base, 10 a pack, at most 250 (then: contact us).
pub const TEAM_BASE_SEATS: i64 = 10;
pub const SEATS_PER_PACK: i64 = 10;
pub const MAX_TEAM_SEATS: i64 = 250;

/// The trial: 14 days, 3 editors, 5 GB, 25 AI credits.
pub const TRIAL_DAYS: i64 = 14;
const TRIAL_SEATS: i64 = 3;
const TRIAL_STORAGE_GB: i64 = 5;

/// AI credits and storage per seat (Solo has one).
pub const AI_CREDITS_PER_SEAT: i64 = 25;
const STORAGE_GB_PER_SEAT: i64 = 10;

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
/// (`plan-features` in the client's local library): nothing; every plan has
/// every feature (storage is in `entitlement`).
pub fn plan_features(_billing: bool, _plan: &str) -> Value {
    json!({})
}

/// The editors of `w`: members who can change things (owner, admins,
/// members). Viewers and commenters are free.
pub async fn editors(db: &sqlx::PgPool, w: Uuid) -> ApiResult<i64> {
    Ok(sqlx::query_scalar("SELECT count(*) FROM members WHERE workspace_id = $1 AND role IN ('owner', 'admin', 'member')")
        .bind(w)
        .fetch_one(db)
        .await?)
}

/// What a workspace may use now: None is no limit (billing off).
#[derive(Debug, Clone)]
pub struct Entitlement {
    /// trial, solo, teams or custom.
    pub plan: String,
    /// Why it is read-only: `trial-ended` or `subscription-ended`.
    pub lapsed: Option<&'static str>,
    pub seats: Option<i64>,
    pub storage_bytes: Option<i64>,
    pub ai_credits: Option<i64>,
    pub max_file_bytes: i64,
    pub sso: bool,
    pub trial_ends: Option<chrono::DateTime<chrono::Utc>>,
    /// Team's packs now (and from the renewal, when fewer).
    pub packs: i64,
    pub packs_next: Option<(i64, chrono::DateTime<chrono::Utc>)>,
    pub storage_blocks: i64,
}

const GB: i64 = 1024 * 1024 * 1024;

/// What workspace `w` may use now (its plan, trial, packs, custom plan).
pub async fn entitlement(st: &AppState, w: Uuid) -> ApiResult<Entitlement> {
    #[allow(clippy::type_complexity)]
    let row: (String, String, bool, Option<chrono::DateTime<chrono::Utc>>, i32, Option<i32>, Option<chrono::DateTime<chrono::Utc>>, i32, Option<i32>, Option<i32>, Option<i32>) =
        sqlx::query_as(
            "SELECT plan, plan_status, comped, trial_ends, seat_packs, seat_packs_next, seat_packs_change, storage_blocks,
                    custom_seats, custom_storage_gb, custom_ai_credits FROM workspaces WHERE workspace_id = $1",
        )
        .bind(w)
        .fetch_optional(&st.db)
        .await?
        .ok_or_else(|| ApiError::NotFound("workspace".into()))?;
    let (plan, status, comped, trial_ends, packs, packs_next, packs_change, blocks, c_seats, c_storage, c_ai) = row;
    let now = chrono::Utc::now();
    // Packs removed take effect at the renewal.
    let (packs, packs_next) = match (packs_next, packs_change) {
        (Some(n), Some(at)) if now >= at => (n as i64, None),
        (Some(n), Some(at)) => (packs as i64, Some((n as i64, at))),
        _ => (packs as i64, None),
    };
    let mut e = Entitlement {
        plan: plan.clone(),
        lapsed: None,
        seats: None,
        storage_bytes: None,
        ai_credits: None,
        max_file_bytes: 64 * 1024 * 1024,
        sso: true,
        trial_ends,
        packs,
        packs_next,
        storage_blocks: blocks as i64,
    };
    if !st.config.billing {
        return Ok(e);
    }
    let blocks_bytes = blocks as i64 * crate::billing_plans::STORAGE_BLOCK_GB * GB;
    match plan.as_str() {
        "solo" => {
            e.seats = Some(1);
            e.storage_bytes = Some(STORAGE_GB_PER_SEAT * GB + blocks_bytes);
            e.ai_credits = Some(AI_CREDITS_PER_SEAT);
            e.sso = false;
        }
        "teams" => {
            let seats = (TEAM_BASE_SEATS + SEATS_PER_PACK * packs).min(MAX_TEAM_SEATS);
            e.seats = Some(seats);
            e.storage_bytes = Some(STORAGE_GB_PER_SEAT * GB * seats + blocks_bytes);
            e.ai_credits = Some(AI_CREDITS_PER_SEAT * seats);
        }
        "custom" => {
            let seats = c_seats.unwrap_or(MAX_TEAM_SEATS as i32) as i64;
            e.seats = Some(seats);
            e.storage_bytes = Some(c_storage.map(|g| g as i64 * GB).unwrap_or(STORAGE_GB_PER_SEAT * GB * seats) + blocks_bytes);
            e.ai_credits = Some(c_ai.map(i64::from).unwrap_or(AI_CREDITS_PER_SEAT * seats));
        }
        // The trial (and anything unknown): trial-sized.
        _ => {
            e.plan = "trial".into();
            e.seats = Some(TRIAL_SEATS);
            e.storage_bytes = Some(TRIAL_STORAGE_GB * GB);
            e.ai_credits = Some(AI_CREDITS_PER_SEAT);
            if !comped && trial_ends.is_none_or(|t| now >= t) {
                e.lapsed = Some("trial-ended");
            }
        }
    }
    if matches!(e.plan.as_str(), "solo" | "teams") && status == "canceled" && !comped {
        e.lapsed = Some("subscription-ended");
    }
    Ok(e)
}

/// The largest upload and the storage `w` may fill, in bytes.
async fn upload_limits(st: &AppState, w: Uuid) -> ApiResult<(i64, i64)> {
    let e = entitlement(st, w).await?;
    Ok((e.max_file_bytes, e.storage_bytes.unwrap_or(i64::MAX)))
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

/// Whether `w` may use single sign-on (OIDC, SAML): Team, the trial and
/// custom plans on the hosted service; everyone with billing off.
pub async fn sso_allowed(st: &AppState, w: Uuid) -> ApiResult<bool> {
    let e = entitlement(st, w).await?;
    Ok(e.sso && e.lapsed.is_none())
}

/// The plan as the client shows it: what it allows, and why it is read-only.
fn entitlement_json(e: &Entitlement) -> Value {
    json!({
        "plan": e.plan, "seats": e.seats, "storage-limit": e.storage_bytes, "ai-credits": e.ai_credits,
        "trial-ends": e.trial_ends, "lapsed": e.lapsed, "read-only?": e.lapsed.is_some(),
        "packs": e.packs, "packs-next": e.packs_next.map(|(n, at)| json!({ "packs": n, "from": at })),
        "storage-blocks": e.storage_blocks, "max-seats": MAX_TEAM_SEATS,
    })
}

/// A workspace as `account.get-user` lists it: its row, with the plan's
/// restrictions and limits.
pub async fn describe(st: &AppState, info: workspaces::WorkspaceInfo) -> ApiResult<Value> {
    let limits = limits(st, info.workspace_id, &info.plan).await?;
    let features = plan_features(st.config.billing, &info.plan);
    let e = entitlement(st, info.workspace_id).await?;
    let mut v = serde_json::to_value(&info).map_err(|e| ApiError::Internal(e.into()))?;
    v["data"] = workspaces::Settings::from_value(&info.settings).to_value();
    v["photo-url"] = json!(info.photo_updated.map(|u| crate::workspace_identity::photo_url(info.workspace_id, u)));
    v["limits"] = limits;
    v["plan-features"] = features;
    // A lapsed trial or subscription: read-only until a plan is chosen.
    v["entitlement"] = entitlement_json(&e);
    v["read-only?"] = json!(e.lapsed.is_some());
    Ok(v)
}

pub async fn plan_info(st: &AppState, w: Uuid) -> ApiResult<Value> {
    let p = plan_of(st, w).await?;
    let e = entitlement(st, w).await?;
    let members = workspaces::member_count(&st.db, w).await?;
    let editors = editors(&st.db, w).await?;
    Ok(json!({
        "limits": limits(st, w, &p.plan).await?,
        "plan-features": plan_features(st.config.billing, &p.plan),
        "billing": st.config.billing,
        "plan": if st.config.billing { e.plan.clone() } else { "teams".into() },
        "status": p.status,
        "comped": p.comped,
        "members": members,
        "editors": editors,
        "max-editors": e.seats,
        "storage-limit": e.storage_bytes,
        "entitlement": entitlement_json(&e),
        "plans": [
            {"plan": "solo", "name": "Boards Solo", "price-cents": SOLO_YEAR_CENTS, "interval": "year", "seats": 1},
            {"plan": "teams", "name": "Boards Team", "price-cents": TEAM_YEAR_CENTS, "interval": "year", "seats": TEAM_BASE_SEATS,
             "pack-cents": TEAM_PACK_YEAR_CENTS, "pack-seats": SEATS_PER_PACK, "max-seats": MAX_TEAM_SEATS},
        ],
    }))
}

/// Whether someone may join `w` (or be made) with `role`: viewers and
/// commenters always; an editor needs a free seat (402 `seat-limit`).
pub async fn check_can_add(st: &AppState, w: Uuid, role: workspaces::Role) -> ApiResult<()> {
    if role < workspaces::Role::Member {
        return Ok(());
    }
    let e = entitlement(st, w).await?;
    let Some(seats) = e.seats else { return Ok(()) };
    if editors(&st.db, w).await? >= seats {
        return Err(seat_limit(&e.plan, seats));
    }
    Ok(())
}

fn seat_limit(plan: &str, seats: i64) -> ApiError {
    let message = match plan {
        "trial" => format!("The trial has {seats} editor seats. Choose Team for more; viewers and commenters are free."),
        "solo" => "Solo has one editor. Choose Team for more; viewers and commenters are free.".to_string(),
        "teams" if seats >= MAX_TEAM_SEATS => format!("All {seats} editor seats are in use. Contact us for more than {MAX_TEAM_SEATS}."),
        _ => format!("All {seats} editor seats are in use. Buy 10 more seats, or make someone a viewer or commenter (they're free)."),
    };
    ApiError::Coded(StatusCode::PAYMENT_REQUIRED, "seat-limit", message)
}

/// The seat check of `user` becoming an editor (`role`) of `w`, in the
/// transaction `tx` that makes them one: the workspace's row is locked first,
/// so people joining at once count one after the other and never pass the
/// plan's seats (`check_can_add` alone only says whether there is room now,
/// for invitations). Viewers and commenters are free.
pub async fn seat_guard(st: &AppState, tx: &mut sqlx::PgConnection, w: Uuid, user: Uuid, role: workspaces::Role) -> ApiResult<()> {
    if role < workspaces::Role::Member {
        return Ok(());
    }
    let e = entitlement(st, w).await?;
    let Some(seats) = e.seats else { return Ok(()) };
    sqlx::query("SELECT 1 FROM workspaces WHERE workspace_id = $1 FOR UPDATE").bind(w).execute(&mut *tx).await?;
    let others: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM members WHERE workspace_id = $1 AND user_id <> $2 AND role IN ('owner', 'admin', 'member')",
    )
    .bind(w)
    .bind(user)
    .fetch_one(&mut *tx)
    .await?;
    if others >= seats {
        return Err(seat_limit(&e.plan, seats));
    }
    Ok(())
}

/// `check_can_add` for an editor (a member joining by email domain or single sign-on).
pub async fn check_can_add_member(st: &AppState, w: Uuid) -> ApiResult<()> {
    check_can_add(st, w, workspaces::Role::Member).await
}

/// A workspace whose trial ended or whose subscription lapsed is read-only
/// until it chooses a plan (nothing is deleted).
pub async fn check_writable(st: &AppState, w: Uuid) -> ApiResult<()> {
    if !st.config.billing {
        return Ok(());
    }
    match entitlement(st, w).await?.lapsed {
        Some("trial-ended") => Err(ApiError::Coded(
            StatusCode::PAYMENT_REQUIRED,
            "trial-ended",
            "The trial has ended: choose Solo or Team to keep editing. Nothing is deleted.".into(),
        )),
        Some(_) => Err(ApiError::Coded(
            StatusCode::PAYMENT_REQUIRED,
            "subscription-ended",
            "This workspace's subscription has ended: choose a plan to keep editing. Nothing is deleted.".into(),
        )),
        None => Ok(()),
    }
}

/// A Stripe Checkout URL for moving workspace `w` to `plan` (Solo, or Team
/// with `packs` 10-seat packs on top of the base's 10 seats).
pub async fn checkout(st: &AppState, w: Uuid, user: Uuid, plan: &str, packs: i64) -> ApiResult<String> {
    let s = stripe(st)?;
    let missing = || ApiError::BadRequest(format!("{plan} isn't offered on this server"));
    let mut form = vec![f("mode", "subscription")];
    match plan {
        "solo" => {
            form.push(f("line_items[0][price]", s.price_solo_annual.clone().ok_or_else(missing)?));
            form.push(f("line_items[0][quantity]", 1));
        }
        "teams" => {
            let packs = crate::billing_plans::check_packs(packs, editors(&st.db, w).await?)?;
            form.push(f("line_items[0][price]", s.price_team.clone().ok_or_else(missing)?));
            form.push(f("line_items[0][quantity]", 1));
            if packs > 0 {
                form.push(f("line_items[1][price]", s.price_team_pack.clone().ok_or_else(missing)?));
                form.push(f("line_items[1][quantity]", packs));
            }
        }
        _ => return Err(ApiError::BadRequest("plan is solo or teams".into())),
    }
    if plan == "solo" && editors(&st.db, w).await? > 1 {
        return Err(ApiError::Coded(StatusCode::CONFLICT, "too-many-editors", "Solo has one editor: choose Team, or make the others viewers or commenters (they're free).".into()));
    }
    let customer = ensure_customer(st, w, user).await?;
    let base = &st.config.public_url;
    form.extend([
        f("customer", &customer),
        f("client_reference_id", w),
        f("subscription_data[metadata][workspace_id]", w),
        f("subscription_data[metadata][plan]", plan),
        f("success_url", format!("{base}/?checkout=success")),
        f("cancel_url", format!("{base}/?checkout=canceled")),
    ]);
    let session = stripe_post(st, "checkout/sessions", &form).await?;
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

/// Handles a Stripe event once: the event is recorded as handled in the
/// transaction that makes its change, so an event that fails is neither
/// (Stripe sends it again, and it is handled then). Open pages hear of the
/// change once it is committed.
async fn handle_event(st: &AppState, event: &Value) -> ApiResult<()> {
    let id = event["id"].as_str().unwrap_or_default();
    let mut tx = st.db.begin().await?;
    let fresh = sqlx::query("INSERT INTO stripe_events (event_id) VALUES ($1) ON CONFLICT DO NOTHING")
        .bind(id)
        .execute(&mut *tx)
        .await?
        .rows_affected()
        > 0;
    if !fresh {
        return Ok(());
    }
    let changed = apply_event(st, &mut tx, event).await?;
    tx.commit().await?;
    if let Some(w) = changed {
        crate::account_events::workspace_changed(st, w).await;
    }
    Ok(())
}

/// What `event` changes, in `tx`; the workspace it changed.
async fn apply_event(st: &AppState, tx: &mut sqlx::PgConnection, event: &Value) -> ApiResult<Option<Uuid>> {
    let obj = &event["data"]["object"];
    match event["type"].as_str().unwrap_or_default() {
        // A one-time purchase of AI credits (ai_credits.rs).
        "checkout.session.completed" if obj["metadata"]["kind"] == "ai-credits" => {
            return crate::ai_credits::grant_from_checkout(&mut *tx, obj).await;
        }
        "customer.subscription.created" | "customer.subscription.updated" | "customer.subscription.deleted" => {
            let Some(w) = obj["metadata"]["workspace_id"].as_str().and_then(|s| s.parse::<Uuid>().ok()) else {
                return Ok(None);
            };
            let plan = obj["metadata"]["plan"].as_str().unwrap_or("solo");
            let status = match obj["status"].as_str().unwrap_or_default() {
                "active" | "trialing" => "active",
                "past_due" | "unpaid" | "incomplete" => "past_due",
                _ => "canceled",
            };
            let status = if event["type"] == "customer.subscription.deleted" { "canceled" } else { status };
            // Stripe doesn't keep the order of its events: one older than the
            // last applied (by its `created`) arrived late, and changes nothing.
            let at = event["created"].as_i64().unwrap_or(0);
            let applied = sqlx::query(
                // A plan the operator comped (Platform admin) stays as it is.
                "UPDATE workspaces SET plan = $2, plan_status = $3, stripe_subscription = $4,
                        stripe_customer = coalesce(stripe_customer, $5), stripe_event_at = $6
                  WHERE workspace_id = $1 AND NOT comped AND (stripe_event_at IS NULL OR stripe_event_at <= $6)",
            )
            .bind(w)
            .bind(plan)
            .bind(status)
            .bind(obj["id"].as_str())
            .bind(obj["customer"].as_str())
            .bind(at)
            .execute(&mut *tx)
            .await?
            .rows_affected();
            if applied == 0 {
                return Ok(None);
            }
            // Team's packs, as Stripe bills them (billing_plans.rs keeps removals until the renewal).
            let pack_price = st.config.stripe.as_ref().and_then(|s| s.price_team_pack.clone());
            let packs = obj["items"]["data"]
                .as_array()
                .into_iter()
                .flatten()
                .find(|i| pack_price.as_deref().is_some_and(|p| i["price"]["id"].as_str() == Some(p)))
                .and_then(|i| i["quantity"].as_i64())
                .unwrap_or(0);
            if plan == "teams" && status != "canceled" {
                sqlx::query(
                    "UPDATE workspaces SET seat_packs = greatest(seat_packs, $2), billing_interval = 'year'
                     WHERE workspace_id = $1 AND seat_packs_next IS NULL",
                )
                .bind(w)
                .bind(packs as i32)
                .execute(&mut *tx)
                .await?;
            }
            return Ok(Some(w));
        }
        _ => {}
    }
    Ok(None)
}

/// `boards-server stripe-setup`: creates the products and prices in the
/// configured Stripe account and prints the price ids: Solo $48 a year,
/// Team $600 a year (10 seats), a 10-seat pack $500 a year, 100 AI credits
/// for $8 (one-time), and a 100 GB storage block $15.60 a year.
pub async fn setup(st: &AppState) -> anyhow::Result<()> {
    let e = |e: ApiError| anyhow::anyhow!("{e}");
    let product = |name: &'static str, plan: &'static str| async move {
        stripe_post(st, "products", &[f("name", name), f("metadata[plan]", plan)]).await
    };
    let solo = product("Boards Solo", "solo").await.map_err(e)?;
    let team = product("Boards Team (10 editor seats)", "teams").await.map_err(e)?;
    let pack = product("Boards Team: 10 more editor seats", "team-pack").await.map_err(e)?;
    let credits = product("Boards AI credits (100)", "ai-credits").await.map_err(e)?;
    let storage = product("Boards extra storage (100 GB)", "storage").await.map_err(e)?;
    let id = |v: &Value| v["id"].as_str().unwrap_or_default().to_string();
    for (env, prod, plan, cents, recurring) in [
        ("STRIPE_PRICE_SOLO_ANNUAL", &solo, "solo", SOLO_YEAR_CENTS, true),
        ("STRIPE_PRICE_TEAM", &team, "teams", TEAM_YEAR_CENTS, true),
        ("STRIPE_PRICE_TEAM_PACK", &pack, "team-pack", TEAM_PACK_YEAR_CENTS, true),
        ("STRIPE_PRICE_AI_CREDITS", &credits, "ai-credits", AI_CREDITS_CENTS, false),
        ("STRIPE_PRICE_STORAGE", &storage, "storage", crate::billing_plans::STORAGE_BLOCK_YEAR_CENTS, true),
    ] {
        let mut form = vec![f("product", id(prod)), f("currency", "usd"), f("unit_amount", cents), f("metadata[plan]", plan)];
        if recurring {
            form.push(f("recurring[interval]", "year"));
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

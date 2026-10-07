//! Per-workspace usage and what it costs us: the design goal is to know what
//! each paying workspace costs to serve (docs/PRICING.md, "Chosen pricing").
//!
//! Meters, one row per workspace and day (`usage_daily`):
//!
//! - **storage**: the day's largest total of the workspace's files (uploads,
//!   thumbnails), measured hourly; GB-days add up from it;
//! - **egress**: bytes served: file downloads, first loads, exports
//!   (`egress`);
//! - **realtime**: editor-seconds (open sockets of people who can edit) and the
//!   most sockets open at once (`socket`);
//! - **email**: messages sent for the workspace (`email`);
//! - **AI**: credits, cost and BYO turns come from the AI meter
//!   (`ai_usage`, lane S).
//!
//! The counters are kept in memory and written every minute, so serving a
//! file or a load costs a hash map update.
//!
//! A unit-cost table (`cost_units`, set by the platform admin; defaults from
//! the Hetzner model) turns the meters into an estimated monthly cost, which
//! the platform admin sees next to revenue (`platform.usage-costs`, CSV at
//! `/admin/usage.csv`). Owners and admins see their workspace's usage and
//! bill, not our costs (`workspace.get-usage`, Settings → Usage).

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use axum::extract::{Query, State};
use axum::http::header;
use axum::response::{IntoResponse, Response};
use chrono::{DateTime, Datelike, NaiveDate, TimeZone, Utc};
use serde::Deserialize;
use serde_json::{json, Map, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

// ---------------------------------------------------------------------------
// Counters

#[derive(Default)]
struct Pending {
    egress: i64,
    emails: i64,
}

#[derive(Default)]
struct Live {
    editors: i64,
    total: i64,
    /// The most sockets open since the last write.
    peak: i64,
}

struct Counters {
    pending: HashMap<Uuid, Pending>,
    live: HashMap<Uuid, Live>,
    last_flush: Instant,
}

fn counters() -> &'static Mutex<Counters> {
    static C: OnceLock<Mutex<Counters>> = OnceLock::new();
    C.get_or_init(|| Mutex::new(Counters { pending: HashMap::new(), live: HashMap::new(), last_flush: Instant::now() }))
}

/// `bytes` served for workspace `w` (a file, a first load, an export).
pub fn egress(w: Uuid, bytes: usize) {
    counters().lock().unwrap().pending.entry(w).or_default().egress += bytes as i64;
}

/// An email sent for workspace `w`.
pub fn email(w: Uuid) {
    counters().lock().unwrap().pending.entry(w).or_default().emails += 1;
}

/// An open socket of workspace `w`, counted until it is dropped.
pub struct SocketGuard {
    w: Uuid,
    editor: bool,
}

/// Counts a socket open on `w` (by someone who can edit, or only watch).
pub fn socket(w: Uuid, editor: bool) -> SocketGuard {
    let mut c = counters().lock().unwrap();
    let live = c.live.entry(w).or_default();
    live.total += 1;
    live.editors += i64::from(editor);
    live.peak = live.peak.max(live.total);
    SocketGuard { w, editor }
}

impl Drop for SocketGuard {
    fn drop(&mut self) {
        let mut c = counters().lock().unwrap();
        if let Some(live) = c.live.get_mut(&self.w) {
            live.total -= 1;
            live.editors -= i64::from(self.editor);
        }
    }
}

/// Writes the counters into today's rows.
pub async fn flush(db: &PgPool) -> ApiResult<()> {
    let rows: Vec<(Uuid, i64, i64, i64, i64)> = {
        let mut c = counters().lock().unwrap();
        let elapsed = c.last_flush.elapsed().as_secs() as i64;
        c.last_flush = Instant::now();
        let pending = std::mem::take(&mut c.pending);
        let mut out: HashMap<Uuid, (i64, i64, i64, i64)> = HashMap::new();
        for (w, p) in pending {
            let e = out.entry(w).or_default();
            e.0 += p.egress;
            e.1 += p.emails;
        }
        for (w, live) in c.live.iter_mut() {
            if live.peak > 0 || live.editors > 0 {
                let e = out.entry(*w).or_default();
                e.2 += live.editors.max(0) * elapsed;
                e.3 = e.3.max(live.peak);
            }
            live.peak = live.total;
        }
        c.live.retain(|_, l| l.total > 0);
        out.into_iter().map(|(w, (a, b, s, p))| (w, a, b, s, p)).collect()
    };
    for (w, egress, emails, secs, peak) in rows {
        let r = sqlx::query(
            "INSERT INTO usage_daily (workspace_id, day, egress_bytes, emails, editor_seconds, peak_sockets)
             VALUES ($1, current_date, $2, $3, $4, $5)
             ON CONFLICT (workspace_id, day) DO UPDATE SET
               egress_bytes = usage_daily.egress_bytes + EXCLUDED.egress_bytes,
               emails = usage_daily.emails + EXCLUDED.emails,
               editor_seconds = usage_daily.editor_seconds + EXCLUDED.editor_seconds,
               peak_sockets = greatest(usage_daily.peak_sockets, EXCLUDED.peak_sockets)",
        )
        .bind(w)
        .bind(egress)
        .bind(emails as i32)
        .bind(secs)
        .bind(peak as i32)
        .execute(db)
        .await;
        // A workspace deleted meanwhile has nothing to keep.
        if let Err(e) = r {
            tracing::debug!(error = %e, workspace = %w, "usage row not written");
        }
    }
    Ok(())
}

/// Today's storage of every workspace with files.
pub async fn measure_storage(db: &PgPool) -> ApiResult<()> {
    sqlx::query(
        "INSERT INTO usage_daily (workspace_id, day, storage_bytes)
         SELECT workspace_id, current_date, sum(coalesce(size, declared_size, 0))::bigint FROM assets GROUP BY workspace_id
         ON CONFLICT (workspace_id, day) DO UPDATE SET storage_bytes = greatest(usage_daily.storage_bytes, EXCLUDED.storage_bytes)",
    )
    .execute(db)
    .await?;
    Ok(())
}

/// Writes the counters every minute and measures storage every hour.
pub fn spawn_worker(st: AppState) {
    tokio::spawn(async move {
        let mut last_storage = Instant::now() - Duration::from_secs(3600);
        loop {
            tokio::time::sleep(Duration::from_secs(60)).await;
            if let Err(e) = flush(&st.db).await {
                tracing::warn!(error = %e, "writing usage failed");
            }
            if last_storage.elapsed() >= Duration::from_secs(3600) {
                last_storage = Instant::now();
                if let Err(e) = measure_storage(&st.db).await {
                    tracing::warn!(error = %e, "measuring storage failed");
                }
            }
        }
    });
}

/// `GET /auth/dev-usage` (DEV_AUTH only): writes the counters and measures
/// storage now, for tests.
pub async fn dev_flush(State(st): State<AppState>) -> Response {
    if !st.config.dev_auth {
        return axum::http::StatusCode::NOT_FOUND.into_response();
    }
    match async { flush(&st.db).await?; measure_storage(&st.db).await }.await {
        Ok(()) => axum::Json(json!({ "ok": true })).into_response(),
        Err(e) => (axum::http::StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

// ---------------------------------------------------------------------------
// Unit costs

/// The unit costs in US dollars, with the defaults from the Hetzner model:
/// object storage €8.70/TB-month, egress €1/TB, Postmark email, the app
/// servers per editor-hour, the fixed costs per editor at ~1,000 seats, and
/// Stripe's share of revenue.
pub const DEFAULT_UNITS: &[(&str, f64, &str)] = &[
    ("storage-gb-month", 0.0102, "storage, per GB-month"),
    ("egress-gb", 0.00117, "egress, per GB"),
    ("editor-hour", 0.002, "realtime, per editor-hour"),
    ("email", 0.0015, "email, per message"),
    ("seat-overhead-month", 0.42, "fixed costs, per editor a month"),
    ("stripe-percent", 3.6, "Stripe, percent of revenue"),
];

pub async fn units(db: &PgPool) -> ApiResult<Map<String, Value>> {
    let set: Vec<(String, f64)> = sqlx::query_as("SELECT key, value FROM cost_units").fetch_all(db).await?;
    let mut out = Map::new();
    for (k, v, _) in DEFAULT_UNITS {
        // Env overrides the default (COST_STORAGE_GB_MONTH…); the admin's setting overrides both.
        let env = std::env::var(format!("COST_{}", k.to_uppercase().replace('-', "_"))).ok().and_then(|s| s.parse::<f64>().ok());
        out.insert((*k).into(), json!(env.unwrap_or(*v)));
    }
    for (k, v) in set {
        if out.contains_key(&k) {
            out.insert(k, json!(v));
        }
    }
    Ok(out)
}

// ---------------------------------------------------------------------------
// A month of a workspace

/// The month "YYYY-MM" (default this one): its first day and the next month's.
fn month(p: &Value) -> ApiResult<(NaiveDate, NaiveDate)> {
    let now = Utc::now();
    let (y, m) = match p["month"].as_str() {
        Some(s) => {
            let (y, m) = s.split_once('-').ok_or_else(|| ApiError::BadRequest("month is YYYY-MM".into()))?;
            (y.parse::<i32>().map_err(|_| ApiError::BadRequest("month".into()))?, m.parse::<u32>().map_err(|_| ApiError::BadRequest("month".into()))?)
        }
        None => (now.year(), now.month()),
    };
    let start = NaiveDate::from_ymd_opt(y, m, 1).ok_or_else(|| ApiError::BadRequest("month".into()))?;
    let next = if m == 12 { NaiveDate::from_ymd_opt(y + 1, 1, 1) } else { NaiveDate::from_ymd_opt(y, m + 1, 1) }.unwrap();
    Ok((start, next))
}

fn at(d: NaiveDate) -> DateTime<Utc> {
    Utc.from_utc_datetime(&d.and_hms_opt(0, 0, 0).unwrap())
}

struct Meters {
    gb_days: f64,
    egress_gb: f64,
    editor_hours: f64,
    peak_sockets: i64,
    emails: i64,
}

async fn meters(db: &PgPool, w: Uuid, start: NaiveDate, next: NaiveDate) -> ApiResult<Meters> {
    let (bytes_days, egress, secs, peak, emails): (f64, f64, f64, i32, i64) = sqlx::query_as(
        "SELECT coalesce(sum(storage_bytes), 0)::float8, coalesce(sum(egress_bytes), 0)::float8, coalesce(sum(editor_seconds), 0)::float8,
                coalesce(max(peak_sockets), 0), coalesce(sum(emails), 0)::bigint
         FROM usage_daily WHERE workspace_id = $1 AND day >= $2 AND day < $3",
    )
    .bind(w)
    .bind(start)
    .bind(next)
    .fetch_one(db)
    .await?;
    let gb = 1024.0 * 1024.0 * 1024.0;
    Ok(Meters { gb_days: bytes_days / gb, egress_gb: egress / gb, editor_hours: secs / 3600.0, peak_sockets: peak as i64, emails })
}

/// What workspace `w` pays a month, in cents, from its plan as Stripe bills it:
/// Solo $48 a year; Teams per editor ($6 yearly, $8 monthly); extra storage;
/// and the AI credits bought in the month. Comped: nothing.
async fn revenue_cents(db: &PgPool, w: Uuid, start: NaiveDate, next: NaiveDate) -> ApiResult<f64> {
    let (plan, status, comped, quantity, interval, blocks): (String, String, bool, Option<i32>, Option<String>, i32) = sqlx::query_as(
        "SELECT plan, plan_status, comped, billed_quantity, billing_interval, storage_blocks FROM workspaces WHERE workspace_id = $1",
    )
    .bind(w)
    .fetch_one(db)
    .await?;
    if comped || status == "canceled" {
        return Ok(0.0);
    }
    let q = quantity.unwrap_or(1).max(1) as f64;
    let plan_cents = match (plan.as_str(), interval.as_deref()) {
        ("solo", _) => crate::billing::SOLO_YEAR_CENTS as f64 / 12.0,
        ("teams", Some("month")) => crate::billing::TEAMS_MONTH_CENTS as f64 * q,
        ("teams", _) => crate::billing::TEAMS_YEAR_CENTS as f64 / 12.0 * q,
        _ => 0.0,
    };
    let storage = if plan == "free" { 0.0 } else { blocks as f64 * crate::billing_plans::STORAGE_BLOCK_MONTH_CENTS as f64 };
    let credits: f64 = sqlx::query_scalar(
        "SELECT coalesce(sum(credits), 0)::float8 FROM ai_credit_grants WHERE workspace_id = $1 AND created >= $2 AND created < $3 AND stripe_session IS NOT NULL",
    )
    .bind(w)
    .bind(at(start))
    .bind(at(next))
    .fetch_one(db)
    .await?;
    let ai = credits / crate::billing::AI_CREDITS_PER_PACK as f64 * crate::billing::AI_CREDITS_CENTS as f64;
    Ok(plan_cents + storage + ai)
}

/// One workspace's month: meters, estimated cost, revenue and margin (USD).
async fn cost_row(st: &AppState, units: &Map<String, Value>, w: Uuid, name: &str, plan: &str, start: NaiveDate, next: NaiveDate) -> ApiResult<Value> {
    let db = &st.db;
    let m = meters(db, w, start, next).await?;
    let editors = crate::billing::editors(db, w).await?;
    let u = |k: &str| units.get(k).and_then(Value::as_f64).unwrap_or(0.0);
    let ai_cost = crate::ai_usage::cost_usd(db, w, at(start), at(next)).await;
    let ai_credits = crate::ai_usage::credits_used(db, w, at(start)).await;
    let revenue = revenue_cents(db, w, start, next).await? / 100.0;
    let days = (next - start).num_days() as f64;
    let parts = json!({
        "storage": m.gb_days / days * u("storage-gb-month"),
        "egress": m.egress_gb * u("egress-gb"),
        "realtime": m.editor_hours * u("editor-hour"),
        "email": m.emails as f64 * u("email"),
        "ai": ai_cost,
        "overhead": editors as f64 * u("seat-overhead-month"),
        "stripe": revenue * u("stripe-percent") / 100.0,
    });
    let cost: f64 = parts.as_object().unwrap().values().filter_map(Value::as_f64).sum();
    let round = |x: f64| (x * 10000.0).round() / 10000.0;
    Ok(json!({
        "workspace-id": w, "name": name, "plan": plan, "editors": editors,
        "storage-gb-days": round(m.gb_days), "egress-gb": round(m.egress_gb), "editor-hours": round(m.editor_hours),
        "peak-sockets": m.peak_sockets, "emails": m.emails, "ai-credits": round(ai_credits), "ai-cost": round(ai_cost),
        "cost-parts": parts, "cost": round(cost), "revenue": round(revenue), "margin": round(revenue - cost),
        "margin-percent": if revenue > 0.0 { json!(round((revenue - cost) / revenue * 100.0)) } else { Value::Null },
    }))
}

/// Every workspace's month, with totals.
async fn cost_table(st: &AppState, p: &Value) -> ApiResult<Value> {
    let (start, next) = month(p)?;
    let units = units(&st.db).await?;
    let list: Vec<(Uuid, String, String)> =
        sqlx::query_as("SELECT workspace_id, name, plan FROM workspaces WHERE deleted IS NULL ORDER BY created").fetch_all(&st.db).await?;
    let mut rows = vec![];
    let (mut cost, mut revenue) = (0.0, 0.0);
    for (w, name, plan) in list {
        let r = cost_row(st, &units, w, &name, &plan, start, next).await?;
        cost += r["cost"].as_f64().unwrap_or(0.0);
        revenue += r["revenue"].as_f64().unwrap_or(0.0);
        rows.push(r);
    }
    // The paying workspaces first, by margin.
    rows.sort_by(|a, b| {
        let key = |r: &Value| (r["revenue"].as_f64().unwrap_or(0.0) > 0.0, r["margin"].as_f64().unwrap_or(0.0));
        let (pa, ma) = key(a);
        let (pb, mb) = key(b);
        pb.cmp(&pa).then(ma.partial_cmp(&mb).unwrap_or(std::cmp::Ordering::Equal))
    });
    Ok(json!({
        "month": start.format("%Y-%m").to_string(), "units": units,
        "unit-labels": DEFAULT_UNITS.iter().map(|(k, _, l)| (k.to_string(), json!(l))).collect::<Map<_, _>>(),
        "rows": rows,
        "totals": { "cost": (cost * 100.0).round() / 100.0, "revenue": (revenue * 100.0).round() / 100.0, "margin": ((revenue - cost) * 100.0).round() / 100.0 },
    }))
}

pub fn handles(action: &str) -> bool {
    matches!(action, "workspace.get-usage")
}

pub fn handles_admin(action: &str) -> bool {
    matches!(action, "platform.usage-costs" | "platform.get-cost-units" | "platform.set-cost-units")
}

/// The platform admin's actions (platform.rs checks who calls).
pub async fn admin_call(st: &AppState, action: &str, p: &Value) -> ApiResult<Value> {
    Ok(match action {
        "platform.usage-costs" => cost_table(st, p).await?,
        "platform.get-cost-units" => json!({ "units": units(&st.db).await? }),
        "platform.set-cost-units" => {
            let Some(set) = p["units"].as_object() else { return Err(ApiError::BadRequest("units is a map".into())) };
            for (k, v) in set {
                if !DEFAULT_UNITS.iter().any(|(d, _, _)| d == k) {
                    return Err(ApiError::BadRequest(format!("unknown unit {k}")));
                }
                match v.as_f64().filter(|x| x.is_finite() && *x >= 0.0) {
                    Some(x) => {
                        sqlx::query("INSERT INTO cost_units (key, value) VALUES ($1, $2) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value")
                            .bind(k)
                            .bind(x)
                            .execute(&st.db)
                            .await?;
                    }
                    None if v.is_null() => {
                        sqlx::query("DELETE FROM cost_units WHERE key = $1").bind(k).execute(&st.db).await?;
                    }
                    None => return Err(ApiError::BadRequest(format!("{k} must be a number of dollars, 0 or more"))),
                }
            }
            json!({ "units": units(&st.db).await? })
        }
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

/// `workspace.get-usage {workspace-id}` (owners and admins): what the
/// workspace used this month, against its allowances, and its bill; a 30-day
/// trend. Not our costs.
pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let w: Uuid = p["workspace-id"].as_str().and_then(|s| s.parse().ok()).ok_or_else(|| ApiError::BadRequest("workspace-id is required".into()))?;
    ws::require(&st.db, w, user, Role::Admin).await?;
    if action != "workspace.get-usage" {
        return Err(ApiError::UnknownAction(action.into()));
    }
    let db = &st.db;
    let (start, next) = month(&json!({}))?;
    let m = meters(db, w, start, next).await?;
    let used: i64 = sqlx::query_scalar("SELECT COALESCE(sum(COALESCE(size, declared_size, 0)), 0)::bigint FROM assets WHERE workspace_id = $1")
        .bind(w)
        .fetch_one(db)
        .await?;
    let trend: Vec<(NaiveDate, i64, i64)> = sqlx::query_as(
        "SELECT day, storage_bytes, egress_bytes FROM usage_daily WHERE workspace_id = $1 AND day > current_date - 30 ORDER BY day",
    )
    .bind(w)
    .fetch_all(db)
    .await?;
    let editors = crate::billing::editors(db, w).await?;
    let members = ws::member_count(db, w).await?;
    let p_ = crate::billing::plan_of(st, w).await?;
    let (quantity, interval): (Option<i32>, Option<String>) =
        sqlx::query_as("SELECT billed_quantity, billing_interval FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(db).await?;
    Ok(json!({
        "month": start.format("%Y-%m").to_string(),
        "billing": st.config.billing,
        "plan": p_.plan,
        "storage": { "used": used, "limit": crate::billing::storage_limit(st, w).await? },
        "egress-bytes": (m.egress_gb * 1024.0 * 1024.0 * 1024.0).round() as i64,
        "editor-hours": (m.editor_hours * 10.0).round() / 10.0,
        "ai-credits": crate::ai_credits::info(st, w).await?,
        "byo-turns": crate::ai_usage::byo_turns(db, w, at(start)).await,
        "editors": editors,
        "free-members": members - editors,
        "billed": { "quantity": quantity, "interval": interval,
                    "month-cents": revenue_cents(db, w, start, next).await? },
        "trend": trend.into_iter().map(|(d, s, e)| json!({ "day": d.to_string(), "storage-bytes": s, "egress-bytes": e })).collect::<Vec<_>>(),
    }))
}

#[derive(Deserialize)]
pub struct CsvQuery {
    #[serde(default)]
    month: Option<String>,
}

/// `GET /admin/usage.csv?month=YYYY-MM` (platform admins): the cost table.
pub async fn csv(State(st): State<AppState>, user: Option<CurrentUser>, Query(q): Query<CsvQuery>) -> ApiResult<Response> {
    let Some(user) = user else { return Err(ApiError::Unauthorized) };
    if !crate::platform::is_admin(&st, &user).await? {
        return Err(ApiError::Forbidden("platform admins only".into()));
    }
    let table = cost_table(&st, &json!({ "month": q.month })).await?;
    let cols = [
        "workspace-id", "name", "plan", "editors", "storage-gb-days", "egress-gb", "editor-hours", "peak-sockets", "emails",
        "ai-credits", "ai-cost", "cost", "revenue", "margin",
    ];
    let cell = |v: &Value| {
        let s = match v {
            // Text that a spreadsheet would run as a formula starts with a quote.
            Value::String(s) if s.starts_with(['=', '+', '-', '@']) => format!("'{s}"),
            Value::String(s) => s.clone(),
            Value::Null => String::new(),
            other => other.to_string(),
        };
        if s.contains([',', '"', '\n']) {
            format!("\"{}\"", s.replace('"', "\"\""))
        } else {
            s
        }
    };
    let mut out = cols.join(",") + "\n";
    for r in table["rows"].as_array().into_iter().flatten() {
        out += &cols.iter().map(|c| cell(&r[*c])).collect::<Vec<_>>().join(",");
        out += "\n";
    }
    let t = &table["totals"];
    out += &format!("total,,,,,,,,,,,{},{},{}\n", t["cost"], t["revenue"], t["margin"]);
    Ok((
        [
            (header::CONTENT_TYPE, "text/csv; charset=utf-8".to_string()),
            (header::CONTENT_DISPOSITION, format!("attachment; filename=\"boards-costs-{}.csv\"", table["month"].as_str().unwrap_or("month"))),
            (header::CACHE_CONTROL, "private, no-store".into()),
        ],
        out,
    )
        .into_response())
}

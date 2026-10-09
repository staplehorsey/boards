//! AI usage and the credit meter.
//!
//! Every request to a model is recorded in `ai_usage` (migration 0036): who,
//! which workspace, the model, the tokens the provider reported (input,
//! output, cache reads and writes) and its credits. A credit is one Sonnet
//! turn: a turn (one message to the agent, however many rounds of tools it
//! takes, or one "generate ideas") costs its model's weight, Sonnet 1, Opus 2,
//! Haiku 0.5, counted on its first request. Requests on someone's own key
//! (`source` `byo`) are recorded with their tokens and cost no credits.
//!
//! Billing reads `credits_used` (ai_credits.rs: the plan's monthly allowance,
//! then credits bought). Before a turn, `reserve` takes its credits, one
//! turn after the other per workspace, and answers 402 `ai-credits-exhausted`
//! ("AI credits are exhausted for this workspace.", the original's words) at
//! none; a turn that gets no answer gives them back (`refund`).
//! With billing off there is no meter at all.
//!
//! `ai.usage {workspace-id}` (members) answers the period's use, for the
//! credits UI: `{metered, period-start, credits-used, credits-left,
//! allowance, mine, by-model: [{model, requests, credits, input-tokens,
//! output-tokens, cache-read-tokens, cache-write-tokens}]}`.
//!
//! For what each workspace costs us (usage.rs), `cost_usd` prices the
//! recorded tokens per model, and `byo_turns` counts turns on people's own
//! keys (shown apart; they cost us nothing).

use axum::http::StatusCode;
use chrono::{DateTime, Datelike, TimeZone, Utc};
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// The credits a turn on `model` costs: Sonnet (and anything else) 1, Opus 2,
/// Haiku 0.5.
pub fn weight(model: &str) -> f64 {
    let m = model.to_ascii_lowercase();
    if m.contains("opus") {
        2.0
    } else if m.contains("haiku") {
        0.5
    } else {
        1.0
    }
}

/// The tokens of one request, as the provider reported them.
#[derive(Debug, Default, Clone, Copy, PartialEq)]
pub struct Tokens {
    pub input: i64,
    pub output: i64,
    pub cache_read: i64,
    pub cache_write: i64,
}

impl Tokens {
    /// From a Messages API answer's `usage`.
    pub fn of_anthropic(usage: &Value) -> Tokens {
        let n = |k: &str| usage[k].as_i64().unwrap_or(0);
        Tokens {
            input: n("input_tokens"),
            output: n("output_tokens"),
            cache_read: n("cache_read_input_tokens"),
            cache_write: n("cache_creation_input_tokens"),
        }
    }
}

/// What a request was for and who made it.
pub struct Request<'a> {
    pub user: Option<Uuid>,
    pub workspace: Uuid,
    /// `chat` or `ideas`.
    pub kind: &'static str,
    pub model: &'a str,
    /// Whether it is the first request of a turn (the one that costs).
    pub first: bool,
    /// On someone's own key (no credits).
    pub byo: bool,
    /// The turn's credits reserved before it (`reserve`): this request's row
    /// is that one, which already holds them.
    pub reserved: Option<Uuid>,
}

/// Reserves the credits of a turn on the server's key (its model's weight)
/// before its first request, when the workspace has some left: the row of
/// that request, written now with the credits and filled in by `record`.
/// Turns at once take their reservations one after the other (a lock per
/// workspace), so they never spend past what is left. None when credits
/// aren't metered (billing off, someone's own key: the caller doesn't ask).
pub async fn reserve(st: &AppState, w: Uuid, user: Option<Uuid>, kind: &'static str, model: &str) -> ApiResult<Option<Uuid>> {
    // The plan's allowance (it doesn't change with use) before the lock.
    let Some(allowance) = crate::ai_credits::allowance(st, w).await? else { return Ok(None) };
    let mut tx = st.db.begin().await?;
    let taken = take(&mut tx, w, user, kind, model, allowance).await;
    // Ended here, whatever happened: a transaction left to roll back later
    // would keep the lock, and every turn waiting for it, until its
    // connection is used again.
    match taken {
        Ok(Some(id)) => {
            tx.commit().await?;
            Ok(Some(id))
        }
        Ok(None) => {
            tx.rollback().await?;
            Err(exhausted())
        }
        Err(e) => {
            let _ = tx.rollback().await;
            Err(e)
        }
    }
}

/// `reserve`'s work in `tx`: its row, or None when nothing is left.
async fn take(tx: &mut sqlx::PgConnection, w: Uuid, user: Option<Uuid>, kind: &'static str, model: &str, allowance: i64) -> ApiResult<Option<Uuid>> {
    sqlx::query("SELECT pg_advisory_xact_lock(hashtextextended('ai-credits:' || $1::text, 0))").bind(w).execute(&mut *tx).await?;
    // What is used and bought, read on the locked connection once the lock is
    // held (every reservation before is committed; and the holder never waits
    // for another connection while the others wait for it).
    let (used, bought_left) = crate::ai_credits::state(&mut *tx, w, allowance).await?;
    if (allowance as f64 - used).max(0.0) + bought_left <= 0.0 {
        return Ok(None);
    }
    let id = Uuid::new_v4();
    sqlx::query(
        "INSERT INTO ai_usage (usage_id, user_id, workspace_id, kind, source, model, input_tokens, output_tokens, cache_read_tokens, cache_write_tokens, credits)
         VALUES ($1, $2, $3, $4, 'server', $5, 0, 0, 0, 0, $6)",
    )
    .bind(id)
    .bind(user)
    .bind(w)
    .bind(kind)
    .bind(model)
    .bind(weight(model))
    .execute(&mut *tx)
    .await?;
    Ok(Some(id))
}

/// Gives back a reservation whose turn never got an answer.
pub async fn refund(db: &PgPool, reserved: Uuid) {
    if let Err(e) = sqlx::query("DELETE FROM ai_usage WHERE usage_id = $1").bind(reserved).execute(db).await {
        tracing::warn!(error = %e, "couldn't refund AI credits");
    }
}

/// Records one request. Never fails the caller: a lost row is logged.
pub async fn record(db: &PgPool, r: &Request<'_>, t: Tokens) {
    if let Some(id) = r.reserved {
        let done = sqlx::query(
            "UPDATE ai_usage SET model = $2, input_tokens = $3, output_tokens = $4, cache_read_tokens = $5, cache_write_tokens = $6 WHERE usage_id = $1",
        )
        .bind(id)
        .bind(r.model)
        .bind(t.input)
        .bind(t.output)
        .bind(t.cache_read)
        .bind(t.cache_write)
        .execute(db)
        .await;
        if let Err(e) = done {
            tracing::warn!(error = %e, "couldn't record AI usage");
        }
        return;
    }
    let credits = if r.first && !r.byo { weight(r.model) } else { 0.0 };
    let done = sqlx::query(
        "INSERT INTO ai_usage (usage_id, user_id, workspace_id, kind, source, model, input_tokens, output_tokens, cache_read_tokens, cache_write_tokens, credits)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11)",
    )
    .bind(Uuid::new_v4())
    .bind(r.user)
    .bind(r.workspace)
    .bind(r.kind)
    .bind(if r.byo { "byo" } else { "server" })
    .bind(r.model)
    .bind(t.input)
    .bind(t.output)
    .bind(t.cache_read)
    .bind(t.cache_write)
    .bind(credits)
    .execute(db)
    .await;
    if let Err(e) = done {
        tracing::warn!(error = %e, "couldn't record AI usage");
    }
}

/// The credits workspace `w` used since `since` (weights applied; requests
/// on someone's own key cost none).
pub async fn credits_used(db: &PgPool, workspace: Uuid, since: DateTime<Utc>) -> f64 {
    sqlx::query_scalar("SELECT COALESCE(sum(credits), 0)::float8 FROM ai_usage WHERE workspace_id = $1 AND created >= $2")
        .bind(workspace)
        .bind(since)
        .fetch_one(db)
        .await
        .unwrap_or_else(|e| {
            tracing::warn!(error = %e, "couldn't read AI usage");
            0.0
        })
}

/// The start of the month `now` is in (UTC): allowances renew then.
pub fn period_start(now: DateTime<Utc>) -> DateTime<Utc> {
    Utc.with_ymd_and_hms(now.year(), now.month(), 1, 0, 0, 0).single().unwrap_or(now)
}

pub fn exhausted() -> ApiError {
    ApiError::Coded(StatusCode::PAYMENT_REQUIRED, "ai-credits-exhausted", "AI credits are exhausted for this workspace.".into())
}

/// `ai.usage {workspace-id}`: this month's AI use of the workspace.
pub async fn usage(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Value> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
    ws::require(&st.db, w, user, Role::Viewer).await?;
    let since = period_start(Utc::now());
    let rows: Vec<(String, i64, f64, i64, i64, i64, i64)> = sqlx::query_as(
        "SELECT model, count(*), COALESCE(sum(credits), 0)::float8, COALESCE(sum(input_tokens), 0)::int8, COALESCE(sum(output_tokens), 0)::int8,
                COALESCE(sum(cache_read_tokens), 0)::int8, COALESCE(sum(cache_write_tokens), 0)::int8
         FROM ai_usage WHERE workspace_id = $1 AND created >= $2 GROUP BY model ORDER BY model",
    )
    .bind(w)
    .bind(since)
    .fetch_all(&st.db)
    .await?;
    let mine: f64 =
        sqlx::query_scalar("SELECT COALESCE(sum(credits), 0)::float8 FROM ai_usage WHERE workspace_id = $1 AND user_id = $2 AND created >= $3")
            .bind(w)
            .bind(user.user_id)
            .bind(since)
            .fetch_one(&st.db)
            .await?;
    let used: f64 = rows.iter().map(|r| r.2).sum();
    let left = crate::billing::ai_credits_left(st, w).await?;
    let allowance = crate::ai_credits::allowance(st, w).await?;
    Ok(json!({
        "metered": left.is_some(),
        "period-start": since.to_rfc3339(),
        "credits-used": used,
        "credits-left": left.map(|l| l.max(0.0)),
        "allowance": allowance,
        "mine": mine,
        "by-model": rows.iter().map(|(model, n, credits, i, o, cr, cw)| json!({
            "model": model, "requests": n, "credits": credits, "input-tokens": i, "output-tokens": o,
            "cache-read-tokens": cr, "cache-write-tokens": cw,
        })).collect::<Vec<_>>(),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_turn_costs_its_models_weight() {
        assert_eq!(weight("claude-sonnet-5-5"), 1.0);
        assert_eq!(weight("claude-opus-5-5"), 2.0);
        assert_eq!(weight("claude-haiku-4-5"), 0.5);
        assert_eq!(weight("some-other-model"), 1.0);
    }

    #[test]
    fn the_period_is_the_month() {
        let now = Utc.with_ymd_and_hms(2026, 10, 7, 15, 4, 5).unwrap();
        assert_eq!(period_start(now), Utc.with_ymd_and_hms(2026, 10, 1, 0, 0, 0).unwrap());
    }

    #[test]
    fn tokens_come_from_the_usage() {
        let t = Tokens::of_anthropic(&json!({"input_tokens": 12, "output_tokens": 30, "cache_read_input_tokens": 2000, "cache_creation_input_tokens": 400}));
        assert_eq!(t, Tokens { input: 12, output: 30, cache_read: 2000, cache_write: 400 });
    }
}

/// Model prices in US dollars per million tokens: (input, cache write,
/// cache read, output). Anthropic's prices, read 2026-10-07 (docs/PRICING.md,
/// section 1.4); anything else is priced as Sonnet.
pub fn price_per_mtok(model: &str) -> (f64, f64, f64, f64) {
    let m = model.to_ascii_lowercase();
    if m.contains("opus") {
        (4.0, 5.0, 0.20, 20.0)
    } else if m.contains("haiku") {
        (1.0, 1.25, 0.10, 5.0)
    } else {
        (2.0, 2.50, 0.20, 10.0)
    }
}

/// What the AI requests of `workspace` cost us between `since` and `until`,
/// in US dollars, from the recorded tokens and each model's price. Requests
/// on someone's own key cost us nothing.
pub async fn cost_usd(db: &PgPool, workspace: Uuid, since: DateTime<Utc>, until: DateTime<Utc>) -> f64 {
    let rows: Vec<(String, i64, i64, i64, i64)> = sqlx::query_as(
        "SELECT model, COALESCE(sum(input_tokens), 0)::int8, COALESCE(sum(cache_write_tokens), 0)::int8,
                COALESCE(sum(cache_read_tokens), 0)::int8, COALESCE(sum(output_tokens), 0)::int8
         FROM ai_usage WHERE workspace_id = $1 AND created >= $2 AND created < $3 AND source <> 'byo' GROUP BY model",
    )
    .bind(workspace)
    .bind(since)
    .bind(until)
    .fetch_all(db)
    .await
    .unwrap_or_default();
    rows.iter()
        .map(|(model, i, cw, cr, o)| {
            let (pi, pcw, pcr, po) = price_per_mtok(model);
            (*i as f64 * pi + *cw as f64 * pcw + *cr as f64 * pcr + *o as f64 * po) / 1_000_000.0
        })
        .sum()
}

/// The turns of `workspace` since `since` made on someone's own key (BYO),
/// shown apart from the credits.
pub async fn byo_turns(db: &PgPool, workspace: Uuid, since: DateTime<Utc>) -> i64 {
    sqlx::query_scalar("SELECT count(*) FROM ai_usage WHERE workspace_id = $1 AND created >= $2 AND source = 'byo'")
        .bind(workspace)
        .bind(since)
        .fetch_one(db)
        .await
        .unwrap_or(0)
}

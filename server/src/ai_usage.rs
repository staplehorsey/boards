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
//! Before a turn, `require_credits` asks how many credits the workspace has
//! left (`credits_left`) and answers 402 `ai-credits-exhausted` ("AI credits
//! are exhausted for this workspace.", the original's words) at none. With
//! billing off there is no meter at all.
//!
//! `ai.usage {workspace-id}` (members) answers the period's use, for the
//! credits UI: `{metered, period-start, credits-used, credits-left,
//! allowance, mine, by-model: [{model, requests, credits, input-tokens,
//! output-tokens, cache-read-tokens, cache-write-tokens}]}`.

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
}

/// Records one request. Never fails the caller: a lost row is logged.
pub async fn record(db: &PgPool, r: &Request<'_>, t: Tokens) {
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

/// The credits workspace `w` used since `since` (weights applied).
pub async fn credits_used(db: &PgPool, workspace: Uuid, since: DateTime<Utc>) -> ApiResult<f64> {
    Ok(sqlx::query_scalar("SELECT COALESCE(sum(credits), 0)::float8 FROM ai_usage WHERE workspace_id = $1 AND created >= $2")
        .bind(workspace)
        .bind(since)
        .fetch_one(db)
        .await?)
}

/// The start of the month `now` is in (UTC): allowances renew then.
pub fn period_start(now: DateTime<Utc>) -> DateTime<Utc> {
    Utc.with_ymd_and_hms(now.year(), now.month(), 1, 0, 0, 0).single().unwrap_or(now)
}

/// Monthly credits by plan: Free 5, Solo 25, Teams 25 per editor (pooled).
pub fn allowance(plan: &str, editors: i64) -> f64 {
    match plan {
        "teams" => 25.0 * editors.max(1) as f64,
        "solo" => 25.0,
        _ => 5.0,
    }
}

/// The credits workspace `w` has left this month, or None when nothing is
/// metered (billing off). The monthly allowance less what was used; credits
/// bought on top are billing's (lane R's `billing::ai_credits_left` takes
/// this over).
pub async fn credits_left(st: &AppState, w: Uuid) -> ApiResult<Option<f64>> {
    if !st.config.billing {
        return Ok(None);
    }
    let plan = crate::billing::plan_of(st, w).await?;
    let editors: i64 = sqlx::query_scalar("SELECT count(*) FROM members WHERE workspace_id = $1 AND role IN ('member', 'admin', 'owner')")
        .bind(w)
        .fetch_one(&st.db)
        .await?;
    let used = credits_used(&st.db, w, period_start(Utc::now())).await?;
    Ok(Some(allowance(&plan.plan, editors) - used))
}

pub fn exhausted() -> ApiError {
    ApiError::Coded(StatusCode::PAYMENT_REQUIRED, "ai-credits-exhausted", "AI credits are exhausted for this workspace.".into())
}

/// Refuses a new turn when the workspace has no credits left (402
/// `ai-credits-exhausted`). A turn on someone's own key isn't metered.
pub async fn require_credits(st: &AppState, w: Uuid) -> ApiResult<()> {
    match credits_left(st, w).await? {
        Some(left) if left <= 0.0 => Err(exhausted()),
        _ => Ok(()),
    }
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
    let left = credits_left(st, w).await?;
    Ok(json!({
        "metered": left.is_some(),
        "period-start": since.to_rfc3339(),
        "credits-used": used,
        "credits-left": left.map(|l| l.max(0.0)),
        "allowance": left.map(|l| l + used),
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
    fn allowances_by_plan() {
        assert_eq!(allowance("free", 3), 5.0);
        assert_eq!(allowance("solo", 1), 25.0);
        assert_eq!(allowance("teams", 4), 100.0);
        assert_eq!(allowance("teams", 0), 25.0);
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

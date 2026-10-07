//! AI usage, as credits (lane S replaces this: its usage recording and the
//! credit meter). `credits_used` is the one function billing reads; until
//! lane S's metering lands it answers 0.

use chrono::{DateTime, Utc};
use sqlx::PgPool;
use uuid::Uuid;

/// The AI credits workspace `workspace` used since `since`, weighted by
/// model (Sonnet 1 a turn, Opus 2, Haiku 0.5; a bring-your-own key costs
/// nothing). lane S replaces this.
pub async fn credits_used(_db: &PgPool, _workspace: Uuid, _since: DateTime<Utc>) -> f64 {
    0.0
}

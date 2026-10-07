//! AI usage, as credits and as cost (lane S replaces this: its usage
//! recording and the credit meter). Billing reads `credits_used`; the usage
//! and cost views read `cost_usd` and `byo_turns`. Until lane S's metering
//! lands they answer 0.

use chrono::{DateTime, Utc};
use sqlx::PgPool;
use uuid::Uuid;

/// The AI credits workspace `workspace` used since `since`, weighted by
/// model (Sonnet 1 a turn, Opus 2, Haiku 0.5; a bring-your-own key costs
/// nothing). lane S replaces this.
pub async fn credits_used(_db: &PgPool, _workspace: Uuid, _since: DateTime<Utc>) -> f64 {
    0.0
}

/// What the AI calls of `workspace` cost us between `since` and `until`, in
/// US dollars, from the tokens and each model's price (BYO keys: zero).
/// lane S replaces this.
pub async fn cost_usd(_db: &PgPool, _workspace: Uuid, _since: DateTime<Utc>, _until: DateTime<Utc>) -> f64 {
    0.0
}

/// The AI turns of `workspace` since `since` made with its own key (BYO),
/// shown apart from the credits. lane S replaces this.
pub async fn byo_turns(_db: &PgPool, _workspace: Uuid, _since: DateTime<Utc>) -> i64 {
    0
}

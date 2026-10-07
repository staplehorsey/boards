use std::sync::Arc;

use sqlx::PgPool;

use crate::config::Config;
use crate::hub::Hub;

#[derive(Clone)]
pub struct AppState {
    pub db: PgPool,
    pub config: Arc<Config>,
    pub hub: Arc<Hub>,
    pub http: reqwest::Client,
    /// Sign-in attempts per client address.
    pub limiter: Arc<crate::accounts::Limiter>,
    /// First loads, built once for everyone opening the same thing at once.
    pub loads: Arc<crate::loads::Loads>,
    /// Wakes the mail worker when a message is queued (mail.rs).
    pub mail_wake: Arc<tokio::sync::Notify>,
}

//! Settings from the environment (see `.env.example`).

use anyhow::{Context, Result};

#[derive(Clone, Debug)]
pub struct Config {
    pub bind: String,
    pub public_url: String,
    pub database_url: String,
    /// Where the built client is served from (index.html and assets).
    pub client_dir: Option<String>,
    pub billing: bool,
    pub zitadel: Option<Zitadel>,
    pub stripe: Option<Stripe>,
    /// Development only: trust an `x-dev-user` header instead of a session.
    pub dev_auth: bool,
}

#[derive(Clone, Debug)]
pub struct Zitadel {
    pub issuer: String,
    /// Where the server reaches Zitadel, when not at the issuer (docker).
    pub internal_url: Option<String>,
    pub client_id: String,
    pub client_secret: String,
    pub service_token: Option<String>,
}

#[derive(Clone, Debug)]
pub struct Stripe {
    pub secret_key: String,
    pub webhook_secret: Option<String>,
    pub price_solo: Option<String>,
    pub price_teams: Option<String>,
}

fn var(name: &str) -> Option<String> {
    std::env::var(name).ok().filter(|v| !v.is_empty())
}

impl Config {
    pub fn from_env() -> Result<Self> {
        // The service token may come from the PAT file Zitadel writes on
        // first start.
        let service_token = var("ZITADEL_SERVICE_TOKEN").or_else(|| {
            var("ZITADEL_SERVICE_TOKEN_FILE").and_then(|f| std::fs::read_to_string(f).ok()).map(|t| t.trim().to_string())
        });
        let zitadel = var("ZITADEL_ISSUER").map(|issuer| Zitadel {
            issuer,
            internal_url: var("ZITADEL_INTERNAL_URL"),
            client_id: var("ZITADEL_CLIENT_ID").unwrap_or_default(),
            client_secret: var("ZITADEL_CLIENT_SECRET").unwrap_or_default(),
            service_token,
        });
        let stripe = var("STRIPE_SECRET_KEY").map(|secret_key| Stripe {
            secret_key,
            webhook_secret: var("STRIPE_WEBHOOK_SECRET"),
            price_solo: var("STRIPE_PRICE_SOLO"),
            price_teams: var("STRIPE_PRICE_TEAMS"),
        });
        Ok(Config {
            bind: var("BIND").unwrap_or_else(|| "0.0.0.0:8080".into()),
            public_url: var("PUBLIC_URL").unwrap_or_else(|| "http://localhost:8080".into()),
            database_url: var("DATABASE_URL").context("DATABASE_URL is required")?,
            client_dir: var("CLIENT_DIR"),
            billing: var("BILLING").map(|v| v != "off").unwrap_or(stripe.is_some()),
            zitadel,
            stripe,
            dev_auth: var("DEV_AUTH").as_deref() == Some("1"),
        })
    }
}

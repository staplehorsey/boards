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
        let zitadel = match (var("ZITADEL_ISSUER"), var("ZITADEL_CLIENT_ID")) {
            (Some(issuer), Some(client_id)) => Some(Zitadel {
                issuer,
                client_id,
                client_secret: var("ZITADEL_CLIENT_SECRET").unwrap_or_default(),
                service_token: var("ZITADEL_SERVICE_TOKEN"),
            }),
            _ => None,
        };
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

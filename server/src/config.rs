//! Settings from the environment (see `.env.example`).

use anyhow::{Context, Result};

#[derive(Clone, Debug)]
pub struct Config {
    pub bind: String,
    pub public_url: String,
    pub database_url: String,
    /// Where the built client is served from (index.html and assets).
    pub client_dir: Option<String>,
    /// `MODE`: what this server is for (docs/SELF-HOSTING.md).
    pub mode: Mode,
    pub billing: bool,
    /// `BUILTIN_TEMPLATES=off` hides the starter templates the client carries (account.get-user
    /// answers `builtin-templates?: false`); on by default.
    pub builtin_templates: bool,
    pub zitadel: Option<Zitadel>,
    pub stripe: Option<Stripe>,
    /// Development only: trust an `x-dev-user` header instead of a session.
    pub dev_auth: bool,
    /// `TRUSTED_PROXIES`: the proxies whose `X-Forwarded-For` says who a
    /// client is (addresses or networks, comma-separated; none by default:
    /// the connection's address counts). accounts::ClientIp.
    pub trusted_proxies: String,
    /// `HUB_BUS=postgres`: live updates cross to the other server processes
    /// sharing the database (bus.rs).
    pub hub_bus: bool,
    /// `GROUP_COMMIT=off`: each write in its own transaction, instead of the
    /// writes that arrive together committed together (commit.rs).
    pub group_commit: bool,
    /// `DATABASE_POOL_SIZE` (default 20): connections this process opens at
    /// most. Several processes on one database share its `max_connections`.
    pub database_pool_size: u32,
    /// How people sign in: built-in accounts, or Zitadel.
    pub auth: AuthMode,
    /// `SMTP_URL` (e.g. `smtps://user:pass@smtp.example.com`), to email
    /// invitations and password resets.
    pub smtp_url: Option<String>,
    /// `SMTP_FROM`: the sender of those emails.
    pub smtp_from: String,
    /// `NOTIFY_EMAIL_DELAY` (seconds, default 60): how long a notification
    /// waits before it is emailed (it isn't if it was read meanwhile).
    pub notify_email_delay_secs: u64,
    /// `PLATFORM_ADMINS`: emails of the people who run this deployment
    /// (Platform edition): they see and manage every workspace.
    pub platform_admins: Vec<String>,
    /// `ANTHROPIC_API_KEY` (and `ANTHROPIC_BASE_URL`, `AI_MODELS`): AI idea
    /// generation and the agent chat.
    pub anthropic: Option<crate::ai::Anthropic>,
    /// `AI_KEYS_SECRET` (32 bytes, base64 or hex): encrypts the AI keys
    /// people bring (ai_keys.rs); without it they can't add any.
    pub ai_keys_secret: Option<[u8; 32]>,
    /// `LINK_ENRICH_ALLOW_PRIVATE=1`: link.enrich may fetch private addresses (tests only).
    pub link_allow_private: bool,
    /// `ITEM_LOG_RETENTION_DAYS` (default 90; 0 keeps everything): how long
    /// the history of a board's changes (item_log) is kept.
    pub item_log_retention_days: Option<u32>,
}

/// `MODE=selfhost` (the default): a server for oneself or a team, with what collaboration, teams and
/// sign-in need and nothing else: no billing, plans or Stripe, no usage metering, AI credits or cost
/// accounting, no platform admin page or bug and abuse reports for it, no custom domains for
/// workspaces. Every workspace has every feature. `MODE=platform`: a host selling workspaces, with all
/// of that (docs/PLATFORM.md).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Mode {
    SelfHost,
    Platform,
}

impl Mode {
    pub fn as_str(self) -> &'static str {
        match self {
            Mode::SelfHost => "selfhost",
            Mode::Platform => "platform",
        }
    }
}

impl Config {
    pub fn platform(&self) -> bool {
        self.mode == Mode::Platform
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AuthMode {
    /// Accounts with passwords kept by this server (Personal and Team).
    Builtin,
    /// Zitadel (Platform, or Team with its identity provider).
    Zitadel,
}

impl AuthMode {
    pub fn as_str(self) -> &'static str {
        match self {
            AuthMode::Builtin => "builtin",
            AuthMode::Zitadel => "zitadel",
        }
    }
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
    /// Solo, by the year ($48; STRIPE_PRICE_SOLO_ANNUAL).
    pub price_solo_annual: Option<String>,
    /// Team's base, by the year, with 10 editor seats ($600; STRIPE_PRICE_TEAM).
    pub price_team: Option<String>,
    /// A pack of 10 more Team seats, by the year ($500; STRIPE_PRICE_TEAM_PACK).
    pub price_team_pack: Option<String>,
    /// 100 AI credits, one-time ($8; STRIPE_PRICE_AI_CREDITS).
    pub price_ai_credits: Option<String>,
    /// A block of 100 GB extra storage, by the year ($15.60, $1.30 a month;
    /// STRIPE_PRICE_STORAGE).
    pub price_storage: Option<String>,
    /// Where Stripe's API is (STRIPE_API_BASE; tests point it at a stand-in).
    pub api_base: String,
}

fn var(name: &str) -> Option<String> {
    std::env::var(name).ok().filter(|v| !v.is_empty())
}

impl Config {
    /// Reads the Zitadel service token from `ZITADEL_SERVICE_TOKEN_FILE`
    /// again, when it wasn't there at start (Zitadel writes it on its first
    /// start, which may finish after the server's).
    pub fn reload_service_token(&mut self) {
        if let Some(z) = self.zitadel.as_mut().filter(|z| z.service_token.is_none()) {
            z.service_token =
                var("ZITADEL_SERVICE_TOKEN_FILE").and_then(|f| std::fs::read_to_string(f).ok()).map(|t| t.trim().to_string()).filter(|t| !t.is_empty());
        }
    }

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
            price_solo_annual: var("STRIPE_PRICE_SOLO_ANNUAL"),
            price_team: var("STRIPE_PRICE_TEAM"),
            price_team_pack: var("STRIPE_PRICE_TEAM_PACK"),
            price_ai_credits: var("STRIPE_PRICE_AI_CREDITS"),
            price_storage: var("STRIPE_PRICE_STORAGE"),
            api_base: var("STRIPE_API_BASE").unwrap_or_else(|| "https://api.stripe.com".into()).trim_end_matches('/').to_string(),
        });
        let mode = match var("MODE").as_deref() {
            None | Some("selfhost") => Mode::SelfHost,
            Some("platform") => Mode::Platform,
            Some(other) => anyhow::bail!("MODE is selfhost or platform, not {other}"),
        };
        let billing = var("BILLING").map(|v| v != "off").unwrap_or(stripe.is_some());
        if billing && mode == Mode::SelfHost {
            anyhow::bail!("billing (BILLING=on or STRIPE_SECRET_KEY) needs MODE=platform; a self-hosted server has none");
        }
        let auth = match var("AUTH").as_deref() {
            Some("builtin") => AuthMode::Builtin,
            Some("zitadel") if zitadel.is_some() => AuthMode::Zitadel,
            Some("zitadel") => anyhow::bail!("AUTH=zitadel needs ZITADEL_ISSUER"),
            Some(other) => anyhow::bail!("AUTH is builtin or zitadel, not {other}"),
            None if zitadel.is_some() => AuthMode::Zitadel,
            None => AuthMode::Builtin,
        };
        Ok(Config {
            bind: var("BIND").unwrap_or_else(|| "0.0.0.0:8080".into()),
            public_url: var("PUBLIC_URL").unwrap_or_else(|| "http://localhost:8080".into()),
            database_url: var("DATABASE_URL").context("DATABASE_URL is required")?,
            client_dir: var("CLIENT_DIR"),
            mode,
            billing,
            builtin_templates: var("BUILTIN_TEMPLATES").map(|v| v != "off").unwrap_or(true),
            zitadel,
            stripe,
            dev_auth: var("DEV_AUTH").as_deref() == Some("1"),
            trusted_proxies: var("TRUSTED_PROXIES").unwrap_or_default(),
            hub_bus: var("HUB_BUS").as_deref() == Some("postgres"),
            group_commit: var("GROUP_COMMIT").as_deref() != Some("off"),
            database_pool_size: var("DATABASE_POOL_SIZE").and_then(|v| v.parse().ok()).filter(|n| *n > 0).unwrap_or(20),
            auth,
            smtp_url: var("SMTP_URL"),
            smtp_from: var("SMTP_FROM").unwrap_or_else(|| "Boards <boards@localhost>".into()),
            notify_email_delay_secs: match var("NOTIFY_EMAIL_DELAY") {
                None => 60,
                Some(v) => v.parse().context("NOTIFY_EMAIL_DELAY is a number of seconds")?,
            },
            item_log_retention_days: match var("ITEM_LOG_RETENTION_DAYS") {
                None => Some(90),
                Some(v) => match v.parse::<u32>().context("ITEM_LOG_RETENTION_DAYS is a number of days (0 keeps everything)")? {
                    0 => None,
                    d => Some(d),
                },
            },
            link_allow_private: var("LINK_ENRICH_ALLOW_PRIVATE").as_deref() == Some("1"),
            ai_keys_secret: match var("AI_KEYS_SECRET") {
                None => None,
                Some(v) => Some(crate::ai_keys::parse_secret(&v).context("AI_KEYS_SECRET is 32 bytes, as base64 or hex")?),
            },
            anthropic: var("ANTHROPIC_API_KEY").map(|key| crate::ai::Anthropic {
                api_key: crate::ai::Secret(key),
                base_url: var("ANTHROPIC_BASE_URL").unwrap_or_else(|| "https://api.anthropic.com".into()),
                models: crate::ai::parse_models(var("AI_MODELS").as_deref()),
            }),
            platform_admins: var("PLATFORM_ADMINS")
                .map(|v| v.split(',').map(|e| e.trim().to_lowercase()).filter(|e| !e.is_empty()).collect())
                .unwrap_or_default(),
        })
    }
}

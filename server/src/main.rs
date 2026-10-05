//! boards-server: the open-source backend for Boards. See docs/SERVER.md.

mod accounts;
mod api;
mod assets;
mod auth;
mod billing;
mod config;
mod domains;
mod error;
mod hub;
mod items;
mod mail;
mod mcp;
mod oidc;
mod portability;
mod sharing;
mod sso;
mod state;
mod teams;
mod transit;
mod workspaces;
mod zitadel;
mod ws;

use std::sync::Arc;

use axum::extract::DefaultBodyLimit;
use axum::routing::{get, post};
use axum::Router;
use tower_http::services::{ServeDir, ServeFile};
use tower_http::trace::TraceLayer;

use crate::config::Config;
use crate::state::AppState;

pub fn router(state: AppState) -> Router {
    let mut app = Router::new()
        .route("/healthz", get(|| async { "ok" }))
        .route("/api/events.sub", get(ws::subscribe))
        .route("/api/workspace.export", post(portability::export_route))
        .route("/api/workspace.import", post(portability::import_route).layer(DefaultBodyLimit::max(1024 * 1024 * 1024)))
        .route("/api/{action}", post(api::call))
        .route("/stripe/webhook", post(billing::webhook))
        .route("/internal/tls-allowed", get(domains::tls_allowed))
        .route("/app-config", get(domains::app_config))
        .route("/mcp", post(mcp::handle))
        .route("/assets/{id}", get(assets::download).put(assets::upload))
        .route("/auth/login", get(oidc::login))
        .route("/auth/callback", get(oidc::callback))
        .route("/auth/logout", post(oidc::logout))
        .route("/auth/dev-login", get(oidc::dev_login))
        .route("/auth/setup", post(accounts::setup))
        .route("/auth/password", post(accounts::password))
        .route("/auth/invitation", post(accounts::invitation_info))
        .route("/auth/signup", post(accounts::signup))
        .route("/auth/reset", post(accounts::reset))
        .route("/auth/forgot", post(accounts::forgot))
        .route("/reset/{token}", get(accounts::reset_page))
        .route("/auth/sso/callback", get(sso::callback))
        .route("/auth/sso/{provider}", get(sso::start))
        .route("/invite/{token}", get(oidc::invite))
        .route("/share/{token}", get(oidc::share_link));
    if let Some(dir) = state.config.client_dir.clone() {
        let index = format!("{dir}/index.html");
        app = app.fallback_service(ServeDir::new(dir).fallback(ServeFile::new(index)));
    }
    app.layer(DefaultBodyLimit::max(64 * 1024 * 1024)).layer(TraceLayer::new_for_http()).with_state(state)
}

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    dotenvy::dotenv().ok();
    tracing_subscriber::fmt()
        .with_env_filter(tracing_subscriber::EnvFilter::try_from_default_env().unwrap_or_else(|_| "info".into()))
        .init();
    let mut config = Config::from_env()?;
    let db = sqlx::postgres::PgPoolOptions::new().max_connections(20).connect(&config.database_url).await?;
    sqlx::migrate!("./migrations").run(&db).await?;
    let http = reqwest::Client::new();
    // Zitadel may still be starting: retry setting up the login app.
    for attempt in 1..=30 {
        match zitadel::ensure_app(&db, &http, &mut config).await {
            Ok(()) => break,
            Err(e) if attempt < 30 => {
                tracing::warn!(error = %e, "waiting for Zitadel");
                tokio::time::sleep(std::time::Duration::from_secs(2)).await;
            }
            Err(e) => return Err(e),
        }
    }
    let state = AppState {
        db,
        config: Arc::new(config),
        hub: Arc::new(hub::Hub::default()),
        http,
        limiter: Default::default(),
    };
    match std::env::args().nth(1).as_deref() {
        Some("stripe-setup") => return billing::setup(&state).await,
        Some("migrate") => return Ok(()),
        _ => {}
    }
    let listener = tokio::net::TcpListener::bind(&state.config.bind).await?;
    tracing::info!(bind = %state.config.bind, billing = state.config.billing, auth = state.config.auth.as_str(), "boards-server listening");
    axum::serve(listener, router(state).into_make_service_with_connect_info::<std::net::SocketAddr>()).await?;
    Ok(())
}

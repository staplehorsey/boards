//! boards-server: the open-source backend for Boards. See docs/SERVER.md.

#![recursion_limit = "512"]

mod account_events;
mod account_settings;
mod agent;
mod ai_credits;
mod ai_usage;
mod ai_provider;
mod ai_keys;
mod agent_arrange;
mod agent_layout;
mod agent_mermaid;
mod agent_text;
mod agent_more;
mod agent_sequence;
mod ai;
mod ai_chat;
mod accounts;
mod api;
mod assets;
mod auth;
mod billing;
mod bus;
mod commit;
mod billing_plans;
mod config;
mod connect;
mod diff;
mod doc;
mod domains;
mod emojis;
mod error;
mod favorites;
mod hub;
mod items;
mod links;
mod loads;
mod member_access;
mod presence;
mod mail;
mod mcp;
mod notifications;
mod notify_mail;
mod oauth;
mod offboarding;
mod oidc;
mod pages;
mod people;
mod platform;
mod private_sections;
mod portability;
mod reports;
mod requests;
mod sharing;
mod snapshot;
mod sso;
mod state;
mod storage;
mod task_config;
mod task_export;
mod teams;
mod transit;
mod usage;
mod user_emails;
mod version;
mod visitors;
mod voting;
mod workspace_identity;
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
        .route("/api/task-export.fetch", get(task_export::fetch))
        // Someone not signed in, opening an item anyone may open (visitors.rs).
        .route("/api/account.get-visitor-token", post(visitors::get_visitor_token))
        .route("/api/{action}", post(api::call))
        .route("/app-config", get(domains::app_config))
        .route("/mcp", post(mcp::handle))
        .route("/.well-known/oauth-protected-resource", get(oauth::protected_resource))
        .route("/.well-known/oauth-protected-resource/mcp", get(oauth::protected_resource))
        .route("/.well-known/oauth-authorization-server", get(oauth::authorization_server))
        .route("/oauth/register", post(oauth::register))
        .route("/oauth/token", post(oauth::token))
        .route("/oauth/revoke", post(oauth::revoke))
        .route("/assets/{id}", get(assets::download).put(assets::upload))
        .route("/snapshots/{kind}/{id}/{stag}/{sig}", get(snapshot))
        .route("/auth/login", get(oidc::login))
        .route("/setup", get(|| async { oidc::redirect("/auth/login") }))
        .route("/avatars/{id}", get(account_settings::photo))
        .route("/workspace-avatars/{id}", get(workspace_identity::photo))
        .route("/w/{key}", get(workspace_identity::open))
        .route("/auth/connect", get(connect::start).post(connect::allow))
        .route("/auth/connect/done", get(connect::done))
        .route("/auth/connect/revoke", post(connect::revoke))
        .route("/auth/callback", get(oidc::callback))
        .route("/auth/logout", post(oidc::logout))
        .route("/auth/dev-login", get(oidc::dev_login))
        .route("/auth/dev-mail", get(mail::dev_mail))
        .route("/unsubscribe/{token}", get(notify_mail::unsubscribe_page).post(notify_mail::unsubscribe))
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
        .route("/embed/{id}", get(visitors::embed_link));
    // The platform's parts (config::Mode): billing, custom domains' certificates, the admin page,
    // bug and abuse reports, usage.
    if state.config.platform() {
        app = app
            .route("/stripe/webhook", post(billing::webhook))
            .route("/internal/tls-allowed", get(domains::tls_allowed))
            .route("/admin", get(platform::page))
            .route("/admin/reports/{id}/state", get(reports::download))
            .route("/admin/usage.csv", get(usage::csv))
            .route("/auth/dev-usage", get(usage::dev_flush))
            .route("/reports/{id}/state", axum::routing::put(reports::upload).layer(DefaultBodyLimit::max(17 * 1024 * 1024)));
    } else {
        // Not the client's page either.
        let missing = || async { axum::http::StatusCode::NOT_FOUND };
        app = app.route("/admin", get(missing)).route("/admin/{*rest}", get(missing));
    }
    if let Some(dir) = state.config.client_dir.clone() {
        let index = format!("{dir}/index.html");
        let client = Router::new()
            .fallback_service(ServeDir::new(dir).fallback(ServeFile::new(index)))
            .layer(axum::middleware::from_fn(client_cache));
        app = app.fallback_service(client);
    }
    app.layer(axum::middleware::map_response(version_header))
        .layer(axum::middleware::from_fn(visitors::frame_headers))
        .layer(DefaultBodyLimit::max(64 * 1024 * 1024))
        .layer(cors())
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

/// The standalone web app and the desktop app call this server from another
/// origin, with an API token (docs/DISTRIBUTION.md, "Connecting a local
/// edition"). Any origin may, but never with cookies: without
/// `Access-Control-Allow-Credentials` a browser neither sends the session to
/// a cross-origin call that asks for it nor lets the page read the answer.
fn cors() -> tower_http::cors::CorsLayer {
    use axum::http::{header, Method};
    tower_http::cors::CorsLayer::new()
        .allow_origin(tower_http::cors::Any)
        .allow_methods([Method::GET, Method::POST, Method::PUT, Method::HEAD])
        .allow_headers([header::AUTHORIZATION, header::CONTENT_TYPE, header::ACCEPT])
        .max_age(std::time::Duration::from_secs(3600))
}

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    dotenvy::dotenv().ok();
    // `boards-server healthcheck` (the container's HEALTHCHECK): is the
    // server on BIND answering?
    if std::env::args().nth(1).as_deref() == Some("healthcheck") {
        let bind = std::env::var("BIND").unwrap_or_else(|_| "0.0.0.0:8080".into());
        let port = bind.rsplit(':').next().unwrap_or("8080");
        let ok = reqwest::Client::new()
            .get(format!("http://127.0.0.1:{port}/healthz"))
            .timeout(std::time::Duration::from_secs(4))
            .send()
            .await
            .is_ok_and(|r| r.status().is_success());
        std::process::exit(if ok { 0 } else { 1 });
    }
    tracing_subscriber::fmt()
        .with_env_filter(tracing_subscriber::EnvFilter::try_from_default_env().unwrap_or_else(|_| "info".into()))
        .init();
    let mut config = Config::from_env()?;
    // Who may say where a request came from (per-address limits).
    accounts::configure_client_ip(&config.trusted_proxies, config.dev_auth);
    let db = sqlx::postgres::PgPoolOptions::new().max_connections(config.database_pool_size).connect(&config.database_url).await?;
    sqlx::migrate!("./migrations").run(&db).await?;
    let http = reqwest::Client::new();
    // Zitadel may still be starting: retry setting up the login app.
    for attempt in 1..=30 {
        config.reload_service_token();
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
        loads: Default::default(),
        mail_wake: Default::default(),
    };
    match std::env::args().nth(1).as_deref() {
        Some("stripe-setup") => return billing::setup(&state).await,
        Some("migrate") => return Ok(()),
        _ => {}
    }
    state.loads.set_secret(loads::load_secret(&state.db).await?);
    if state.config.hub_bus {
        let bus = bus::start(state.hub.clone(), state.db.clone()).await?;
        tracing::info!(node = %bus.node, "live updates shared with the other processes (HUB_BUS=postgres)");
        state.hub.set_bus(bus);
        // Rate limits count for all the processes, not each (accounts::Limiter).
        state.limiter.share(state.db.clone());
    }
    if state.config.group_commit {
        state.hub.set_committer(commit::Committer::new(state.db.clone(), &state.hub));
    }
    if let Some(days) = state.config.item_log_retention_days {
        let db = state.db.clone();
        let keep_paid = state.config.billing;
        tokio::spawn(async move {
            loop {
                match items::purge_log(&db, days, keep_paid).await {
                    Ok(0) => {}
                    Ok(n) => tracing::info!(removed = n, days, "forgot old history"),
                    Err(e) => tracing::warn!(error = %e, "purging the history failed"),
                }
                tokio::time::sleep(std::time::Duration::from_secs(3600)).await;
            }
        });
    }
    mail::spawn_worker(state.clone());
    offboarding::spawn_worker(state.clone());
    // Usage and cost accounting is the platform's (config::Mode).
    if state.config.platform() {
        usage::spawn_worker(state.clone());
    }
    visitors::spawn_purge(state.clone());
    // Uploads' storage (storage.rs): the settings are read and the folder or
    // bucket answers before anyone uploads.
    let files = storage::Storage::from_env()?;
    files.check().await.map_err(|e| anyhow::anyhow!("uploads' storage ({}): {e:#}", files.describe()))?;
    tracing::info!(storage = %storage::get().describe(), "uploads' storage");
    let listener = tokio::net::TcpListener::bind(&state.config.bind).await?;
    tracing::info!(bind = %state.config.bind, mode = state.config.mode.as_str(), billing = state.config.billing, auth = state.config.auth.as_str(), "boards-server listening");
    axum::serve(listener, router(state).into_make_service_with_connect_info::<std::net::SocketAddr>())
        .with_graceful_shutdown(shutdown())
        .await?;
    Ok(())
}

/// `GET /snapshots/…`: a first load's snapshot (loads.rs).
async fn snapshot(
    axum::extract::State(st): axum::extract::State<AppState>,
    axum::extract::Path((kind, id, stag, sig)): axum::extract::Path<(String, uuid::Uuid, i64, String)>,
    headers: axum::http::HeaderMap,
) -> error::ApiResult<axum::response::Response> {
    st.loads.serve_snapshot(&st.db, &kind, id, stag, &sig, &headers).await
}

/// Resolves on Ctrl-C or SIGTERM (`docker stop`), to finish open requests
/// and exit cleanly.
async fn shutdown() {
    let ctrl_c = async {
        let _ = tokio::signal::ctrl_c().await;
    };
    #[cfg(unix)]
    let term = async {
        if let Ok(mut s) = tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()) {
            s.recv().await;
        }
    };
    #[cfg(not(unix))]
    let term = std::future::pending::<()>();
    tokio::select! {
        _ = ctrl_c => {}
        _ = term => {}
    }
    tracing::info!("shutting down");
}

/// Every answer says which Boards the server is (`x-boards-version`), so an
/// open app sees when the server was upgraded under it and offers to reload
/// (the original's app.version.state/set-new-version-available).
/// How long a browser may keep a file of the client: for good when its name has a hash
/// of its content (a new build names it anew), else only after asking again (the page,
/// `js/main.js`, the icon index, fonts: a 304 when unchanged). Without a Cache-Control,
/// a browser guesses from Last-Modified and kept the previous build, and an icon index
/// naming icon files a new build had renamed (an empty icon picker), for days.
async fn client_cache(req: axum::extract::Request, next: axum::middleware::Next) -> axum::response::Response {
    let hashed = content_hashed(req.uri().path());
    let mut res = next.run(req).await;
    let value = if hashed { "public, max-age=31536000, immutable" } else { "no-cache" };
    res.headers_mut().insert(axum::http::header::CACHE_CONTROL, axum::http::HeaderValue::from_static(value));
    res
}

/// Whether a file name carries a hash of its content: 8 or more hex digits between a `_`,
/// `-` or `.` and the extension (`bundle.min_606de02d69b065c5.css`, `c24-0_5a2b385ce345aa09.json`,
/// `main.46CA542C4A9D85BA.js`).
fn content_hashed(path: &str) -> bool {
    let name = path.rsplit('/').next().unwrap_or("");
    let Some(dot) = name.rfind('.') else { return false };
    let stem = &name[..dot];
    let hash = stem.rsplit(|c| c == '_' || c == '-' || c == '.').next().unwrap_or("");
    hash.len() >= 8 && hash.len() < stem.len() && hash.chars().all(|c| c.is_ascii_hexdigit())
}

async fn version_header(mut res: axum::response::Response) -> axum::response::Response {
    if let Ok(v) = axum::http::HeaderValue::from_str(version::version()) {
        res.headers_mut().insert("x-boards-version", v);
    }
    res
}

#[cfg(test)]
mod client_cache_tests {
    use super::content_hashed;

    #[test]
    fn hashed_names_only() {
        assert!(content_hashed("/s/css/bundle.min_606de02d69b065c57278f77c2b243cf7.css"));
        assert!(content_hashed("/s/icons/lucide/c24-0_5a2b385ce345aa09.json"));
        assert!(content_hashed("/s/app/main.46CA542C4A9D85BA00107A1EBC1590C7.js"));
        assert!(!content_hashed("/js/main.js"));
        assert!(!content_hashed("/s/icons/lucide/index.json"));
        assert!(!content_hashed("/"));
        assert!(!content_hashed("/sw.js"));
        assert!(!content_hashed("/s/fonts/agrandir-regular.woff2"));
        assert!(!content_hashed("/deadbeefcafe.js"));
    }
}

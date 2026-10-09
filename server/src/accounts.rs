//! Built-in accounts (`AUTH=builtin`, the default without Zitadel): people
//! sign in with an email and a password this server keeps (argon2 hashes),
//! optionally with a second factor (TOTP).
//!
//! - `POST /auth/setup {email, name, password, workspace-name?}`: the first
//!   run, while no one has an account: creates the owner and their workspace
//!   and signs them in.
//! - `POST /auth/password {email, password, code?}`: signs in. After five
//!   wrong passwords in a row an account locks for 15 minutes; each client
//!   address is also limited to 30 attempts per 10 minutes.
//! - `POST /auth/invitation {token}`: what an invitation is for (so the
//!   client can show the sign-up form), and `POST /auth/signup {token, name,
//!   password}` creates the invited account and joins the workspace.
//! - `GET /reset/{token}` (a link from an admin or an email) opens the app's
//!   reset form; `POST /auth/reset {token, password}` sets the new password.
//! - `POST /auth/forgot {email}` emails a reset link (with `SMTP_URL`).
//!
//! Successful sign-ins answer `{user-id, needs-2fa-setup}` and set the
//! session cookie.

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use argon2::password_hash::rand_core::OsRng;
use argon2::password_hash::{PasswordHash, PasswordHasher, PasswordVerifier, SaltString};
use argon2::Argon2;
use axum::extract::{ConnectInfo, FromRequestParts, Path, State};
use axum::http::header::SET_COOKIE;
use axum::http::request::Parts;
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::Json;
use hmac::{Hmac, Mac};
use rand::RngCore;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::{self, hash_secret, new_secret, CurrentUser, SESSION_COOKIE};
use crate::config::AuthMode;
use crate::error::{ApiError, ApiResult};
use crate::oidc::{cookie, redirect, urlencode};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

const MAX_FAILURES: i32 = 5;
const LOCK_MINUTES: i32 = 15;
const MIN_PASSWORD: usize = 8;

// ---- rate limiting

/// Counts attempts per key (a client address, a person…) in a fixed window:
/// in this process's memory, or, with several processes (`HUB_BUS=postgres`,
/// `share`), in Postgres for all of them (`rate_limits`), so that a limit
/// isn't N times higher behind a load balancer.
#[derive(Default)]
pub struct Limiter {
    hits: Mutex<HashMap<String, (Instant, u32)>>,
    db: std::sync::OnceLock<sqlx::PgPool>,
    calls: std::sync::atomic::AtomicU64,
}

impl Limiter {
    /// Counts in Postgres from now on, for every process on the database.
    pub fn share(&self, db: sqlx::PgPool) {
        let _ = self.db.set(db);
    }

    /// Records an attempt; false when `key` made more than `max` in `window`.
    pub async fn allow(&self, key: &str, max: u32, window: Duration) -> bool {
        if let Some(db) = self.db.get() {
            // Now and then, the windows long past go.
            if self.calls.fetch_add(1, std::sync::atomic::Ordering::Relaxed) % 1000 == 0 {
                let _ = sqlx::query("DELETE FROM rate_limits WHERE window_start < now() - interval '1 day'").execute(db).await;
            }
            let hits: Result<i32, sqlx::Error> = sqlx::query_scalar(
                "INSERT INTO rate_limits (key, window_start, hits) VALUES ($1, now(), 1)
                 ON CONFLICT (key) DO UPDATE SET
                   hits = CASE WHEN rate_limits.window_start <= now() - make_interval(secs => $2) THEN 1 ELSE rate_limits.hits + 1 END,
                   window_start = CASE WHEN rate_limits.window_start <= now() - make_interval(secs => $2) THEN now() ELSE rate_limits.window_start END
                 RETURNING hits",
            )
            .bind(key)
            .bind(window.as_secs_f64())
            .fetch_one(db)
            .await;
            match hits {
                Ok(n) => return n as u32 <= max,
                // (The database can't say: this process counts.)
                Err(e) => tracing::warn!(error = %e, "rate limit: counted here"),
            }
        }
        self.allow_here(key, max, window)
    }

    /// `allow` in this process's memory.
    pub fn allow_here(&self, key: &str, max: u32, window: Duration) -> bool {
        let mut hits = self.hits.lock().unwrap();
        let now = Instant::now();
        if hits.len() > 10_000 {
            hits.retain(|_, (start, _)| now.duration_since(*start) < window);
        }
        let entry = hits.entry(key.to_string()).or_insert((now, 0));
        if now.duration_since(entry.0) >= window {
            *entry = (now, 0);
        }
        entry.1 += 1;
        entry.1 <= max
    }
}

/// The caller's address, which per-address limits count: the connection's
/// peer, unless the peer is one of the proxies in `TRUSTED_PROXIES` (e.g.
/// the bundled Caddy); then the nearest address in `X-Forwarded-For` that
/// isn't one of them. A client talking to the server directly can't claim
/// another address. Development servers (`DEV_AUTH=1`) take
/// `x-dev-client-ip`, as tests pretend to be several clients.
pub struct ClientIp(pub String);

/// `TRUSTED_PROXIES` (addresses or networks, `10.0.0.0/8`), and whether development headers count.
struct ClientIpConfig {
    trusted: Vec<(std::net::IpAddr, u8)>,
    dev: bool,
}

static CLIENT_IP: std::sync::OnceLock<ClientIpConfig> = std::sync::OnceLock::new();

/// Sets who may say where a request came from: the proxies `trusted`
/// (comma-separated addresses or networks; empty or `none`: no one).
pub fn configure_client_ip(trusted: &str, dev: bool) {
    let trusted = trusted
        .split(',')
        .map(str::trim)
        .filter(|s| !s.is_empty() && *s != "none")
        .filter_map(|s| {
            let (addr, bits) = s.split_once('/').map(|(a, b)| (a, b.parse::<u8>().ok())).unwrap_or((s, None));
            let ip: std::net::IpAddr = addr.parse().ok()?;
            let max = if ip.is_ipv4() { 32 } else { 128 };
            Some((ip, bits.unwrap_or(max).min(max)))
        })
        .collect();
    let _ = CLIENT_IP.set(ClientIpConfig { trusted, dev });
}

fn within(ip: std::net::IpAddr, net: std::net::IpAddr, bits: u8) -> bool {
    use std::net::IpAddr::{V4, V6};
    let ip = match (ip, net) {
        (V6(v6), V4(_)) => v6.to_ipv4_mapped().map(V4).unwrap_or(ip),
        _ => ip,
    };
    match (ip, net) {
        (V4(a), V4(n)) => bits == 0 || (u32::from(a) ^ u32::from(n)) >> (32 - bits as u32) == 0,
        (V6(a), V6(n)) => bits == 0 || (u128::from(a) ^ u128::from(n)) >> (128 - bits as u32) == 0,
        _ => false,
    }
}

fn client_ip(peer: Option<std::net::IpAddr>, forwarded: Option<&str>, dev_header: Option<&str>) -> String {
    let config = CLIENT_IP.get();
    if let (Some(c), Some(h)) = (config, dev_header) {
        if c.dev && !h.trim().is_empty() {
            return h.trim().to_string();
        }
    }
    let Some(peer) = peer else { return "unknown".into() };
    let trusted = |ip: std::net::IpAddr| config.is_some_and(|c| c.trusted.iter().any(|(n, b)| within(ip, *n, *b)));
    if !trusted(peer) {
        return peer.to_string();
    }
    // Behind trusted proxies: the nearest hop that isn't one of them.
    let hops: Vec<std::net::IpAddr> = forwarded.unwrap_or("").split(',').filter_map(|h| h.trim().parse().ok()).collect();
    hops.iter().rev().find(|h| !trusted(**h)).or(hops.first()).copied().unwrap_or(peer).to_string()
}

impl<S: Send + Sync> FromRequestParts<S> for ClientIp {
    type Rejection = std::convert::Infallible;

    async fn from_request_parts(parts: &mut Parts, _: &S) -> Result<Self, Self::Rejection> {
        let header = |name: &str| parts.headers.get(name).and_then(|v| v.to_str().ok());
        let peer = parts.extensions.get::<ConnectInfo<SocketAddr>>().map(|c| c.0.ip());
        Ok(ClientIp(client_ip(peer, header("x-forwarded-for"), header("x-dev-client-ip"))))
    }
}

async fn limit(st: &AppState, ip: &ClientIp) -> ApiResult<()> {
    if st.limiter.allow(&ip.0, 30, Duration::from_secs(600)).await {
        Ok(())
    } else {
        Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many attempts. Try again in a few minutes.".into()))
    }
}

// ---- passwords

pub async fn hash_password(password: &str) -> ApiResult<String> {
    if password.chars().count() < MIN_PASSWORD {
        return Err(ApiError::Coded(
            StatusCode::BAD_REQUEST,
            "weak-password",
            format!("Use at least {MIN_PASSWORD} characters."),
        ));
    }
    let password = password.to_string();
    tokio::task::spawn_blocking(move || {
        Argon2::default()
            .hash_password(password.as_bytes(), &SaltString::generate(&mut OsRng))
            .map(|h| h.to_string())
            .map_err(|e| ApiError::Internal(anyhow::anyhow!("hashing: {e}")))
    })
    .await
    .map_err(|e| ApiError::Internal(e.into()))?
}

/// Checks `password` against `hash`; with no hash, burns the same time so
/// unknown emails can't be told apart.
pub async fn verify_password(password: &str, hash: Option<String>) -> bool {
    let Some(hash) = hash else {
        let _ = hash_password("not-a-real-password").await;
        return false;
    };
    let password = password.to_string();
    tokio::task::spawn_blocking(move || {
        PasswordHash::new(&hash).map(|h| Argon2::default().verify_password(password.as_bytes(), &h).is_ok()).unwrap_or(false)
    })
    .await
    .unwrap_or(false)
}

// ---- TOTP (RFC 6238: 30-second steps, 6 digits, SHA-1)

const B32: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

pub fn base32(bytes: &[u8]) -> String {
    let mut out = String::new();
    let (mut buf, mut bits) = (0u32, 0);
    for &b in bytes {
        buf = (buf << 8) | b as u32;
        bits += 8;
        while bits >= 5 {
            out.push(B32[((buf >> (bits - 5)) & 31) as usize] as char);
            bits -= 5;
        }
    }
    if bits > 0 {
        out.push(B32[((buf << (5 - bits)) & 31) as usize] as char);
    }
    out
}

pub fn base32_decode(s: &str) -> Option<Vec<u8>> {
    let mut out = vec![];
    let (mut buf, mut bits) = (0u32, 0);
    for c in s.chars().filter(|c| !c.is_whitespace() && *c != '=') {
        let v = B32.iter().position(|&x| x as char == c.to_ascii_uppercase())? as u32;
        buf = (buf << 5) | v;
        bits += 5;
        if bits >= 8 {
            out.push((buf >> (bits - 8)) as u8);
            bits -= 8;
        }
    }
    Some(out)
}

fn hotp(key: &[u8], counter: u64, digits: u32) -> u32 {
    let mut mac = Hmac::<sha1::Sha1>::new_from_slice(key).expect("hmac key");
    mac.update(&counter.to_be_bytes());
    let h = mac.finalize().into_bytes();
    let o = (h[19] & 0xf) as usize;
    let n = u32::from_be_bytes([h[o] & 0x7f, h[o + 1], h[o + 2], h[o + 3]]);
    n % 10u32.pow(digits)
}

/// Whether `code` is right for `secret` (base32) at `now` (unix seconds),
/// allowing one step of clock drift either way.
pub fn totp_ok(secret: &str, code: &str, now: u64) -> bool {
    let Some(key) = base32_decode(secret) else { return false };
    let Ok(code) = code.trim().replace(' ', "").parse::<u32>() else { return false };
    let step = now / 30;
    [step.saturating_sub(1), step, step + 1].iter().any(|&s| hotp(&key, s, 6) == code)
}

pub(crate) fn now_secs() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

// ---- helpers

pub(crate) fn require_builtin(st: &AppState) -> ApiResult<()> {
    if st.config.auth == AuthMode::Builtin {
        Ok(())
    } else {
        Err(ApiError::BadRequest("sign-in is through the identity provider (Zitadel) on this server".into()))
    }
}

fn str_param(p: &Value, key: &str) -> ApiResult<String> {
    p.get(key)
        .and_then(Value::as_str)
        .map(|s| s.to_string())
        .ok_or_else(|| ApiError::BadRequest(format!("{key} is required")))
}

fn normalize_email(email: &str) -> ApiResult<String> {
    let e = email.trim().to_lowercase();
    match e.split_once('@') {
        Some((a, b)) if !a.is_empty() && (b.contains('.') || b == "localhost") && !e.contains(char::is_whitespace) => Ok(e),
        _ => Err(ApiError::BadRequest("that doesn't look like an email address".into())),
    }
}

/// SQL for "the account of email $1": its default email or one of its
/// verified emails (user_emails).
const BY_EMAIL: &str = "(lower(email) = $1 OR user_id = (SELECT e.user_id FROM user_emails e WHERE lower(e.email) = $1 AND e.verified IS NOT NULL))";

/// SQL for "a real account" (not a share placeholder or a dev header user).
const REAL_USER: &str = "idp_subject NOT LIKE 'invited:%' AND idp_subject NOT LIKE 'dev:%'";

pub async fn setup_needed(st: &AppState) -> bool {
    if st.config.auth != AuthMode::Builtin {
        return false;
    }
    let any: Result<bool, _> = sqlx::query_scalar(&format!("SELECT EXISTS (SELECT 1 FROM users WHERE {REAL_USER})"))
        .fetch_one(&st.db)
        .await;
    !any.unwrap_or(true)
}

/// The sign-in rules that apply to `user` from their workspaces: whether
/// password sign-in is allowed (owners always keep it, so they can't lock
/// themselves out) and whether two-factor sign-in is required.
async fn policy_for(st: &AppState, user: Uuid) -> ApiResult<(bool, bool)> {
    let (password, totp): (Option<bool>, Option<bool>) = sqlx::query_as(
        "SELECT bool_and(w.password_sign_in OR m.role = 'owner'), bool_or(w.require_2fa)
         FROM members m JOIN workspaces w USING (workspace_id) WHERE m.user_id = $1 AND w.deleted IS NULL",
    )
    .bind(user)
    .fetch_one(&st.db)
    .await?;
    Ok((password.unwrap_or(true), totp.unwrap_or(false)))
}

/// Starts a session for `user` and answers with the cookie set.
async fn signed_in(st: &AppState, user: Uuid, extra: Value) -> ApiResult<Response> {
    let (_, require_2fa) = policy_for(st, user).await?;
    let totp_enabled: bool = sqlx::query_scalar("SELECT totp_enabled FROM users WHERE user_id = $1").bind(user).fetch_one(&st.db).await?;
    let needs_totp = require_2fa && !totp_enabled;
    let session = auth::start_session_with(&st.db, user, needs_totp).await?;
    let mut body = json!({ "user-id": user, "needs-2fa-setup": needs_totp });
    if let (Some(b), Value::Object(e)) = (body.as_object_mut(), extra) {
        b.extend(e);
    }
    let mut res = Json(body).into_response();
    res.headers_mut().append(SET_COOKIE, cookie(SESSION_COOKIE, &session, 30 * 24 * 3600, st.config.public_url.starts_with("https")));
    Ok(res)
}

async fn create_user(st: &AppState, email: &str, name: &str, password_hash: &str) -> ApiResult<Uuid> {
    let id = Uuid::new_v4();
    sqlx::query("INSERT INTO users (user_id, idp_subject, email, name, password_hash) VALUES ($1, $2, $3, $4, $5)")
        .bind(id)
        .bind(format!("local:{id}"))
        .bind(email)
        .bind(name)
        .bind(password_hash)
        .execute(&st.db)
        .await?;
    crate::sharing::claim_placeholder_shares(&st.db, id, email).await?;
    Ok(id)
}

async fn account_exists(st: &AppState, email: &str) -> ApiResult<bool> {
    Ok(sqlx::query_scalar(&format!("SELECT EXISTS (SELECT 1 FROM users WHERE {BY_EMAIL} AND {REAL_USER})"))
        .bind(email)
        .fetch_one(&st.db)
        .await?)
}

fn display_name(name: Option<&str>, email: &str) -> String {
    name.map(str::trim).filter(|n| !n.is_empty()).map(String::from).unwrap_or_else(|| email.split('@').next().unwrap_or(email).to_string())
}

// ---- routes

/// `POST /auth/setup`: the first account on a fresh server.
pub async fn setup(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Response> {
    require_builtin(&st)?;
    limit(&st, &ip).await?;
    let email = normalize_email(&str_param(&p, "email")?)?;
    let name = display_name(p.get("name").and_then(Value::as_str), &email);
    let hash = hash_password(&str_param(&p, "password")?).await?;
    // One setup at a time; only while there's no account.
    let mut tx = st.db.begin().await?;
    sqlx::query("SELECT pg_advisory_xact_lock(7461001)").execute(&mut *tx).await?;
    let any: bool = sqlx::query_scalar(&format!("SELECT EXISTS (SELECT 1 FROM users WHERE {REAL_USER})")).fetch_one(&mut *tx).await?;
    if any {
        return Err(ApiError::Forbidden("this server is already set up: sign in instead".into()));
    }
    let id = Uuid::new_v4();
    sqlx::query("INSERT INTO users (user_id, idp_subject, email, name, password_hash) VALUES ($1, $2, $3, $4, $5)")
        .bind(id)
        .bind(format!("local:{id}"))
        .bind(&email)
        .bind(&name)
        .bind(&hash)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    let label = p
        .get("workspace-name")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(String::from)
        .unwrap_or_else(|| format!("{name}'s workspace"));
    let w = ws::create(&st.db, id, &label).await?;
    tracing::info!(%email, "set up the owner account");
    signed_in(&st, id, json!({ "workspace-id": w })).await
}

/// `POST /auth/password`.
pub async fn password(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Response> {
    require_builtin(&st)?;
    limit(&st, &ip).await?;
    let email = str_param(&p, "email")?.trim().to_lowercase();
    let password = str_param(&p, "password")?;
    let row: Option<(Uuid, Option<String>, bool, Option<String>, bool)> = sqlx::query_as(&format!(
        "SELECT user_id, password_hash, totp_enabled, totp_secret, coalesce(locked_until > now(), false)
         FROM users WHERE {BY_EMAIL} AND password_hash IS NOT NULL AND {REAL_USER} ORDER BY created LIMIT 1"
    ))
    .bind(&email)
    .fetch_optional(&st.db)
    .await?;
    let bad = || ApiError::Coded(StatusCode::UNAUTHORIZED, "invalid-credentials", "Wrong email or password.".into());
    let Some((user, hash, totp_enabled, totp_secret, locked)) = row else {
        verify_password(&password, None).await;
        return Err(bad());
    };
    if locked {
        return Err(ApiError::Coded(
            StatusCode::TOO_MANY_REQUESTS,
            "locked",
            format!("Too many wrong passwords. Try again in {LOCK_MINUTES} minutes, or ask an admin to reset it."),
        ));
    }
    if !verify_password(&password, hash).await {
        // Five wrong in a row lock the account for a while.
        sqlx::query(
            "UPDATE users SET
               failed_logins = CASE WHEN failed_logins + 1 >= $2 THEN 0 ELSE failed_logins + 1 END,
               locked_until = CASE WHEN failed_logins + 1 >= $2 THEN now() + make_interval(mins => $3) ELSE locked_until END
             WHERE user_id = $1",
        )
        .bind(user)
        .bind(MAX_FAILURES)
        .bind(LOCK_MINUTES)
        .execute(&st.db)
        .await?;
        return Err(bad());
    }
    let (password_allowed, _) = policy_for(&st, user).await?;
    if !password_allowed {
        return Err(ApiError::Coded(
            StatusCode::FORBIDDEN,
            "password-disabled",
            "Your workspace signs in with single sign-on. Use its sign-in button.".into(),
        ));
    }
    if totp_enabled {
        let code = p.get("code").and_then(Value::as_str).unwrap_or("");
        if code.is_empty() {
            return Err(ApiError::Coded(StatusCode::UNAUTHORIZED, "totp-required", "Enter the code from your authenticator app.".into()));
        }
        // A recovery code (account settings) works once in place of the app's code.
        if !totp_ok(totp_secret.as_deref().unwrap_or(""), code, now_secs())
            && !crate::account_settings::use_recovery_code(&st.db, user, code).await?
        {
            return Err(ApiError::Coded(StatusCode::UNAUTHORIZED, "invalid-totp", "That code isn't right. Try the current one.".into()));
        }
    }
    sqlx::query("UPDATE users SET failed_logins = 0, locked_until = NULL WHERE user_id = $1").bind(user).execute(&st.db).await?;
    signed_in(&st, user, json!({})).await
}

struct Invitation {
    workspace_id: Uuid,
    workspace_name: String,
    email: String,
    role: String,
}

async fn invitation(st: &AppState, token: &str) -> ApiResult<Invitation> {
    let row: Option<(Uuid, String, String, String)> = sqlx::query_as(
        "SELECT i.workspace_id, w.name, i.email, i.role FROM invitations i JOIN workspaces w USING (workspace_id)
         WHERE i.token_hash = $1 AND i.accepted IS NULL AND i.revoked IS NULL AND i.created > now() - interval '14 days'
           AND w.deleted IS NULL",
    )
    .bind(hash_secret(token))
    .fetch_optional(&st.db)
    .await?;
    let (workspace_id, workspace_name, email, role) =
        row.ok_or_else(|| ApiError::NotFound("this invitation was used, revoked or has expired".into()))?;
    Ok(Invitation { workspace_id, workspace_name, email, role })
}

/// `POST /auth/invitation {token}`: what the invitation is for.
pub async fn invitation_info(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Json<Value>> {
    limit(&st, &ip).await?;
    let inv = invitation(&st, &str_param(&p, "token")?).await?;
    let exists = account_exists(&st, &inv.email.to_lowercase()).await?;
    Ok(Json(json!({
        "workspace-id": inv.workspace_id, "workspace-name": inv.workspace_name,
        "email": inv.email, "role": inv.role, "account-exists": exists,
        "auth": st.config.auth.as_str(),
    })))
}

/// `POST /auth/signup {token, name, password}`: an invited person's account.
pub async fn signup(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Response> {
    require_builtin(&st)?;
    limit(&st, &ip).await?;
    let token = str_param(&p, "token")?;
    let inv = invitation(&st, &token).await?;
    let email = inv.email.trim().to_lowercase();
    if account_exists(&st, &email).await? {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "account-exists",
            "You already have an account: sign in, then open the invitation link again.".into(),
        ));
    }
    let hash = hash_password(&str_param(&p, "password")?).await?;
    let name = display_name(p.get("name").and_then(Value::as_str), &email);
    let user = create_user(&st, &email, &name, &hash).await?;
    let w = ws::accept_invitation(&st, &token, user).await?;
    crate::account_events::members_changed(&st.hub, w, &[user]);
    signed_in(&st, user, json!({ "workspace-id": w })).await
}

/// Makes a one-time reset link for `user`, valid for `hours`.
pub(crate) async fn reset_link(st: &AppState, user: Uuid, by: Option<Uuid>, hours: i32) -> ApiResult<String> {
    let token = new_secret();
    sqlx::query(
        "INSERT INTO password_resets (token_hash, user_id, created_by, expires) VALUES ($1, $2, $3, now() + make_interval(hours => $4))",
    )
    .bind(hash_secret(&token))
    .bind(user)
    .bind(by)
    .bind(hours)
    .execute(&st.db)
    .await?;
    Ok(format!("{}/reset/{token}", st.config.public_url))
}

/// `GET /reset/{token}`: opens the sign-in page's "choose a new password" form.
pub async fn reset_page(Path(token): Path<String>) -> Response {
    redirect(&format!("/auth/login?reset={}", urlencode(&token)))
}

/// `POST /auth/reset {token, password}`.
pub async fn reset(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Response> {
    require_builtin(&st)?;
    limit(&st, &ip).await?;
    let token = str_param(&p, "token")?;
    let hash = hash_password(&str_param(&p, "password")?).await?;
    let mut tx = st.db.begin().await?;
    let user: Option<Uuid> = sqlx::query_scalar(
        "UPDATE password_resets SET used = now() WHERE token_hash = $1 AND used IS NULL AND expires > now() RETURNING user_id",
    )
    .bind(hash_secret(&token))
    .fetch_optional(&mut *tx)
    .await?;
    let user = user.ok_or_else(|| ApiError::NotFound("this reset link was used or has expired".into()))?;
    sqlx::query("UPDATE users SET password_hash = $2, failed_logins = 0, locked_until = NULL WHERE user_id = $1")
        .bind(user)
        .bind(&hash)
        .execute(&mut *tx)
        .await?;
    // Signed-in sessions elsewhere end with the old password.
    sqlx::query("DELETE FROM sessions WHERE user_id = $1").bind(user).execute(&mut *tx).await?;
    tx.commit().await?;
    signed_in(&st, user, json!({})).await
}

/// `POST /auth/forgot {email}`: emails a reset link, if email is set up.
/// Always answers `{emailed}` (whether email is on), never whether the
/// account exists.
pub async fn forgot(State(st): State<AppState>, ip: ClientIp, Json(p): Json<Value>) -> ApiResult<Json<Value>> {
    require_builtin(&st)?;
    limit(&st, &ip).await?;
    if !crate::mail::on(&st) {
        return Ok(Json(json!({ "emailed": false, "message": "Ask an admin of your workspace for a reset link." })));
    }
    let email = str_param(&p, "email")?.trim().to_lowercase();
    let user: Option<Uuid> = sqlx::query_scalar(&format!(
        "SELECT user_id FROM users WHERE {BY_EMAIL} AND password_hash IS NOT NULL AND {REAL_USER} LIMIT 1"
    ))
    .bind(&email)
    .fetch_optional(&st.db)
    .await?;
    if let Some(u) = user {
        let link = reset_link(&st, u, None, 1).await?;
        let st2 = st.clone();
        tokio::spawn(async move {
            crate::mail::send(
                &st2,
                &email,
                "Reset your Boards password",
                &format!("Choose a new password for Boards:\n\n{link}\n\nThe link works once, for an hour. If you didn't ask for it, ignore this email."),
            )
            .await;
        });
    }
    Ok(Json(json!({ "emailed": true })))
}

// ---- API actions

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "account.change-password"
            | "account.setup-totp"
            | "account.enable-totp"
            | "account.disable-totp"
            | "workspace.reset-member-password"
            | "workspace.reset-member-2fa"
    )
}

/// The member `target` of `w` that `user` may reset: the caller must be an
/// admin there and outrank them, and `target` may not belong to other
/// workspaces (whose admins didn't agree).
async fn resettable(st: &AppState, user: &CurrentUser, p: &Value) -> ApiResult<Uuid> {
    let w: Uuid = serde_json::from_value(p["workspace-id"].clone()).map_err(|e| ApiError::BadRequest(format!("workspace-id: {e}")))?;
    let target: Uuid = serde_json::from_value(p["user-id"].clone()).map_err(|e| ApiError::BadRequest(format!("user-id: {e}")))?;
    let mine = ws::require(&st.db, w, user, Role::Admin).await?;
    let theirs = ws::role(&st.db, w, target).await?.ok_or_else(|| ApiError::NotFound("member".into()))?;
    if target != user.user_id && theirs >= mine {
        return Err(ApiError::Forbidden("you can reset only members below your role".into()));
    }
    let elsewhere: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM members WHERE user_id = $1 AND workspace_id <> $2)")
        .bind(target)
        .bind(w)
        .fetch_one(&st.db)
        .await?;
    if elsewhere && target != user.user_id {
        return Err(ApiError::Forbidden("this person belongs to other workspaces too; they can reset it themselves".into()));
    }
    Ok(target)
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    if user.token_workspace.is_some() {
        return Err(ApiError::Forbidden("API tokens can't change sign-in settings".into()));
    }
    Ok(match action {
        "account.change-password" => {
            require_builtin(st)?;
            let current: Option<String> = sqlx::query_scalar("SELECT password_hash FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if current.is_some() {
                let given = p.get("current-password").and_then(Value::as_str).unwrap_or("");
                if !verify_password(given, current).await {
                    return Err(ApiError::Coded(StatusCode::FORBIDDEN, "invalid-credentials", "Your current password isn't right.".into()));
                }
            }
            let hash = hash_password(&str_param(p, "new-password")?).await?;
            sqlx::query("UPDATE users SET password_hash = $2 WHERE user_id = $1").bind(me).bind(hash).execute(db).await?;
            json!({})
        }
        "account.setup-totp" => {
            require_builtin(st)?;
            let mut key = [0u8; 20];
            rand::thread_rng().fill_bytes(&mut key);
            let secret = base32(&key);
            let email: String = sqlx::query_scalar("UPDATE users SET totp_secret = $2 WHERE user_id = $1 AND NOT totp_enabled RETURNING email")
                .bind(me)
                .bind(&secret)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::BadRequest("two-factor sign-in is already on; turn it off first".into()))?;
            let issuer = url::Url::parse(&st.config.public_url).ok().and_then(|u| u.host_str().map(String::from)).unwrap_or_else(|| "Boards".into());
            let label = urlencode(&format!("Boards ({issuer}):{email}")).replace('+', "%20");
            json!({ "secret": secret,
                    "otpauth-url": format!("otpauth://totp/{label}?secret={secret}&issuer={}&digits=6&period=30", urlencode("Boards")) })
        }
        "account.enable-totp" => {
            require_builtin(st)?;
            let secret: Option<String> = sqlx::query_scalar("SELECT totp_secret FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let secret = secret.ok_or_else(|| ApiError::BadRequest("call account.setup-totp first".into()))?;
            if !totp_ok(&secret, &str_param(p, "code")?, now_secs()) {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-totp", "That code isn't right. Try the current one.".into()));
            }
            sqlx::query("UPDATE users SET totp_enabled = true WHERE user_id = $1").bind(me).execute(db).await?;
            sqlx::query("UPDATE sessions SET needs_totp = false WHERE user_id = $1").bind(me).execute(db).await?;
            json!({ "totp-enabled": true })
        }
        "account.disable-totp" => {
            require_builtin(st)?;
            let secret: Option<String> = sqlx::query_scalar("SELECT totp_secret FROM users WHERE user_id = $1 AND totp_enabled").bind(me).fetch_optional(db).await?.flatten();
            let Some(secret) = secret else { return Ok(json!({ "totp-enabled": false })) };
            if !totp_ok(&secret, &str_param(p, "code")?, now_secs()) {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-totp", "That code isn't right. Try the current one.".into()));
            }
            sqlx::query("UPDATE users SET totp_enabled = false, totp_secret = NULL WHERE user_id = $1").bind(me).execute(db).await?;
            json!({ "totp-enabled": false })
        }
        "workspace.reset-member-password" => {
            require_builtin(st)?;
            let target = resettable(st, user, p).await?;
            let link = reset_link(st, target, Some(me), 72).await?;
            let email: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(target).fetch_one(db).await?;
            let emailed = p.get("email").and_then(Value::as_bool).unwrap_or(true)
                && crate::mail::send(st, &email, "Choose a new Boards password", &format!(
                    "An admin made you a link to choose a new Boards password:\n\n{link}\n\nIt works once, for 3 days."
                )).await;
            json!({ "reset-url": link, "emailed": emailed, "expires-hours": 72 })
        }
        "workspace.reset-member-2fa" => {
            require_builtin(st)?;
            let target = resettable(st, user, p).await?;
            sqlx::query("UPDATE users SET totp_enabled = false, totp_secret = NULL WHERE user_id = $1").bind(target).execute(db).await?;
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

/// Facts about the caller's sign-in for `account.get-user`.
pub async fn security_info(st: &AppState, user: Uuid) -> ApiResult<Value> {
    let (has_password, totp, email): (bool, bool, String) =
        sqlx::query_as("SELECT password_hash IS NOT NULL, totp_enabled, email FROM users WHERE user_id = $1")
            .bind(user)
            .fetch_one(&st.db)
            .await?;
    Ok(json!({
        "has-password": has_password,
        "totp-enabled": totp,
        "platform-admin": st.config.platform() && st.config.platform_admins.contains(&email.to_lowercase()),
        "auth": st.config.auth.as_str(),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn totp_matches_rfc6238() {
        // RFC 6238 test secret "12345678901234567890"; at T=59 the 8-digit
        // code is 94287082, so the 6-digit one is 287082.
        let secret = base32(b"12345678901234567890");
        assert_eq!(secret, "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        assert_eq!(hotp(&base32_decode(&secret).unwrap(), 59 / 30, 8), 94287082);
        assert!(totp_ok(&secret, "287082", 59));
        assert!(totp_ok(&secret, "287 082", 80)); // one step of drift
        assert!(!totp_ok(&secret, "287082", 200));
    }

    #[test]
    fn client_addresses_come_from_trusted_proxies_only() {
        configure_client_ip("127.0.0.1, 10.0.0.0/8", false);
        let ip = |s: &str| Some(s.parse().unwrap());
        // Straight from a client: what it claims doesn't count.
        assert_eq!(client_ip(ip("203.0.113.9"), Some("1.2.3.4"), None), "203.0.113.9");
        // Through the proxy: the nearest hop that isn't a proxy (a client's own claim is further left).
        assert_eq!(client_ip(ip("127.0.0.1"), Some("1.2.3.4, 198.51.100.7, 10.1.2.3"), None), "198.51.100.7");
        assert_eq!(client_ip(ip("::ffff:10.0.0.5"), Some("198.51.100.7"), None), "198.51.100.7");
        assert_eq!(client_ip(ip("127.0.0.1"), None, None), "127.0.0.1");
        // The development header counts only on development servers.
        assert_eq!(client_ip(ip("203.0.113.9"), None, Some("10.9.9.9")), "203.0.113.9");
        assert!(within("10.200.1.1".parse().unwrap(), "10.0.0.0".parse().unwrap(), 8));
        assert!(!within("11.0.0.1".parse().unwrap(), "10.0.0.0".parse().unwrap(), 8));
        assert!(within("::1".parse().unwrap(), "::1".parse().unwrap(), 128));
    }

    #[test]
    fn limiter_counts_per_key() {
        let l = Limiter::default();
        for _ in 0..3 {
            assert!(l.allow_here("a", 3, Duration::from_secs(60)));
        }
        assert!(!l.allow_here("a", 3, Duration::from_secs(60)));
        assert!(l.allow_here("b", 3, Duration::from_secs(60)));
    }

    #[tokio::test]
    async fn hashes_and_verifies_passwords() {
        let h = hash_password("correct horse").await.unwrap();
        assert!(verify_password("correct horse", Some(h.clone())).await);
        assert!(!verify_password("wrong horse", Some(h)).await);
        assert!(!verify_password("anything", None).await);
        assert!(hash_password("short").await.is_err());
    }
}

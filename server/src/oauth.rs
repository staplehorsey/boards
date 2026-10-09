//! OAuth 2.1 sign-in for MCP clients (Claude.ai connectors, Claude Code,
//! Cursor, the MCP inspector…), following the MCP authorization spec: the
//! MCP endpoint is the protected resource and this server is its
//! authorization server.
//!
//! - `POST /mcp` without a valid token answers 401 with `WWW-Authenticate:
//!   Bearer resource_metadata="…/.well-known/oauth-protected-resource/mcp"`.
//! - `GET /.well-known/oauth-protected-resource[/mcp]` (RFC 9728) names the
//!   resource (`<PUBLIC_URL>/mcp`) and this server as its authorization
//!   server; `GET /.well-known/oauth-authorization-server` (RFC 8414) lists
//!   the endpoints below.
//! - `POST /oauth/register` (RFC 7591, dynamic client registration): a
//!   client registers its name and redirect URIs (https, a loopback http
//!   address, or an app's own scheme); public clients by default, or with a
//!   secret (`token_endpoint_auth_method: client_secret_post|basic`).
//! - `GET /oauth?response_type=code&client_id&redirect_uri&code_challenge&
//!   code_challenge_method=S256&state&scope&resource`: the app's consent page
//!   (the original's oauth.views, after signing in). It calls
//!   `oauth.get-client-name` (checks the request, answers the client's name,
//!   where it returns to and what it will be able to do), then
//!   `oauth.approve` or `oauth.deny`, which answer the `redirect-url` to go
//!   back to the client with a code (or `error=access_denied`).
//! - `POST /oauth/token`: `authorization_code` (with the PKCE verifier,
//!   S256 only; a code works once, and a second try revokes what it gave) and
//!   `refresh_token` (refresh tokens rotate). Access tokens last an hour and
//!   are good for the MCP endpoint only; refresh tokens 30 days.
//! - `POST /oauth/revoke` (RFC 7009).
//! - The person's connected apps (the original's installations):
//!   `installations.get` → `{installations: [{installation-id, client-name,
//!   scope, created, last-used}]}` and `installations.remove
//!   {installation-id}`, which ends the app's access at once.
//!
//! An approved app acts as the person in all their workspaces, like the
//! original's MCP connection ("View and create files across your
//! workspaces"). Secrets are random and kept as SHA-256 hashes.

use std::collections::HashMap;
use std::time::Duration;

use axum::extract::State;
use axum::http::{header, HeaderMap, HeaderValue, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::{Form, Json};
use base64::Engine;
use chrono::{DateTime, Utc};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::accounts::ClientIp;
use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

const ACCESS_TTL_SECS: i64 = 3600;
const REFRESH_TTL_DAYS: i64 = 30;
const CODE_TTL_SECS: i64 = 600;
/// What an MCP client may do (the original's scopes, "files" and "members").
const SCOPES: &[&str] = &["files", "members"];

fn base(st: &AppState) -> String {
    st.config.public_url.trim_end_matches('/').to_string()
}

/// The protected resource: the MCP endpoint.
pub fn resource(st: &AppState) -> String {
    format!("{}/mcp", base(st))
}

/// `WWW-Authenticate` for a call to the MCP endpoint without a valid token.
pub fn challenge(st: &AppState) -> HeaderValue {
    HeaderValue::from_str(&format!(
        "Bearer resource_metadata=\"{}/.well-known/oauth-protected-resource/mcp\"",
        base(st)
    ))
    .unwrap()
}

fn no_store(mut res: Response) -> Response {
    res.headers_mut().insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    res
}

/// An OAuth error answer (RFC 6749 §5.2).
fn oauth_error(status: StatusCode, error: &str, description: &str) -> Response {
    no_store((status, Json(json!({ "error": error, "error_description": description }))).into_response())
}

// ---------------------------------------------------------------------------
// Metadata

pub async fn protected_resource(State(st): State<AppState>) -> Response {
    Json(json!({
        "resource": resource(&st),
        "authorization_servers": [base(&st)],
        "scopes_supported": SCOPES,
        "bearer_methods_supported": ["header"],
        "resource_name": "Boards",
    }))
    .into_response()
}

pub async fn authorization_server(State(st): State<AppState>) -> Response {
    let b = base(&st);
    Json(json!({
        "issuer": b,
        "authorization_endpoint": format!("{b}/oauth"),
        "token_endpoint": format!("{b}/oauth/token"),
        "registration_endpoint": format!("{b}/oauth/register"),
        "revocation_endpoint": format!("{b}/oauth/revoke"),
        "response_types_supported": ["code"],
        "response_modes_supported": ["query"],
        "grant_types_supported": ["authorization_code", "refresh_token"],
        "code_challenge_methods_supported": ["S256"],
        "token_endpoint_auth_methods_supported": ["none", "client_secret_post", "client_secret_basic"],
        "revocation_endpoint_auth_methods_supported": ["none", "client_secret_post", "client_secret_basic"],
        "scopes_supported": SCOPES,
        "authorization_response_iss_parameter_supported": true,
    }))
    .into_response()
}

// ---------------------------------------------------------------------------
// Registration

/// Whether `uri` may receive codes: https, http on a loopback address, or a
/// native app's own scheme (`cursor://…`); never one that runs or reads
/// things in the browser, and never with a fragment.
pub fn valid_redirect_uri(uri: &str) -> bool {
    let Ok(u) = url::Url::parse(uri) else { return false };
    if u.fragment().is_some() {
        return false;
    }
    match u.scheme() {
        "https" => u.host_str().is_some(),
        "http" => matches!(u.host_str(), Some("localhost" | "127.0.0.1" | "[::1]")),
        "javascript" | "data" | "file" | "blob" | "about" | "vbscript" | "ftp" | "ws" | "wss" => false,
        // A private-use scheme (RFC 8252 §7.1), e.g. com.example.app:/callback or cursor://…
        s => s.len() >= 3 && s.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '+' | '-')),
    }
}

pub async fn register(State(st): State<AppState>, ip: ClientIp, Json(req): Json<Value>) -> Response {
    if !st.limiter.allow(&format!("oauth-register:{}", ip.0), 20, Duration::from_secs(3600)).await {
        return oauth_error(StatusCode::TOO_MANY_REQUESTS, "slow_down", "Too many registrations from this address.");
    }
    let uris: Vec<String> = req["redirect_uris"].as_array().map(|a| a.iter().filter_map(|v| v.as_str().map(String::from)).collect()).unwrap_or_default();
    if uris.is_empty() || uris.len() > 10 || !uris.iter().all(|u| u.len() <= 2000 && valid_redirect_uri(u)) {
        return oauth_error(StatusCode::BAD_REQUEST, "invalid_redirect_uri", "redirect_uris: one to ten https, loopback http or app-scheme addresses.");
    }
    if let Some(types) = req["grant_types"].as_array() {
        if !types.iter().all(|t| matches!(t.as_str(), Some("authorization_code" | "refresh_token"))) {
            return oauth_error(StatusCode::BAD_REQUEST, "invalid_client_metadata", "grant_types: authorization_code and refresh_token.");
        }
    }
    let method = req["token_endpoint_auth_method"].as_str().unwrap_or("none").to_string();
    if !matches!(method.as_str(), "none" | "client_secret_post" | "client_secret_basic") {
        return oauth_error(StatusCode::BAD_REQUEST, "invalid_client_metadata", "token_endpoint_auth_method: none, client_secret_post or client_secret_basic.");
    }
    let name: String = req["client_name"].as_str().unwrap_or("").trim().chars().take(100).collect();
    let name = if name.is_empty() { "An MCP client".to_string() } else { name };
    let client_id = format!("mcp-{}", Uuid::new_v4().simple());
    let secret = (method != "none").then(new_secret);
    let done = sqlx::query("INSERT INTO oauth_clients (client_id, client_name, redirect_uris, secret_hash) VALUES ($1, $2, $3, $4)")
        .bind(&client_id)
        .bind(&name)
        .bind(json!(uris))
        .bind(secret.as_deref().map(hash_secret))
        .execute(&st.db)
        .await;
    if let Err(e) = done {
        tracing::warn!(error = %e, "registering an OAuth client failed");
        return oauth_error(StatusCode::INTERNAL_SERVER_ERROR, "server_error", "Something went wrong.");
    }
    let mut out = json!({
        "client_id": client_id,
        "client_id_issued_at": Utc::now().timestamp(),
        "client_name": name,
        "redirect_uris": uris,
        "grant_types": ["authorization_code", "refresh_token"],
        "response_types": ["code"],
        "token_endpoint_auth_method": method,
    });
    if let Some(s) = secret {
        out["client_secret"] = json!(s);
        out["client_secret_expires_at"] = json!(0);
    }
    no_store((StatusCode::CREATED, Json(out)).into_response())
}

// ---------------------------------------------------------------------------
// The consent page's actions

/// An authorization request, from the consent page (its query, as is).
struct AuthRequest {
    client_id: String,
    redirect_uri: String,
    response_type: String,
    code_challenge: String,
    code_challenge_method: String,
    scope: Option<String>,
    state: Option<String>,
    resource: Option<String>,
}

fn param(p: &Value, key: &str) -> Option<String> {
    let dashed = key.replace('_', "-");
    p.get(key).or_else(|| p.get(&dashed)).and_then(Value::as_str).map(String::from)
}

impl AuthRequest {
    fn from(p: &Value) -> Self {
        AuthRequest {
            client_id: param(p, "client_id").unwrap_or_default(),
            redirect_uri: param(p, "redirect_uri").unwrap_or_default(),
            response_type: param(p, "response_type").unwrap_or_default(),
            code_challenge: param(p, "code_challenge").unwrap_or_default(),
            code_challenge_method: param(p, "code_challenge_method").unwrap_or_default(),
            scope: param(p, "scope"),
            state: param(p, "state"),
            resource: param(p, "resource"),
        }
    }
}

fn bad(message: &str) -> ApiError {
    ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-request", message.to_string())
}

/// Checks the request; answers the client's name and the scope granted.
/// Nothing is sent back to a redirect URI the client didn't register.
async fn check(st: &AppState, r: &AuthRequest) -> ApiResult<(String, String)> {
    if r.client_id.is_empty() {
        return Err(bad("Expecting client_id query param, but none was found."));
    }
    let row: Option<(String, Value)> = sqlx::query_as("SELECT client_name, redirect_uris FROM oauth_clients WHERE client_id = $1")
        .bind(&r.client_id)
        .fetch_optional(&st.db)
        .await?;
    let Some((name, uris)) = row else { return Err(bad("This app isn't registered here.")) };
    if !uris.as_array().is_some_and(|a| a.iter().any(|u| u.as_str() == Some(r.redirect_uri.as_str()))) {
        return Err(bad("The app asked to return to an address it didn't register."));
    }
    if r.response_type != "code" {
        return Err(bad("Only the authorization code flow (response_type=code) is supported."));
    }
    if r.code_challenge_method != "S256" || !(43..=128).contains(&r.code_challenge.len()) {
        return Err(bad("The app must use PKCE (code_challenge with code_challenge_method=S256)."));
    }
    if let Some(res) = &r.resource {
        if res.trim_end_matches('/') != resource(st) && res.trim_end_matches('/') != base(st) {
            return Err(bad("The app asked for access to another resource."));
        }
    }
    // Unknown scopes are left out; none asked for means all.
    let asked: Vec<&str> = r.scope.as_deref().unwrap_or("").split_whitespace().filter(|s| SCOPES.contains(s)).collect();
    let scope = if asked.is_empty() { SCOPES.join(" ") } else { asked.join(" ") };
    Ok((name, scope))
}

fn with_query(uri: &str, pairs: &[(&str, &str)]) -> String {
    let mut u = url::Url::parse(uri).expect("checked");
    {
        let mut q = u.query_pairs_mut();
        for (k, v) in pairs {
            q.append_pair(k, v);
        }
    }
    u.to_string()
}

pub fn handles(action: &str) -> bool {
    matches!(action, "oauth.get-client-name" | "oauth.approve" | "oauth.deny" | "installations.get" | "installations.remove")
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    // Only a person signed in to the app approves apps (not an API token or another app).
    if user.token_workspace.is_some() {
        return Err(ApiError::Forbidden("sign in to the app to do this".into()));
    }
    let db = &st.db;
    Ok(match action {
        "oauth.get-client-name" => {
            let r = AuthRequest::from(p);
            let (name, scope) = check(st, &r).await?;
            let domain = url::Url::parse(&r.redirect_uri).ok().and_then(|u| u.host_str().map(String::from)).unwrap_or(r.redirect_uri.clone());
            json!({ "client-name": name, "redirect-domain": domain, "granted-scopes": scope.split(' ').collect::<Vec<_>>(),
                    "mcp?": true, "workspace-scoped?": false })
        }
        "oauth.approve" => {
            let r = AuthRequest::from(p);
            let (_, scope) = check(st, &r).await?;
            // One connection per app and person: approving again renews it.
            let grant: Uuid = match sqlx::query_scalar::<_, Uuid>(
                "UPDATE oauth_grants SET scope = $3 WHERE client_id = $1 AND user_id = $2 AND revoked IS NULL RETURNING grant_id",
            )
            .bind(&r.client_id)
            .bind(user.user_id)
            .bind(&scope)
            .fetch_optional(db)
            .await?
            {
                Some(g) => g,
                None => {
                    let g = Uuid::new_v4();
                    sqlx::query("INSERT INTO oauth_grants (grant_id, client_id, user_id, scope) VALUES ($1, $2, $3, $4)")
                        .bind(g)
                        .bind(&r.client_id)
                        .bind(user.user_id)
                        .bind(&scope)
                        .execute(db)
                        .await?;
                    g
                }
            };
            let code = new_secret();
            sqlx::query(
                "INSERT INTO oauth_codes (code_hash, grant_id, redirect_uri, code_challenge, expires) VALUES ($1, $2, $3, $4, now() + make_interval(secs => $5))",
            )
            .bind(hash_secret(&code))
            .bind(grant)
            .bind(&r.redirect_uri)
            .bind(&r.code_challenge)
            .bind(CODE_TTL_SECS as f64)
            .execute(db)
            .await?;
            let issuer = base(st);
            let mut pairs = vec![("code", code.as_str()), ("iss", issuer.as_str())];
            if let Some(s) = &r.state {
                pairs.push(("state", s));
            }
            json!({ "redirect-url": with_query(&r.redirect_uri, &pairs) })
        }
        "oauth.deny" => {
            let r = AuthRequest::from(p);
            check(st, &r).await?;
            let issuer = base(st);
            let mut pairs = vec![("error", "access_denied"), ("iss", issuer.as_str())];
            if let Some(s) = &r.state {
                pairs.push(("state", s));
            }
            json!({ "redirect-url": with_query(&r.redirect_uri, &pairs) })
        }
        "installations.get" => {
            let rows: Vec<(Uuid, String, String, String, DateTime<Utc>, Option<DateTime<Utc>>)> = sqlx::query_as(
                "SELECT g.grant_id, c.client_id, c.client_name, g.scope, g.created, g.last_used FROM oauth_grants g
                 JOIN oauth_clients c USING (client_id) WHERE g.user_id = $1 AND g.revoked IS NULL ORDER BY g.created",
            )
            .bind(user.user_id)
            .fetch_all(db)
            .await?;
            json!({ "installations": rows.into_iter().map(|(id, client, name, scope, created, used)| json!({
                "installation-id": id, "client-id": client, "client-name": name, "scope": scope,
                "created": created, "last-used": used })).collect::<Vec<_>>() })
        }
        "installations.remove" => {
            let id: Uuid = serde_json::from_value(p["installation-id"].clone()).map_err(|e| ApiError::BadRequest(format!("installation-id: {e}")))?;
            let done = sqlx::query("UPDATE oauth_grants SET revoked = now() WHERE grant_id = $1 AND user_id = $2 AND revoked IS NULL")
                .bind(id)
                .bind(user.user_id)
                .execute(db)
                .await?;
            if done.rows_affected() == 0 {
                return Err(ApiError::NotFound("Integration not found - maybe it was already removed".into()));
            }
            sqlx::query("UPDATE oauth_tokens SET revoked = now() WHERE grant_id = $1 AND revoked IS NULL").bind(id).execute(db).await?;
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

// ---------------------------------------------------------------------------
// Tokens

/// The client a token request authenticates as: its id, from the form or
/// HTTP Basic, checked against its secret when it has one.
async fn client_of(st: &AppState, headers: &HeaderMap, form: &HashMap<String, String>) -> Result<String, Response> {
    let invalid = || oauth_error(StatusCode::UNAUTHORIZED, "invalid_client", "Unknown client, or a wrong secret.");
    let basic = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Basic "))
        .and_then(|b| base64::engine::general_purpose::STANDARD.decode(b.trim()).ok())
        .and_then(|b| String::from_utf8(b).ok())
        .and_then(|s| s.split_once(':').map(|(i, p)| (urldecode(i), urldecode(p))));
    let (id, secret) = match basic {
        Some((i, p)) => (i, Some(p)),
        None => (form.get("client_id").cloned().unwrap_or_default(), form.get("client_secret").cloned()),
    };
    let row: Option<Option<String>> = sqlx::query_scalar("SELECT secret_hash FROM oauth_clients WHERE client_id = $1")
        .bind(&id)
        .fetch_optional(&st.db)
        .await
        .map_err(|_| invalid())?;
    match row {
        None => Err(invalid()),
        Some(None) => Ok(id),
        Some(Some(hash)) if secret.as_deref().map(hash_secret).as_deref() == Some(hash.as_str()) => Ok(id),
        Some(Some(_)) => Err(invalid()),
    }
}

fn urldecode(s: &str) -> String {
    url::form_urlencoded::parse(format!("x={s}").as_bytes()).next().map(|(_, v)| v.into_owned()).unwrap_or_default()
}

/// The PKCE check: BASE64URL(SHA256(verifier)) == challenge.
pub fn pkce_ok(verifier: &str, challenge: &str) -> bool {
    (43..=128).contains(&verifier.len())
        && verifier.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '-' | '.' | '_' | '~'))
        && base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes())) == challenge
}

/// New access and refresh tokens for `grant`.
async fn issue(st: &AppState, grant: Uuid, scope: &str) -> Result<Value, sqlx::Error> {
    let access = new_secret();
    let refresh = new_secret();
    let mut tx = st.db.begin().await?;
    for (token, kind, secs) in [(&access, "access", ACCESS_TTL_SECS), (&refresh, "refresh", REFRESH_TTL_DAYS * 86400)] {
        sqlx::query("INSERT INTO oauth_tokens (token_hash, grant_id, kind, expires) VALUES ($1, $2, $3, now() + make_interval(secs => $4))")
            .bind(hash_secret(token))
            .bind(grant)
            .bind(kind)
            .bind(secs as f64)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    Ok(json!({ "access_token": access, "token_type": "Bearer", "expires_in": ACCESS_TTL_SECS,
               "refresh_token": refresh, "scope": scope }))
}

async fn revoke_grant(st: &AppState, grant: Uuid) {
    let _ = sqlx::query("UPDATE oauth_grants SET revoked = now() WHERE grant_id = $1 AND revoked IS NULL").bind(grant).execute(&st.db).await;
    let _ = sqlx::query("UPDATE oauth_tokens SET revoked = now() WHERE grant_id = $1 AND revoked IS NULL").bind(grant).execute(&st.db).await;
}

pub async fn token(State(st): State<AppState>, headers: HeaderMap, Form(form): Form<HashMap<String, String>>) -> Response {
    let client = match client_of(&st, &headers, &form).await {
        Ok(c) => c,
        Err(res) => return res,
    };
    let invalid_grant = |d: &str| oauth_error(StatusCode::BAD_REQUEST, "invalid_grant", d);
    let result: Result<Response, sqlx::Error> = async {
        match form.get("grant_type").map(String::as_str) {
            Some("authorization_code") => {
                let code = form.get("code").cloned().unwrap_or_default();
                let mut tx = st.db.begin().await?;
                let row: Option<(Uuid, String, String, bool, bool, String, String)> = sqlx::query_as(
                    "SELECT o.grant_id, o.redirect_uri, o.code_challenge, o.used IS NOT NULL, (o.expires < now() OR g.revoked IS NOT NULL),
                            g.client_id, g.scope
                     FROM oauth_codes o JOIN oauth_grants g USING (grant_id) WHERE o.code_hash = $1 FOR UPDATE OF o",
                )
                .bind(hash_secret(&code))
                .fetch_optional(&mut *tx)
                .await?;
                // Another client's code is unknown to this one (and stays unused).
                let Some((grant, redirect, challenge, was_used, expired, _, scope)) = row.filter(|r| r.5 == client) else {
                    return Ok(invalid_grant("Unknown authorization code."));
                };
                if was_used {
                    tx.rollback().await?;
                    // A code used twice may have been stolen: what it gave goes too.
                    revoke_grant(&st, grant).await;
                    return Ok(invalid_grant("The authorization code was already used."));
                }
                // The code works once, whatever happens next.
                sqlx::query("UPDATE oauth_codes SET used = now() WHERE code_hash = $1").bind(hash_secret(&code)).execute(&mut *tx).await?;
                tx.commit().await?;
                if expired {
                    return Ok(invalid_grant("The authorization code expired."));
                }
                if form.get("redirect_uri").is_some_and(|r| *r != redirect) {
                    return Ok(invalid_grant("redirect_uri doesn't match the authorization request."));
                }
                if !pkce_ok(form.get("code_verifier").map(String::as_str).unwrap_or(""), &challenge) {
                    return Ok(invalid_grant("The PKCE code_verifier doesn't match."));
                }
                if let Some(res) = form.get("resource") {
                    if res.trim_end_matches('/') != resource(&st) && res.trim_end_matches('/') != base(&st) {
                        return Ok(oauth_error(StatusCode::BAD_REQUEST, "invalid_target", "The token can only be for the MCP endpoint."));
                    }
                }
                Ok(no_store(Json(issue(&st, grant, &scope).await?).into_response()))
            }
            Some("refresh_token") => {
                let token = form.get("refresh_token").cloned().unwrap_or_default();
                // Refresh tokens rotate: the old one is spent.
                let row: Option<(Uuid, String, String)> = sqlx::query_as(
                    "UPDATE oauth_tokens t SET revoked = now() FROM oauth_grants g
                     WHERE t.token_hash = $1 AND t.kind = 'refresh' AND t.revoked IS NULL AND t.expires > now()
                       AND g.grant_id = t.grant_id AND g.revoked IS NULL AND g.client_id = $2
                     RETURNING t.grant_id, g.client_id, g.scope",
                )
                .bind(hash_secret(&token))
                .bind(&client)
                .fetch_optional(&st.db)
                .await?;
                match row {
                    Some((grant, owner, scope)) if owner == client => Ok(no_store(Json(issue(&st, grant, &scope).await?).into_response())),
                    _ => Ok(invalid_grant("The refresh token is unknown, expired, revoked or for another client.")),
                }
            }
            _ => Ok(oauth_error(StatusCode::BAD_REQUEST, "unsupported_grant_type", "authorization_code or refresh_token.")),
        }
    }
    .await;
    result.unwrap_or_else(|e| {
        tracing::warn!(error = %e, "OAuth token request failed");
        oauth_error(StatusCode::INTERNAL_SERVER_ERROR, "server_error", "Something went wrong.")
    })
}

pub async fn revoke(State(st): State<AppState>, headers: HeaderMap, Form(form): Form<HashMap<String, String>>) -> Response {
    let client = match client_of(&st, &headers, &form).await {
        Ok(c) => c,
        Err(res) => return res,
    };
    let token = form.get("token").cloned().unwrap_or_default();
    // Revoking a refresh token ends the whole connection; an access token, itself.
    let row: Option<(Uuid, String)> = sqlx::query_as(
        "UPDATE oauth_tokens t SET revoked = COALESCE(t.revoked, now()) FROM oauth_grants g
         WHERE t.token_hash = $1 AND g.grant_id = t.grant_id AND g.client_id = $2 RETURNING t.grant_id, t.kind",
    )
    .bind(hash_secret(&token))
    .bind(&client)
    .fetch_optional(&st.db)
    .await
    .ok()
    .flatten();
    if let Some((grant, kind)) = row {
        if kind == "refresh" {
            revoke_grant(&st, grant).await;
        }
    }
    no_store(StatusCode::OK.into_response())
}

/// The user behind OAuth access token `token`, for the MCP endpoint only
/// (`path`): none for another path, an expired or revoked token, or a
/// removed connection.
pub async fn bearer(st: &AppState, token: &str, path: &str) -> Result<Option<Uuid>, sqlx::Error> {
    if path != "/mcp" {
        return Ok(None);
    }
    let row: Option<(Uuid, Uuid)> = sqlx::query_as(
        "SELECT g.user_id, g.grant_id FROM oauth_tokens t JOIN oauth_grants g USING (grant_id)
         WHERE t.token_hash = $1 AND t.kind = 'access' AND t.revoked IS NULL AND t.expires > now() AND g.revoked IS NULL",
    )
    .bind(hash_secret(token))
    .fetch_optional(&st.db)
    .await?;
    if let Some((_, grant)) = row {
        let _ = sqlx::query("UPDATE oauth_grants SET last_used = now() WHERE grant_id = $1 AND (last_used IS NULL OR last_used < now() - interval '1 minute')")
            .bind(grant)
            .execute(&st.db)
            .await;
    }
    Ok(row.map(|(u, _)| u))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn redirect_uris() {
        for ok in ["https://claude.ai/api/mcp/auth_callback", "http://localhost:6274/oauth/callback", "http://127.0.0.1:33418/cb", "cursor://anysphere.cursor-retrieval/oauth/callback", "com.example.app:/cb"] {
            assert!(valid_redirect_uri(ok), "{ok}");
        }
        for bad in ["javascript:alert(1)", "data:text/html,x", "http://evil.example/cb", "https://x.example/cb#frag", "file:///etc/passwd", "not a url"] {
            assert!(!valid_redirect_uri(bad), "{bad}");
        }
    }

    #[test]
    fn pkce_s256() {
        // RFC 7636, appendix B.
        let verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        assert!(pkce_ok(verifier, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"));
        assert!(!pkce_ok(verifier, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cm"));
        assert!(!pkce_ok("short", "x"));
    }
}

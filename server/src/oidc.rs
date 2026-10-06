//! Login through Zitadel (or any OpenID Connect provider): authorization
//! code flow with PKCE. The server is the confidential client; the browser
//! only ever holds the session cookie.
//!
//! - `GET /auth/login?next=/path` redirects to the provider.
//! - `GET /auth/callback` finishes the login, starts a session and goes to
//!   `next`. A user's first login gives them a personal workspace.
//! - `POST /auth/logout` ends the session.
//! - `GET /invite/{token}` accepts an invitation (logging in first if needed).

use axum::extract::{Path, Query, State};
use axum::http::header::{LOCATION, SET_COOKIE};
use axum::http::{HeaderMap, HeaderValue, StatusCode};
use axum::response::{IntoResponse, Response};
use base64::Engine;
use serde::Deserialize;
use sha2::{Digest, Sha256};

use crate::auth::{self, hash_secret, new_secret, CurrentUser, SESSION_COOKIE};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces;

const FLOW_COOKIE: &str = "boards_login";

#[derive(Deserialize)]
struct Discovery {
    authorization_endpoint: String,
    token_endpoint: String,
    userinfo_endpoint: String,
    end_session_endpoint: Option<String>,
}

async fn discovery(st: &AppState) -> ApiResult<(Discovery, &crate::config::Zitadel)> {
    let z = st.config.zitadel.as_ref().ok_or_else(|| ApiError::BadRequest("login isn't configured".into()))?;
    let url = format!("{}/.well-known/openid-configuration", z.issuer.trim_end_matches('/'));
    let d = crate::zitadel::request(&st.http, z, reqwest::Method::GET, &url)
        .send()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?
        .json()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    Ok((d, z))
}

pub(crate) fn redirect(to: &str) -> Response {
    (StatusCode::FOUND, [(LOCATION, HeaderValue::from_str(to).unwrap_or(HeaderValue::from_static("/")))]).into_response()
}

pub(crate) fn cookie(name: &str, value: &str, max_age: i64, secure: bool) -> HeaderValue {
    let secure = if secure { "; Secure" } else { "" };
    HeaderValue::from_str(&format!("{name}={value}; Path=/; HttpOnly; SameSite=Lax; Max-Age={max_age}{secure}")).unwrap()
}

pub(crate) fn read_cookie(headers: &HeaderMap, name: &str) -> Option<String> {
    headers
        .get_all(axum::http::header::COOKIE)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .flat_map(|v| v.split(';'))
        .filter_map(|kv| kv.trim().split_once('='))
        .find(|(k, _)| *k == name)
        .map(|(_, v)| v.to_string())
}

/// Only same-site paths are followed after login.
pub(crate) fn safe_next(next: Option<String>) -> String {
    next.filter(|n| n.starts_with('/') && !n.starts_with("//")).unwrap_or_else(|| "/".into())
}

#[derive(Deserialize)]
pub struct LoginQuery {
    next: Option<String>,
    /// Zitadel org to log in to (custom domains pass their workspace's).
    org: Option<String>,
    /// Or the workspace whose organization (and its SSO) to log in with.
    workspace: Option<uuid::Uuid>,
}

pub async fn login(State(st): State<AppState>, Query(q): Query<LoginQuery>) -> ApiResult<Response> {
    // Built-in accounts: the app's own sign-in form.
    if st.config.auth == crate::config::AuthMode::Builtin {
        return Ok(crate::pages::auth());
    }
    let (d, z) = discovery(&st).await?;
    let org = match (q.org.clone(), q.workspace) {
        (Some(o), _) => Some(o),
        (None, Some(w)) => sqlx::query_scalar::<_, Option<String>>("SELECT idp_org_id FROM workspaces WHERE workspace_id = $1")
            .bind(w)
            .fetch_optional(&st.db)
            .await?
            .flatten(),
        _ => None,
    };
    let verifier = new_secret();
    let challenge = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    let state_token = new_secret();
    let mut scope = "openid email profile".to_string();
    if let Some(org) = &org {
        scope.push_str(&format!(" urn:zitadel:iam:org:id:{org}"));
    }
    let mut url = url::Url::parse(&d.authorization_endpoint).map_err(|e| ApiError::Internal(e.into()))?;
    url.query_pairs_mut()
        .append_pair("response_type", "code")
        .append_pair("client_id", &z.client_id)
        .append_pair("redirect_uri", &format!("{}/auth/callback", st.config.public_url))
        .append_pair("scope", &scope)
        .append_pair("state", &state_token)
        .append_pair("code_challenge", &challenge)
        .append_pair("code_challenge_method", "S256");
    // The flow cookie carries state, verifier and where to go after.
    let flow = format!("{state_token}.{verifier}.{}", urlencode(&safe_next(q.next)));
    let mut res = redirect(url.as_str());
    res.headers_mut().append(SET_COOKIE, cookie(FLOW_COOKIE, &flow, 600, st.config.public_url.starts_with("https")));
    Ok(res)
}

pub(crate) fn urlencode(s: &str) -> String {
    url::form_urlencoded::byte_serialize(s.as_bytes()).collect()
}

#[derive(Deserialize)]
pub struct CallbackQuery {
    code: String,
    state: String,
}

#[derive(Deserialize)]
struct TokenResponse {
    access_token: String,
}

#[derive(Deserialize)]
struct UserInfo {
    sub: String,
    email: Option<String>,
    name: Option<String>,
    preferred_username: Option<String>,
}

pub async fn callback(State(st): State<AppState>, headers: HeaderMap, Query(q): Query<CallbackQuery>) -> ApiResult<Response> {
    let flow = read_cookie(&headers, FLOW_COOKIE).ok_or_else(|| ApiError::BadRequest("login expired, try again".into()))?;
    let mut parts = flow.splitn(3, '.');
    let (state_token, verifier, next) = (parts.next().unwrap_or(""), parts.next().unwrap_or(""), parts.next().unwrap_or("%2F"));
    if state_token != q.state {
        return Err(ApiError::BadRequest("login state mismatch".into()));
    }
    let (d, z) = discovery(&st).await?;
    let token: TokenResponse = crate::zitadel::request(&st.http, z, reqwest::Method::POST, &d.token_endpoint)
        .basic_auth(&z.client_id, Some(&z.client_secret))
        .form(&[
            ("grant_type", "authorization_code"),
            ("code", q.code.as_str()),
            ("redirect_uri", &format!("{}/auth/callback", st.config.public_url)),
            ("code_verifier", verifier),
        ])
        .send()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?
        .error_for_status()
        .map_err(|e| ApiError::Internal(e.into()))?
        .json()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    let info: UserInfo = crate::zitadel::request(&st.http, z, reqwest::Method::GET, &d.userinfo_endpoint)
        .bearer_auth(&token.access_token)
        .send()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?
        .error_for_status()
        .map_err(|e| ApiError::Internal(e.into()))?
        .json()
        .await
        .map_err(|e| ApiError::Internal(e.into()))?;
    let email = info.email.clone().unwrap_or_default();
    let name = info.name.or(info.preferred_username).unwrap_or_else(|| email.clone());
    let user = auth::upsert_user(&st.db, &info.sub, &email, &name).await?;
    if !email.is_empty() {
        crate::sharing::claim_placeholder_shares(&st.db, user, &email).await?;
    }
    // A first login gets a personal workspace.
    if workspaces::list_for_user(&st.db, user).await?.is_empty() {
        let label = if name.is_empty() { "My workspace".to_string() } else { format!("{name}'s workspace") };
        let w = workspaces::create(&st.db, user, &label).await?;
        crate::zitadel::create_org(&st, w, &label, &info.sub).await;
    }
    let session = auth::start_session(&st.db, user).await?;
    let next = url::form_urlencoded::parse(format!("n={next}").as_bytes())
        .find(|(k, _)| k == "n")
        .map(|(_, v)| v.into_owned());
    let mut res = redirect(&safe_next(next));
    let secure = st.config.public_url.starts_with("https");
    res.headers_mut().append(SET_COOKIE, cookie(SESSION_COOKIE, &session, 30 * 24 * 3600, secure));
    res.headers_mut().append(SET_COOKIE, cookie(FLOW_COOKIE, "", 0, secure));
    Ok(res)
}

pub async fn logout(State(st): State<AppState>, headers: HeaderMap) -> ApiResult<Response> {
    if let Some(session) = read_cookie(&headers, SESSION_COOKIE) {
        sqlx::query("DELETE FROM sessions WHERE session_hash = $1").bind(hash_secret(&session)).execute(&st.db).await?;
    }
    let to = match discovery(&st).await {
        Ok((d, z)) => d
            .end_session_endpoint
            .map(|e| format!("{e}?client_id={}&post_logout_redirect_uri={}", z.client_id, urlencode(&st.config.public_url)))
            .unwrap_or_else(|| "/".into()),
        Err(_) => "/".into(),
    };
    let mut res = redirect(&to);
    res.headers_mut().append(SET_COOKIE, cookie(SESSION_COOKIE, "", 0, st.config.public_url.starts_with("https")));
    Ok(res)
}

/// `GET /invite/{token}`: joins the workspace, logging in first if needed.
pub async fn invite(State(st): State<AppState>, Path(token): Path<String>, user: Option<CurrentUser>) -> ApiResult<Response> {
    match user {
        Some(u) => {
            let workspace = workspaces::accept_invitation(&st.db, &token, u.user_id).await?;
            crate::account_events::members_changed(&st.hub, workspace, &[u.user_id]);
            Ok(redirect(&format!("/?workspace={workspace}")))
        }
        // Built-in accounts: the sign-in page shows the invitation with a
        // sign-up form (`POST /auth/invitation`, `POST /auth/signup`).
        None if st.config.auth == crate::config::AuthMode::Builtin => Ok(redirect(&format!("/auth/login?invite={}", urlencode(&token)))),
        None => Ok(redirect(&format!("/auth/login?next={}", urlencode(&format!("/invite/{token}"))))),
    }
}

/// `GET /share/{token}`: opens a link share (logging in first if needed).
pub async fn share_link(State(st): State<AppState>, Path(token): Path<String>, user: Option<CurrentUser>) -> ApiResult<Response> {
    let Some(u) = user else {
        return Ok(redirect(&format!("/auth/login?next={}", urlencode(&format!("/share/{token}")))));
    };
    let opened = match crate::sharing::call(&st, &u, "items.open-share-link", &serde_json::json!({ "token": token })).await {
        Ok(opened) => opened,
        // A link with a password: the app asks for it (the password page), then opens the item.
        Err(ApiError::Coded(StatusCode::LOCKED, "password-required", _)) => return Ok(redirect(&format!("/?share={}", urlencode(&token)))),
        Err(e) => return Err(e),
    };
    let item = opened["item-id"].as_str().unwrap_or_default();
    Ok(redirect(&format!("/?item={item}")))
}

#[derive(Deserialize)]
pub struct DevLoginQuery {
    email: String,
    name: Option<String>,
    next: Option<String>,
}

/// `GET /auth/dev-login?email=&name=&next=` (only with `DEV_AUTH=1`): logs in
/// as `email` without the identity provider, for tests and local
/// development. The user is the same one `x-dev-user: email` acts as.
pub async fn dev_login(State(st): State<AppState>, Query(q): Query<DevLoginQuery>) -> ApiResult<Response> {
    if !st.config.dev_auth {
        return Err(ApiError::NotFound("dev-login".into()));
    }
    let name = q.name.clone().unwrap_or_else(|| q.email.clone());
    let user = auth::upsert_user(&st.db, &format!("dev:{}", q.email), &q.email, &name).await?;
    crate::sharing::claim_placeholder_shares(&st.db, user, &q.email).await?;
    if workspaces::list_for_user(&st.db, user).await?.is_empty() {
        workspaces::create(&st.db, user, &format!("{name}'s workspace")).await?;
    }
    let session = auth::start_session(&st.db, user).await?;
    let mut res = redirect(&safe_next(q.next));
    res.headers_mut().append(SET_COOKIE, cookie(SESSION_COOKIE, &session, 30 * 24 * 3600, false));
    Ok(res)
}

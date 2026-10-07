//! Who is calling: a session cookie (browser), a bearer API token (agents,
//! MCP, scripts) or, in development only, an `x-dev-user` header.

use axum::extract::FromRequestParts;
use axum::http::request::Parts;
use rand::RngCore;
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::error::ApiError;
use crate::state::AppState;

pub const SESSION_COOKIE: &str = "boards_session";

#[derive(Clone, Debug)]
pub struct CurrentUser {
    pub user_id: Uuid,
    /// Set when the call came with an API token scoped to one workspace.
    pub token_workspace: Option<Uuid>,
    /// The hash of the session cookie the call came with (none for API
    /// tokens and development headers).
    pub session: Option<String>,
    /// An anonymous visitor of a share link (visitors.rs): no workspace, and
    /// only what links grant visitors.
    pub visitor: bool,
}

/// A fresh random secret (for sessions, tokens and invitations), as hex.
pub fn new_secret() -> String {
    let mut bytes = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut bytes);
    hex::encode(bytes)
}

pub fn hash_secret(secret: &str) -> String {
    hex::encode(Sha256::digest(secret.as_bytes()))
}

pub(crate) fn cookie(parts: &Parts, name: &str) -> Option<String> {
    parts
        .headers
        .get_all(axum::http::header::COOKIE)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .flat_map(|v| v.split(';'))
        .filter_map(|kv| kv.trim().split_once('='))
        .find(|(k, _)| *k == name)
        .map(|(_, v)| v.to_string())
}

/// Finds or creates the user behind identity-provider subject `subject`.
pub async fn upsert_user(db: &sqlx::PgPool, subject: &str, email: &str, name: &str) -> Result<Uuid, ApiError> {
    Ok(sqlx::query_scalar(
        "INSERT INTO users (user_id, idp_subject, email, name) VALUES ($1, $2, $3, $4)
         ON CONFLICT (idp_subject) DO UPDATE SET email = EXCLUDED.email, name = EXCLUDED.name
         RETURNING user_id",
    )
    .bind(Uuid::new_v4())
    .bind(subject)
    .bind(email)
    .bind(name)
    .fetch_one(db)
    .await?)
}

/// The bearer API token of a request: `Authorization: Bearer <token>`, or,
/// for a WebSocket (which a browser can't give headers), the
/// `bearer.<token>` entry of `Sec-WebSocket-Protocol` (the local editions'
/// live sync, docs/DISTRIBUTION.md).
fn bearer_token(parts: &Parts) -> Option<String> {
    if let Some(t) = parts
        .headers
        .get(axum::http::header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
    {
        return Some(t.to_string());
    }
    parts
        .headers
        .get_all(axum::http::header::SEC_WEBSOCKET_PROTOCOL)
        .iter()
        .filter_map(|v| v.to_str().ok())
        .flat_map(|v| v.split(','))
        .find_map(|p| p.trim().strip_prefix("bearer.").map(str::to_string))
}

impl FromRequestParts<AppState> for CurrentUser {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        // Bearer API token.
        if let Some(token) = bearer_token(parts) {
            let row: Option<(Uuid, Option<Uuid>)> = sqlx::query_as(
                "UPDATE api_tokens SET last_used = now()
                 WHERE token_hash = $1 AND revoked IS NULL RETURNING user_id, workspace_id",
            )
            .bind(hash_secret(&token))
            .fetch_optional(&state.db)
            .await?;
            if let Some((user_id, token_workspace)) = row {
                return Ok(CurrentUser { user_id, token_workspace, visitor: false, session: None });
            }
            // An OAuth access token (oauth.rs), for the MCP endpoint only.
            let user_id = crate::oauth::bearer(state, &token, parts.uri.path()).await?.ok_or(ApiError::Unauthorized)?;
            return Ok(CurrentUser { user_id, token_workspace: None, visitor: false, session: None });
        }
        // Session cookie.
        if let Some(session) = cookie(parts, SESSION_COOKIE) {
            let session = hash_secret(&session);
            let row: Option<(Uuid, bool, bool)> = sqlx::query_as(
                "SELECT s.user_id, s.needs_totp, u.visitor FROM sessions s JOIN users u USING (user_id) WHERE s.session_hash = $1 AND s.expires > now()",
            )
            .bind(&session)
            .fetch_optional(&state.db)
            .await?;
            if let Some((user_id, needs_totp, visitor)) = row {
                // A workspace requires two-factor sign-in and this account
                // hasn't set it up: only that is allowed until it is.
                const ALLOWED: &[&str] = &["/api/account.get-user", "/api/account.setup-totp", "/api/account.enable-totp",
                    "/api/account.list-mfas", "/api/account.add-mfa", "/api/account.verify-mfa", "/auth/logout"];
                if needs_totp && !ALLOWED.contains(&parts.uri.path()) {
                    return Err(ApiError::Coded(
                        axum::http::StatusCode::FORBIDDEN,
                        "totp-setup-required",
                        "Your workspace requires two-factor sign-in: set it up first.".into(),
                    ));
                }
                return Ok(CurrentUser { user_id, token_workspace: None, visitor, session: Some(session) });
            }
        }
        // An anonymous visitor's session (a share link opened without signing in).
        if let Some(session) = cookie(parts, crate::visitors::VISITOR_COOKIE) {
            let row: Option<Uuid> = sqlx::query_scalar(
                "SELECT s.user_id FROM sessions s JOIN users u USING (user_id) WHERE s.session_hash = $1 AND s.expires > now() AND u.visitor",
            )
            .bind(hash_secret(&session))
            .fetch_optional(&state.db)
            .await?;
            if let Some(user_id) = row {
                return Ok(CurrentUser { user_id, token_workspace: None, visitor: true, session: None });
            }
        }
        // Development: x-dev-user: email.
        if state.config.dev_auth {
            if let Some(email) = parts.headers.get("x-dev-user").and_then(|v| v.to_str().ok()) {
                let user_id = upsert_user(&state.db, &format!("dev:{email}"), email, email).await?;
                return Ok(CurrentUser { user_id, token_workspace: None, visitor: false, session: None });
            }
        }
        Err(ApiError::Unauthorized)
    }
}

/// Starts a session for `user`: returns the cookie value to set.
pub async fn start_session(db: &sqlx::PgPool, user: Uuid) -> Result<String, ApiError> {
    start_session_with(db, user, false).await
}

/// A session signed in through single sign-on: it lasts as long as the
/// shortest SSO session timeout of the user's workspaces (settings
/// saml.custom-timeout-secs), else 30 days; `renew` is where to sign in again.
pub async fn start_sso_session(db: &sqlx::PgPool, user: Uuid, renew: &str) -> Result<String, ApiError> {
    let secret = new_secret();
    sqlx::query(
        "INSERT INTO sessions (session_hash, user_id, expires, sso_renew)
         SELECT $1, $2, now() + make_interval(secs => COALESCE(
             (SELECT min((w.settings->'saml'->>'custom-timeout-secs')::double precision)
              FROM members m JOIN workspaces w USING (workspace_id)
              WHERE m.user_id = $2 AND w.deleted IS NULL AND w.settings->'saml' ? 'custom-timeout-secs'),
             30 * 24 * 3600)), $3",
    )
    .bind(hash_secret(&secret))
    .bind(user)
    .bind(renew)
    .execute(db)
    .await?;
    Ok(secret)
}

/// A session that, with `needs_totp`, may only set up two-factor sign-in.
pub async fn start_session_with(db: &sqlx::PgPool, user: Uuid, needs_totp: bool) -> Result<String, ApiError> {
    let secret = new_secret();
    sqlx::query("INSERT INTO sessions (session_hash, user_id, expires, needs_totp) VALUES ($1, $2, now() + interval '30 days', $3)")
        .bind(hash_secret(&secret))
        .bind(user)
        .bind(needs_totp)
        .execute(db)
        .await?;
    Ok(secret)
}

impl axum::extract::OptionalFromRequestParts<AppState> for CurrentUser {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Option<Self>, Self::Rejection> {
        match <CurrentUser as FromRequestParts<AppState>>::from_request_parts(parts, state).await {
            Ok(u) => Ok(Some(u)),
            Err(ApiError::Unauthorized) => Ok(None),
            Err(e) => Err(e),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::bearer_token;

    fn parts(name: &str, value: &str) -> axum::http::request::Parts {
        axum::http::Request::builder().header(name, value).body(()).unwrap().into_parts().0
    }

    #[test]
    fn bearer_from_the_header_or_the_websocket_protocol() {
        assert_eq!(bearer_token(&parts("authorization", "Bearer bds_1")).as_deref(), Some("bds_1"));
        assert_eq!(bearer_token(&parts("sec-websocket-protocol", "boards, bearer.bds_2")).as_deref(), Some("bds_2"));
        assert_eq!(bearer_token(&parts("sec-websocket-protocol", "boards")), None);
        assert_eq!(bearer_token(&parts("cookie", "boards_session=x")), None);
    }
}

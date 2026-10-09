//! Anonymous visitors: someone who opens a board or folder with public
//! access without signing in. The original lets "anyone with a link" see a
//! file without an account (app.state.visitor, `account.get-visitor-token`;
//! "Anonymous viewer" in the list of viewers), and lets them comment (and
//! edit, where the public access edits) only when "Allow anonymous comments"
//! is on (`:allow-visitor-updates`).
//!
//! - `POST /api/account.get-visitor-token {item-id}` without a session makes a
//!   visitor, but only for an item that anyone may open (its public access,
//!   sharing.rs): a `users` row with `visitor` set and a session in the
//!   `boards_visitor` cookie (`SameSite=None; Secure; Partitioned` over
//!   HTTPS, so it also works in an embed on another site). The app asks for
//!   it when someone not signed in opens a board's address.
//!   `GET /embed/{id}` (the "Embed…" code; a uuid or the short id of the
//!   item's URL) does the same and opens the app in embed mode. At most 30
//!   visitors are made per address an hour.
//! - What a visitor may do is enforced here and in sharing.rs:
//!   - a visitor is never a member of a workspace and has no shares; only
//!     public access reaches them, as a viewer unless it allows visitor
//!     updates;
//!   - the API answers a visitor only the actions in `ACTIONS` (reading what
//!     they may open, commenting and editing through the live socket as the
//!     public access allows); everything else is 403 `sign-in-required`;
//!   - MCP, invitations and API tokens are for accounts only.
//! - Visitors are forgotten 30 days after their session ends.

use axum::extract::{Path, Query, State};
use axum::Json;
use axum::http::header::SET_COOKIE;
use axum::http::{HeaderValue, StatusCode};
use axum::response::{IntoResponse, Response};
use std::collections::HashMap;
use std::time::Duration;
use uuid::Uuid;

use crate::accounts::ClientIp;
use crate::auth::{self, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::oidc::{redirect, urlencode};
use crate::state::AppState;

pub const VISITOR_COOKIE: &str = "boards_visitor";

/// The service actions a visitor may call.
pub const ACTIONS: &[&str] = &[
    "account.get-user",
    "account.update-user-data",
    "account.get-avatar",
    "items.open-public",
    "items.sync-shared",
    "items.list-shared-with-me",
    "guests.leave-item",
    "attachment.download",
    "items.comments.recipients",
    "items.list-mention-suggestions",
    "voting.get",
];

/// Fails unless `user` may call `action`: accounts may call anything, visitors
/// only `ACTIONS`.
pub fn check_action(user: &CurrentUser, action: &str) -> ApiResult<()> {
    if user.visitor && !ACTIONS.contains(&action) {
        return Err(ApiError::Coded(StatusCode::FORBIDDEN, "sign-in-required", "Sign in to do this.".into()));
    }
    Ok(())
}

/// Fails for a visitor (routes for accounts only).
pub fn require_account(user: &CurrentUser) -> ApiResult<()> {
    if user.visitor {
        return Err(ApiError::Coded(StatusCode::FORBIDDEN, "sign-in-required", "Sign in to do this.".into()));
    }
    Ok(())
}

fn visitor_cookie(st: &AppState, value: &str, max_age: i64) -> HeaderValue {
    let attrs = if st.config.public_url.starts_with("https") { "SameSite=None; Secure; Partitioned" } else { "SameSite=Lax" };
    HeaderValue::from_str(&format!("{VISITOR_COOKIE}={value}; Path=/; HttpOnly; Max-Age={max_age}; {attrs}")).unwrap()
}

/// Makes a visitor and their session; answers the user and the cookie value.
async fn new_visitor(st: &AppState, ip: &ClientIp) -> ApiResult<(CurrentUser, String)> {
    if !st.limiter.allow(&format!("visitor:{}", ip.0), 30, Duration::from_secs(3600)).await {
        return Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many visits. Try again later.".into()));
    }
    let id = Uuid::new_v4();
    sqlx::query("INSERT INTO users (user_id, idp_subject, email, name, visitor) VALUES ($1, $2, '', '', true)")
        .bind(id)
        .bind(format!("visitor:{id}"))
        .execute(&st.db)
        .await?;
    let session = auth::start_session(&st.db, id).await?;
    Ok((CurrentUser { user_id: id, token_workspace: None, visitor: true, session: None }, session))
}

/// The item of an id in a URL: a uuid, or the short id (base58 of its 16
/// bytes) its labeled URL ends with.
pub fn item_id_of(s: &str) -> Option<Uuid> {
    if let Ok(id) = Uuid::parse_str(s) {
        return Some(id);
    }
    const ALPHABET: &[u8] = b"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    let short = s.rsplit('-').next()?.split('@').next()?;
    if short.is_empty() || short.len() > 24 {
        return None;
    }
    let mut n: u128 = 0;
    for c in short.bytes() {
        let d = ALPHABET.iter().position(|a| *a == c)? as u128;
        n = n.checked_mul(58)?.checked_add(d)?;
    }
    Some(Uuid::from_u128(n))
}

#[derive(serde::Deserialize, Default)]
pub struct VisitorParams {
    #[serde(default)]
    params: serde_json::Value,
}

/// `POST /api/account.get-visitor-token {item-id}`: a session for someone not
/// signed in, to open an item anyone may open. Signed in already, it says so.
/// Original: account.get-visitor-token.
pub async fn get_visitor_token(
    State(st): State<AppState>,
    user: Option<CurrentUser>,
    ip: ClientIp,
    body: Option<Json<VisitorParams>>,
) -> ApiResult<Response> {
    if let Some(u) = user {
        return Ok(Json(serde_json::json!({ "visitor?": u.visitor })).into_response());
    }
    let p = body.map(|b| b.0.params).unwrap_or_default();
    let item = p["item-id"].as_str().and_then(item_id_of).ok_or_else(|| ApiError::BadRequest("item-id".into()))?;
    if !crate::sharing::anyone_may_open(&st.db, item).await? {
        return Err(ApiError::NotFound("this isn't shared".into()));
    }
    let (_, session) = new_visitor(&st, &ip).await?;
    let mut res = Json(serde_json::json!({ "visitor?": true, "item-id": item })).into_response();
    res.headers_mut().append(SET_COOKIE, visitor_cookie(&st, &session, 30 * 24 * 3600));
    Ok(res)
}

/// `GET /embed/{id}?…`: the "Embed…" code of an item anyone may open (or the
/// signed-in caller may): the app in embed mode, keeping the color mode,
/// presentation and viewport, as a visitor for someone not signed in.
pub async fn embed_link(
    State(st): State<AppState>,
    Path(id): Path<String>,
    Query(q): Query<HashMap<String, String>>,
    user: Option<CurrentUser>,
    ip: ClientIp,
) -> ApiResult<Response> {
    let item = item_id_of(&id).ok_or_else(|| ApiError::NotFound("item".into()))?;
    let cookie = match user {
        Some(_) => None,
        None => {
            // An item nobody may open makes no visitor.
            if !crate::sharing::anyone_may_open(&st.db, item).await? {
                return Err(ApiError::NotFound("this isn't shared".into()));
            }
            Some(new_visitor(&st, &ip).await?.1)
        }
    };
    let mut to = format!("/?item={item}&embed=1");
    for key in ["color-mode", "presentation", "vw"] {
        if let Some(v) = q.get(key) {
            to.push_str(&format!("&{key}={}", urlencode(v)));
        }
    }
    let mut res = redirect(&to);
    if let Some(session) = cookie {
        res.headers_mut().append(SET_COOKIE, visitor_cookie(&st, &session, 30 * 24 * 3600));
    }
    Ok(res)
}

/// Who may show the app's pages in a frame: any site for an embed
/// (`?embed=1`, the Embed… code), only the app itself otherwise
/// (clickjacking). Pages that already say (the sign-in pages) keep theirs.
pub async fn frame_headers(req: axum::extract::Request, next: axum::middleware::Next) -> Response {
    let embed = req.uri().query().is_some_and(|q| q.split('&').any(|kv| kv == "embed=1"));
    let mut res = next.run(req).await;
    let html = res
        .headers()
        .get(axum::http::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .is_some_and(|t| t.starts_with("text/html"));
    let h = res.headers_mut();
    if html && !h.contains_key(axum::http::header::X_FRAME_OPTIONS) && !h.contains_key(axum::http::header::CONTENT_SECURITY_POLICY) {
        let policy = if embed { "frame-ancestors *" } else { "frame-ancestors 'self'" };
        h.insert(axum::http::header::CONTENT_SECURITY_POLICY, HeaderValue::from_static(policy));
    }
    res
}

/// Forgets visitors whose last session ended 30 days ago (hourly).
pub fn spawn_purge(st: AppState) {
    tokio::spawn(async move {
        loop {
            let done = sqlx::query(
                "DELETE FROM users u WHERE u.visitor AND u.created < now() - interval '30 days'
                 AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.user_id = u.user_id AND s.expires > now() - interval '30 days')",
            )
            .execute(&st.db)
            .await;
            match done {
                Ok(r) if r.rows_affected() > 0 => tracing::info!(removed = r.rows_affected(), "forgot old visitors"),
                Ok(_) => {}
                Err(e) => tracing::warn!(error = %e, "forgetting old visitors failed"),
            }
            tokio::time::sleep(Duration::from_secs(3600)).await;
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn item_ids_from_urls() {
        let id = Uuid::parse_str("6f9b2c1e-3a4d-4e5f-8a9b-0c1d2e3f4a5b").unwrap();
        assert_eq!(item_id_of(&id.to_string()), Some(id));
        assert_eq!(item_id_of(&format!("My-board-{}", crate::agent::short_id(id))), Some(id));
        assert_eq!(item_id_of(&format!("{}@abc", crate::agent::short_id(id))), Some(id));
        assert_eq!(item_id_of("not an id!"), None);
    }

    #[test]
    fn visitors_may_only_call_their_actions() {
        let visitor = CurrentUser { user_id: Uuid::nil(), token_workspace: None, visitor: true, session: None };
        let account = CurrentUser { visitor: false, ..visitor.clone() };
        assert!(check_action(&visitor, "items.sync-shared").is_ok());
        assert!(check_action(&visitor, "items.open-public").is_ok());
        assert!(check_action(&visitor, "items.set-public-access").is_err());
        for action in ["items.share", "workspace.create", "workspace.accept-invitation", "api-token.create", "assets.presign", "items.request-access"] {
            assert!(check_action(&visitor, action).is_err(), "{action}");
            assert!(check_action(&account, action).is_ok());
        }
    }
}

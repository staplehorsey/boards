//! Anonymous visitors: someone who opens a share link without signing in.
//! The original lets "anyone with a link" see a file without an account
//! (app.state.visitor, `get-visitor-token`; "Anonymous viewer" in the list of
//! viewers), and lets them comment (and edit, on a link that can edit) only
//! when "Allow anonymous comments" is on (`:allow-visitor-updates`).
//!
//! - `GET /share/{token}` without a session makes a visitor: a `users` row
//!   with `visitor` set and a session in the `boards_visitor` cookie
//!   (`SameSite=None; Secure; Partitioned` over HTTPS, so it also works in an
//!   embed on another site), then opens the link like for anyone else.
//!   `GET /embed/{token}` does the same for the "Embed…" code, opening the
//!   app in embed mode. At most 30 visitors are made per address an hour.
//! - What a visitor may do is enforced here and in sharing.rs:
//!   - a visitor is never a member of a workspace, and only link shares
//!     reach them (`shared_role`), as viewers unless the link allows
//!     anonymous visitors more;
//!   - the API answers a visitor only the actions in `ACTIONS` (reading what
//!     was shared, opening links, commenting and editing through the live
//!     socket as the link allows); everything else is 403 `sign-in-required`;
//!   - MCP, invitations and API tokens are for accounts only.
//! - Visitors are forgotten 30 days after their session ends.

use axum::extract::{Path, Query, State};
use axum::http::header::SET_COOKIE;
use axum::http::{HeaderValue, StatusCode};
use axum::response::Response;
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
    "items.open-share-link",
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
    if !st.limiter.allow(&format!("visitor:{}", ip.0), 30, Duration::from_secs(3600)) {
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

/// `GET /share/{token}` and `GET /embed/{token}?…`: opens a link share,
/// signed in or as a visitor. A link with a password goes to the app's
/// password page (`/?share=`); otherwise the item opens (`/?item=`). An embed
/// keeps its query (the color mode, presentation, the viewport) and adds
/// `embed=1`.
async fn open(st: AppState, token: String, user: Option<CurrentUser>, ip: ClientIp, embed: Option<HashMap<String, String>>) -> ApiResult<Response> {
    let (user, cookie) = match user {
        Some(u) => (u, None),
        None => {
            // An unknown link makes no visitor.
            let known: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM shares WHERE link_hash = $1)")
                .bind(auth::hash_secret(&token))
                .fetch_one(&st.db)
                .await?;
            if !known {
                return Err(ApiError::NotFound("this link no longer works".into()));
            }
            let (u, session) = new_visitor(&st, &ip).await?;
            (u, Some(session))
        }
    };
    let mut query = String::new();
    if let Some(q) = &embed {
        query.push_str("&embed=1");
        for key in ["color-mode", "presentation", "vw"] {
            if let Some(v) = q.get(key) {
                query.push_str(&format!("&{key}={}", urlencode(v)));
            }
        }
    }
    let to = match crate::sharing::call(&st, &user, "items.open-share-link", &serde_json::json!({ "token": token })).await {
        Ok(opened) => format!("/?item={}{query}", opened["item-id"].as_str().unwrap_or_default()),
        // A link with a password: the app asks for it, then opens the item.
        Err(ApiError::Coded(StatusCode::LOCKED, "password-required", _)) => format!("/?share={}{query}", urlencode(&token)),
        Err(e) => return Err(e),
    };
    let mut res = redirect(&to);
    if let Some(session) = cookie {
        res.headers_mut().append(SET_COOKIE, visitor_cookie(&st, &session, 30 * 24 * 3600));
    }
    Ok(res)
}

pub async fn share_link(State(st): State<AppState>, Path(token): Path<String>, user: Option<CurrentUser>, ip: ClientIp) -> ApiResult<Response> {
    open(st, token, user, ip, None).await
}

pub async fn embed_link(
    State(st): State<AppState>,
    Path(token): Path<String>,
    Query(q): Query<HashMap<String, String>>,
    user: Option<CurrentUser>,
    ip: ClientIp,
) -> ApiResult<Response> {
    open(st, token, user, ip, Some(q)).await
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
    fn visitors_may_only_call_their_actions() {
        let visitor = CurrentUser { user_id: Uuid::nil(), token_workspace: None, visitor: true, session: None };
        let account = CurrentUser { visitor: false, ..visitor.clone() };
        assert!(check_action(&visitor, "items.sync-shared").is_ok());
        for action in ["items.share", "workspace.create", "workspace.accept-invitation", "api-token.create", "assets.presign", "items.request-access"] {
            assert!(check_action(&visitor, action).is_err(), "{action}");
            assert!(check_action(&account, action).is_ok());
        }
    }
}

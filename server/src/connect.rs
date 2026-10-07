//! Connecting a local edition (the standalone web app, the desktop app) to
//! this server: docs/DISTRIBUTION.md, "Connecting a local edition".
//!
//! - `GET /auth/connect?origin=…&state=…&client=…`: sends the signed-out to
//!   sign in first, then asks "Allow Boards at <origin> to use your account?".
//! - `POST /auth/connect` (that page's form): creates an API token for the
//!   account, named after the client and its origin (listed and revoked with
//!   the other tokens), and redirects to `/auth/connect/done#…`.
//! - `GET /auth/connect/done`: hands the token to the page that opened the
//!   window (`postMessage` to exactly the origin the person allowed). The
//!   desktop app's main process reads the same URL itself.
//!
//! The token travels in the URL's fragment, which never reaches a server.
//! With it the client calls `/api/*` cross-origin (the CORS layer in
//! main.rs allows any origin, without cookies).

use axum::extract::{Form, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{Html, IntoResponse, Response};
use serde::Deserialize;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// The client's own origin: `https://host[:port]`, `http://localhost…`
/// style, or the desktop app's `boards://app`. Anything else is refused.
pub fn valid_origin(origin: &str) -> bool {
    if origin == "boards://app" {
        return true;
    }
    let Ok(url) = url::Url::parse(origin) else { return false };
    matches!(url.scheme(), "http" | "https")
        && url.host_str().is_some_and(|h| !h.is_empty())
        && url.path() == "/"
        && url.query().is_none()
        && url.fragment().is_none()
        && !origin.ends_with('/')
        && url.username().is_empty()
}

fn clean_client(client: Option<String>) -> String {
    let c: String = client
        .unwrap_or_default()
        .chars()
        .filter(|c| c.is_alphanumeric() || " .-_()".contains(*c))
        .take(40)
        .collect();
    if c.trim().is_empty() { "Boards".into() } else { c.trim().to_string() }
}

fn clean_state(state: Option<String>) -> ApiResult<String> {
    let s = state.unwrap_or_default();
    if s.is_empty() || s.len() > 128 || !s.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_') {
        return Err(ApiError::BadRequest("state".into()));
    }
    Ok(s)
}

fn esc(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;").replace('\'', "&#39;")
}

fn page(status: StatusCode, body: String) -> Response {
    (
        status,
        [(header::CACHE_CONTROL, "no-store"), (header::X_FRAME_OPTIONS, "DENY")],
        Html(format!(
            "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\
             <title>Connect to Boards</title><style>{CSS}</style></head><body><main>{body}</main></body></html>"
        )),
    )
        .into_response()
}

const CSS: &str = "body{font:15px/1.5 system-ui,sans-serif;background:#f4f5f7;color:#1b2129;margin:0;display:flex;min-height:100vh;align-items:center;justify-content:center}\
main{background:#fff;border-radius:12px;box-shadow:0 2px 12px #0002;padding:28px 32px;max-width:420px;margin:16px}\
h1{font-size:20px;margin:0 0 12px}code{background:#eef0f3;border-radius:4px;padding:1px 5px;word-break:break-all}\
.row{display:flex;gap:8px;justify-content:flex-end;margin-top:20px}\
button{font:inherit;border-radius:8px;padding:8px 16px;border:1px solid #c9ced6;background:#fff;cursor:pointer}\
button.primary{background:#2f6fed;border-color:#2f6fed;color:#fff}.muted{color:#5c6672;font-size:13px}\
@media (prefers-color-scheme:dark){body{background:#14181d;color:#e6e9ee}main{background:#1f252c;box-shadow:none}\
code{background:#2a3139}button{background:#1f252c;color:inherit;border-color:#3a434d}.muted{color:#9aa4ae}}";

#[derive(Deserialize)]
pub struct ConnectQuery {
    origin: Option<String>,
    state: Option<String>,
    client: Option<String>,
}

fn describe(origin: &str) -> String {
    if origin == "boards://app" { "the Boards desktop app".into() } else { format!("Boards at <code>{}</code>", esc(origin)) }
}

/// `GET /auth/connect`: the consent page (after signing in).
pub async fn start(State(st): State<AppState>, user: Option<CurrentUser>, Query(q): Query<ConnectQuery>, uri: axum::http::Uri) -> ApiResult<Response> {
    let origin = q.origin.clone().unwrap_or_default();
    if !valid_origin(&origin) {
        return Ok(page(StatusCode::BAD_REQUEST, "<h1>Can't connect</h1><p>The app that sent you here didn't say where it runs.</p>".into()));
    }
    let state = clean_state(q.state.clone())?;
    let client = clean_client(q.client.clone());
    // An anonymous visitor (visitors.rs) signs in first, like someone signed out.
    let Some(user) = user.filter(|u| u.token_workspace.is_none() && !u.visitor) else {
        let next = uri.path_and_query().map(|p| p.as_str().to_string()).unwrap_or_else(|| "/auth/connect".into());
        return Ok(crate::oidc::redirect(&format!("/auth/login?next={}", crate::oidc::urlencode(&next))));
    };
    let (email, name): (String, String) = sqlx::query_as("SELECT email, name FROM users WHERE user_id = $1")
        .bind(user.user_id)
        .fetch_one(&st.db)
        .await?;
    let who = if name.is_empty() || name == email { esc(&email) } else { format!("{} ({})", esc(&name), esc(&email)) };
    Ok(page(
        StatusCode::OK,
        format!(
            "<h1>Connect {client_html}?</h1>\
             <p>{target} wants to use your account on <code>{server}</code>: to sync boards with this server and \
             use what it offers (sharing, comments, notifications), as you.</p>\
             <p class=\"muted\">Signed in as {who}. You can disconnect it any time, from the app or from your API tokens.</p>\
             <form method=\"post\" action=\"/auth/connect\">\
             <input type=\"hidden\" name=\"origin\" value=\"{origin_attr}\">\
             <input type=\"hidden\" name=\"state\" value=\"{state}\">\
             <input type=\"hidden\" name=\"client\" value=\"{client_attr}\">\
             <div class=\"row\"><button type=\"submit\" name=\"allow\" value=\"0\">Cancel</button>\
             <button class=\"primary\" type=\"submit\" name=\"allow\" value=\"1\" autofocus>Allow</button></div></form>",
            client_html = esc(&client),
            target = describe(&origin),
            server = esc(&st.config.public_url),
            origin_attr = esc(&origin),
            client_attr = esc(&client),
        ),
    ))
}

#[derive(Deserialize)]
pub struct ConnectForm {
    origin: String,
    state: String,
    client: Option<String>,
    allow: Option<String>,
}

/// The fragment for `/auth/connect/done`.
fn fragment(pairs: &[(&str, &str)]) -> String {
    let mut f = url::form_urlencoded::Serializer::new(String::new());
    for (k, v) in pairs {
        f.append_pair(k, v);
    }
    f.finish()
}

/// `POST /auth/connect`: Allow (a token) or Cancel.
pub async fn allow(State(st): State<AppState>, user: CurrentUser, headers: HeaderMap, Form(f): Form<ConnectForm>) -> ApiResult<Response> {
    if user.token_workspace.is_some() {
        return Err(ApiError::Forbidden("tokens can't make tokens".into()));
    }
    crate::visitors::require_account(&user)?;
    // Only this server's own page posts here (the session cookie is SameSite=Lax,
    // and a browser sends Origin with a form POST).
    if let Some(o) = headers.get(header::ORIGIN).and_then(|v| v.to_str().ok()) {
        let ours = url::Url::parse(&st.config.public_url).map(|u| u.origin().ascii_serialization()).unwrap_or_default();
        let host = headers.get(header::HOST).and_then(|v| v.to_str().ok()).unwrap_or("");
        let same_host = url::Url::parse(o).ok().and_then(|u| u.host_str().map(|h| match u.port() { Some(p) => format!("{h}:{p}"), None => h.to_string() })).as_deref() == Some(host);
        if o != ours && !same_host {
            return Err(ApiError::Forbidden("cross-site request".into()));
        }
    }
    if !valid_origin(&f.origin) {
        return Err(ApiError::BadRequest("origin".into()));
    }
    let state = clean_state(Some(f.state.clone()))?;
    if f.allow.as_deref() != Some("1") {
        return Ok(crate::oidc::redirect(&format!(
            "/auth/connect/done#{}",
            fragment(&[("error", "cancelled"), ("state", &state), ("origin", &f.origin)])
        )));
    }
    let client = clean_client(f.client);
    let place = if f.origin == "boards://app" { "desktop".to_string() } else { f.origin.clone() };
    let secret = format!("bds_{}", crate::auth::new_secret());
    sqlx::query("INSERT INTO api_tokens (token_id, token_hash, user_id, workspace_id, name) VALUES ($1, $2, $3, NULL, $4)")
        .bind(Uuid::new_v4())
        .bind(crate::auth::hash_secret(&secret))
        .bind(user.user_id)
        .bind(format!("{client} ({place})"))
        .execute(&st.db)
        .await?;
    Ok(crate::oidc::redirect(&format!(
        "/auth/connect/done#{}",
        fragment(&[("token", &secret), ("state", &state), ("origin", &f.origin), ("server", &st.config.public_url)])
    )))
}

/// `POST /auth/connect/revoke` with `Authorization: Bearer <token>`: the app
/// signs out, and its token stops working.
pub async fn revoke(State(st): State<AppState>, headers: HeaderMap) -> ApiResult<axum::Json<serde_json::Value>> {
    let token = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.strip_prefix("Bearer "))
        .ok_or(ApiError::Unauthorized)?;
    let n = sqlx::query("UPDATE api_tokens SET revoked = now() WHERE token_hash = $1 AND revoked IS NULL")
        .bind(crate::auth::hash_secret(token))
        .execute(&st.db)
        .await?
        .rows_affected();
    if n == 0 {
        return Err(ApiError::Unauthorized);
    }
    Ok(axum::Json(serde_json::json!({})))
}

/// `GET /auth/connect/done`: passes the answer in the fragment to the opener.
pub async fn done() -> Response {
    page(
        StatusCode::OK,
        format!("<h1>Connecting…</h1><p id=\"msg\" class=\"muted\">You can close this window.</p><script>{DONE_JS}</script>"),
    )
}

const DONE_JS: &str = "(function(){var p=new URLSearchParams(location.hash.slice(1));\
var origin=p.get('origin');var msg=document.getElementById('msg');\
history.replaceState(null,'',location.pathname);\
var data={type:'boards-connect',state:p.get('state'),token:p.get('token'),error:p.get('error'),server:p.get('server')};\
if(window.opener&&origin&&/^https?:\\/\\//.test(origin)){try{window.opener.postMessage(data,origin);\
msg.textContent=data.error?'Cancelled. You can close this window.':'Connected. You can close this window.';\
setTimeout(function(){window.close()},300);}catch(e){msg.textContent='Could not reach the app: '+e.message;}}\
else if(!/^boards:/.test(origin||'')){msg.textContent='Open this from the Boards app to connect it.';}})();";

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn origins() {
        assert!(valid_origin("https://boards.example.com"));
        assert!(valid_origin("http://localhost:4180"));
        assert!(valid_origin("boards://app"));
        assert!(!valid_origin("https://boards.example.com/"));
        assert!(!valid_origin("https://boards.example.com/path"));
        assert!(!valid_origin("javascript:alert(1)"));
        assert!(!valid_origin("file:///etc"));
        assert!(!valid_origin(""));
        assert!(!valid_origin("https://user@host.com"));
    }

    #[test]
    fn states_and_clients() {
        assert!(clean_state(Some("abc-123_X".into())).is_ok());
        assert!(clean_state(Some("a\"b".into())).is_err());
        assert!(clean_state(None).is_err());
        assert_eq!(clean_client(Some("Boards <script>".into())), "Boards script");
        assert_eq!(clean_client(None), "Boards");
    }
}

//! Pages the server renders itself, outside the app: the sign-in page for
//! built-in accounts (first-run setup, sign-in with two-factor codes and
//! single sign-on buttons, invitations, password resets, setting up 2FA) and
//! the Platform admin page.

use axum::http::header;
use axum::response::{Html, IntoResponse, Response};

fn page(html: &'static str) -> Response {
    (
        [(header::CACHE_CONTROL, "no-store"), (header::X_FRAME_OPTIONS, "DENY")],
        Html(html),
    )
        .into_response()
}

/// `GET /auth/login` with built-in accounts. The page reads `/app-config`
/// and its query: `?setup-2fa=1`, `?invite=`, `?reset=`, `?forgot=1`,
/// `?error=`, and `?next=` (where to go once signed in). While the server has
/// no account it shows "create the owner account".
pub fn auth() -> Response {
    page(include_str!("pages/auth.html"))
}

/// `GET /admin` for platform admins (`platform::page` checks who's asking).
pub fn admin() -> Response {
    page(include_str!("pages/admin.html"))
}

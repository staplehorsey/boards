//! Account settings (the original's `settings.account.views`): the profile
//! (name and photo), the password, two-factor sign-in with recovery codes,
//! re-authentication before sensitive changes, and deleting the account.
//!
//! The actions keep the original's names and shapes:
//!
//! - `account.update-profile {first-name, last-name | name, photo-url,
//!   remove-photo}`: a photo comes as a small data URL (the client resizes
//!   it to 140×140) and is served at `/avatars/{user-id}`.
//! - `account.update-password {old-password, new-password}` (400 when the
//!   old one is wrong); `account.send-create-password` for an account
//!   without a password: a link to choose one, emailed (or, without email,
//!   answered to a session that re-authenticated).
//! - `account.list-mfas`, `account.add-mfa` (a secret and a QR code),
//!   `account.verify-mfa {mfa-id, mfa-token}` (turns it on and answers ten
//!   recovery codes), `account.remove-mfa {mfa-id}`.
//! - `account.login {email, password}` and `account.verify-token-mfa
//!   {mfa-token | mfa-recovery-code}`: re-authenticate this session.
//! - `account.delete`.
//!
//! Sensitive changes (turning two-factor sign-in off, deleting the account,
//! creating a password without email) need a session that signed in or
//! re-authenticated in the last ten minutes; otherwise they answer 401
//! `fresh-token-required`, and the client asks for the password or a code
//! (`account.state.reauth`) and tries again.

use std::time::Duration;

use axum::extract::{Path, State};
use axum::http::{header, StatusCode};
use axum::response::{IntoResponse, Response};
use base64::Engine;
use rand::RngCore;
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::accounts::{base32, hash_password, now_secs, require_builtin, totp_ok, verify_password};
use crate::auth::{hash_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// How long a sign-in or re-authentication counts as fresh, in seconds:
/// ten minutes, or FRESH_AUTH_SECONDS (tests shorten it).
fn fresh_seconds() -> i32 {
    std::env::var("FRESH_AUTH_SECONDS").ok().and_then(|s| s.parse().ok()).unwrap_or(600)
}
const RECOVERY_CODES: usize = 10;
/// The largest photo kept (after the client's resize).
const MAX_PHOTO_BYTES: usize = 256 * 1024;

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "account.update-profile"
            | "account.update-password"
            | "account.send-create-password"
            | "account.list-mfas"
            | "account.add-mfa"
            | "account.verify-mfa"
            | "account.remove-mfa"
            | "account.login"
            | "account.verify-token-mfa"
            | "account.delete"
    )
}

fn fresh_required() -> ApiError {
    ApiError::Coded(StatusCode::UNAUTHORIZED, "fresh-token-required", "Confirm it's you first.".into())
}

/// Whether the caller's session signed in or re-authenticated lately.
/// (Development header users, for tests, always are.)
pub async fn is_fresh(db: &PgPool, user: &CurrentUser) -> ApiResult<bool> {
    if user.visitor {
        return Ok(false);
    }
    let Some(session) = &user.session else { return Ok(user.token_workspace.is_none()) };
    Ok(sqlx::query_scalar(
        "SELECT greatest(created, coalesce(reauthed, created)) > now() - make_interval(secs => $2)
         FROM sessions WHERE session_hash = $1",
    )
    .bind(session)
    .bind(fresh_seconds() as f64)
    .fetch_optional(db)
    .await?
    .unwrap_or(false))
}

async fn require_fresh(db: &PgPool, user: &CurrentUser) -> ApiResult<()> {
    if is_fresh(db, user).await? {
        Ok(())
    } else {
        Err(fresh_required())
    }
}

async fn mark_reauthed(db: &PgPool, user: &CurrentUser) -> ApiResult<()> {
    if let Some(session) = &user.session {
        sqlx::query("UPDATE sessions SET reauthed = now() WHERE session_hash = $1").bind(session).execute(db).await?;
    }
    Ok(())
}

fn normalize_code(code: &str) -> String {
    code.trim().to_lowercase().chars().filter(|c| c.is_ascii_alphanumeric()).collect()
}

/// Uses up recovery code `code` of `user`, if it is one of theirs not used yet.
pub async fn use_recovery_code(db: &PgPool, user: Uuid, code: &str) -> ApiResult<bool> {
    let code = normalize_code(code);
    if code.len() != 10 {
        return Ok(false);
    }
    let n = sqlx::query("UPDATE recovery_codes SET used = now() WHERE user_id = $1 AND code_hash = $2 AND used IS NULL")
        .bind(user)
        .bind(hash_secret(&code))
        .execute(db)
        .await?
        .rows_affected();
    Ok(n == 1)
}

/// Ten new recovery codes for `user` (the old ones stop working).
async fn new_recovery_codes(db: &PgPool, user: Uuid) -> ApiResult<Vec<String>> {
    const ALPHABET: &[u8] = b"abcdefghjkmnpqrstuvwxyz23456789";
    let mut tx = db.begin().await?;
    sqlx::query("DELETE FROM recovery_codes WHERE user_id = $1").bind(user).execute(&mut *tx).await?;
    let mut codes = vec![];
    for _ in 0..RECOVERY_CODES {
        let mut bytes = [0u8; 10];
        rand::thread_rng().fill_bytes(&mut bytes);
        let raw: String = bytes.iter().map(|b| ALPHABET[*b as usize % ALPHABET.len()] as char).collect();
        sqlx::query("INSERT INTO recovery_codes (user_id, code_hash) VALUES ($1, $2) ON CONFLICT DO NOTHING")
            .bind(user)
            .bind(hash_secret(&raw))
            .execute(&mut *tx)
            .await?;
        codes.push(format!("{}-{}", &raw[..5], &raw[5..]));
    }
    tx.commit().await?;
    Ok(codes)
}

/// The QR code of `text`, as base64 SVG (the original's `:qr-code`).
fn qr_svg(text: &str) -> ApiResult<String> {
    let code = qrcode::QrCode::new(text.as_bytes()).map_err(|e| ApiError::Internal(anyhow::anyhow!("qr: {e}")))?;
    let svg = code.render::<qrcode::render::svg::Color>().min_dimensions(160, 160).quiet_zone(false).build();
    Ok(base64::engine::general_purpose::STANDARD.encode(svg))
}

async fn rate(st: &AppState, user: &CurrentUser, what: &str) -> ApiResult<()> {
    if st.limiter.allow(&format!("{what}:{}", user.user_id), 10, Duration::from_secs(600)).await {
        Ok(())
    } else {
        Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many attempts. Try again in a few minutes.".into()))
    }
}

/// A photo data URL (`data:image/png;base64,…`): its type and bytes.
pub(crate) fn decode_photo(url: &str) -> ApiResult<(String, Vec<u8>)> {
    let bad = || ApiError::BadRequest("the photo must be a PNG, JPEG, WebP or GIF picture".into());
    let rest = url.strip_prefix("data:").ok_or_else(bad)?;
    let (meta, data) = rest.split_once(',').ok_or_else(bad)?;
    let ct = meta.strip_suffix(";base64").ok_or_else(bad)?;
    if !["image/png", "image/jpeg", "image/webp", "image/gif"].contains(&ct) {
        return Err(bad());
    }
    let bytes = base64::engine::general_purpose::STANDARD.decode(data).map_err(|_| bad())?;
    if bytes.len() > MAX_PHOTO_BYTES {
        return Err(ApiError::BadRequest("the photo is too large".into()));
    }
    Ok((ct.to_string(), bytes))
}

fn mfa_id(user: Uuid) -> String {
    // One authenticator per account: the account's id names it.
    user.to_string()
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    if user.token_workspace.is_some() || user.visitor {
        return Err(ApiError::Forbidden("API tokens and anonymous visitors can't change account settings".into()));
    }
    Ok(match action {
        "account.update-profile" => {
            let first = p["first-name"].as_str().map(str::trim);
            let last = p["last-name"].as_str().map(str::trim);
            let name = match (p["name"].as_str(), first, last) {
                (Some(n), _, _) => Some(n.trim().to_string()),
                (None, None, None) => None,
                (None, f, l) => Some([f.unwrap_or(""), l.unwrap_or("")].iter().filter(|s| !s.is_empty()).cloned().collect::<Vec<_>>().join(" ")),
            };
            if let Some(name) = &name {
                if name.is_empty() || name.chars().count() > 200 {
                    return Err(ApiError::BadRequest("enter a name (up to 200 characters)".into()));
                }
                sqlx::query("UPDATE users SET name = $2 WHERE user_id = $1").bind(me).bind(name).execute(db).await?;
            }
            // The time zone the app reports (`tz-region`, `gmt-offset` in seconds, the
            // browser's getTimezoneOffset() * 60), which the daily digest goes by (notify_mail.rs).
            let tz = p["tz-region"].as_str();
            let offset = p["gmt-offset"].as_i64();
            if tz.is_some() || offset.is_some() {
                if offset.is_some_and(|o| o.abs() > 16 * 3600) || tz.is_some_and(|t| t.len() > 64) {
                    return Err(ApiError::BadRequest("time zone".into()));
                }
                sqlx::query("UPDATE users SET tz_region = COALESCE($2, tz_region), gmt_offset = COALESCE($3, gmt_offset) WHERE user_id = $1")
                    .bind(me)
                    .bind(tz)
                    .bind(offset.map(|o| o as i32))
                    .execute(db)
                    .await?;
            }
            let mut photo = Value::Null;
            if p["remove-photo"].as_bool() == Some(true) {
                sqlx::query("DELETE FROM user_photos WHERE user_id = $1").bind(me).execute(db).await?;
                sqlx::query("UPDATE users SET avatar_url = NULL WHERE user_id = $1").bind(me).execute(db).await?;
            } else if let Some(url) = p["photo-url"].as_str() {
                let (ct, bytes) = decode_photo(url)?;
                let updated: chrono::DateTime<chrono::Utc> = sqlx::query_scalar(
                    "INSERT INTO user_photos (user_id, content_type, bytes) VALUES ($1, $2, $3)
                     ON CONFLICT (user_id) DO UPDATE SET content_type = $2, bytes = $3, updated = now() RETURNING updated",
                )
                .bind(me)
                .bind(ct)
                .bind(bytes)
                .fetch_one(db)
                .await?;
                let url = format!("/avatars/{me}?v={}", updated.timestamp_millis());
                sqlx::query("UPDATE users SET avatar_url = $2 WHERE user_id = $1").bind(me).bind(&url).execute(db).await?;
                photo = Value::String(url);
            }
            crate::account_events::user_changed(&st.hub, me);
            json!({ "photo-url": photo })
        }
        "account.update-password" => {
            require_builtin(st)?;
            rate(st, user, "password").await?;
            let current: Option<String> = sqlx::query_scalar("SELECT password_hash FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if current.is_none() {
                return Err(ApiError::BadRequest("this account has no password yet: create one".into()));
            }
            let old = p["old-password"].as_str().unwrap_or_default();
            if !verify_password(old, current).await {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-credentials", "Your old password isn't right.".into()));
            }
            let new = p["new-password"].as_str().unwrap_or_default();
            if new.chars().count() > 64 {
                return Err(ApiError::BadRequest("use at most 64 characters".into()));
            }
            let hash = hash_password(new).await?;
            sqlx::query("UPDATE users SET password_hash = $2 WHERE user_id = $1").bind(me).bind(hash).execute(db).await?;
            // Other sessions sign in again with the new password.
            sqlx::query("DELETE FROM sessions WHERE user_id = $1 AND session_hash IS DISTINCT FROM $2")
                .bind(me)
                .bind(&user.session)
                .execute(db)
                .await?;
            json!({})
        }
        "account.send-create-password" => {
            require_builtin(st)?;
            rate(st, user, "create-password").await?;
            let (has, email): (bool, String) =
                sqlx::query_as("SELECT password_hash IS NOT NULL, email FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if has {
                return Err(ApiError::BadRequest("this account has a password: change it instead".into()));
            }
            if crate::mail::on(st) {
                // The link goes to the account's email: whoever chooses the password reads it.
                let link = crate::accounts::reset_link(st, me, Some(me), 24).await?;
                let sent = crate::mail::send(st, &email, "Create your Boards password", &format!(
                    "Choose a password for your Boards account:\n\n{link}\n\nThe link works once, for a day."
                )).await;
                json!({ "emailed": sent, "email": email })
            } else {
                // Without email the session itself vouches, so it must be a fresh one.
                require_fresh(db, user).await?;
                json!({ "emailed": false, "reset-url": crate::accounts::reset_link(st, me, Some(me), 1).await? })
            }
        }
        "account.list-mfas" => {
            let on: bool = sqlx::query_scalar("SELECT totp_enabled FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if on {
                json!({ mfa_id(me): { "mfa-id": mfa_id(me), "verified": true } })
            } else {
                json!({})
            }
        }
        "account.add-mfa" => {
            require_builtin(st)?;
            let mut key = [0u8; 20];
            rand::thread_rng().fill_bytes(&mut key);
            let secret = base32(&key);
            let email: String = sqlx::query_scalar("UPDATE users SET totp_secret = $2 WHERE user_id = $1 AND NOT totp_enabled RETURNING email")
                .bind(me)
                .bind(&secret)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::BadRequest("two-factor authentication is already on".into()))?;
            let issuer = url::Url::parse(&st.config.public_url).ok().and_then(|u| u.host_str().map(String::from)).unwrap_or_else(|| "Boards".into());
            let label = crate::oidc::urlencode(&format!("Boards ({issuer}):{email}")).replace('+', "%20");
            let otpauth = format!("otpauth://totp/{label}?secret={secret}&issuer=Boards&digits=6&period=30");
            json!({ mfa_id(me): { "mfa-id": mfa_id(me), "verified": false, "mfa-secret": secret,
                                  "qr-code": qr_svg(&otpauth)?, "otpauth-url": otpauth } })
        }
        "account.verify-mfa" => {
            require_builtin(st)?;
            rate(st, user, "mfa").await?;
            let secret: Option<String> =
                sqlx::query_scalar("SELECT totp_secret FROM users WHERE user_id = $1 AND NOT totp_enabled").bind(me).fetch_optional(db).await?.flatten();
            let secret = secret.ok_or_else(|| ApiError::BadRequest("start again: add two-factor authentication first".into()))?;
            let token = match &p["mfa-token"] {
                Value::Number(n) => format!("{:06}", n.as_u64().unwrap_or(0)),
                v => v.as_str().unwrap_or_default().to_string(),
            };
            if !totp_ok(&secret, &token, now_secs()) {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-totp", "That code isn't right. Try the current one.".into()));
            }
            sqlx::query("UPDATE users SET totp_enabled = true WHERE user_id = $1").bind(me).execute(db).await?;
            sqlx::query("UPDATE sessions SET needs_totp = false WHERE user_id = $1").bind(me).execute(db).await?;
            mark_reauthed(db, user).await?;
            json!({ "verified": true, "recovery-codes": new_recovery_codes(db, me).await? })
        }
        "account.remove-mfa" => {
            require_builtin(st)?;
            require_fresh(db, user).await?;
            // A workspace that requires two-factor sign-in keeps it on.
            let required: bool = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM members m JOIN workspaces w USING (workspace_id)
                 WHERE m.user_id = $1 AND w.require_2fa AND w.deleted IS NULL)",
            )
            .bind(me)
            .fetch_one(db)
            .await?;
            if required {
                return Err(ApiError::Forbidden("a workspace you belong to requires two-factor authentication".into()));
            }
            sqlx::query("UPDATE users SET totp_enabled = false, totp_secret = NULL WHERE user_id = $1").bind(me).execute(db).await?;
            sqlx::query("DELETE FROM recovery_codes WHERE user_id = $1").bind(me).execute(db).await?;
            json!({})
        }
        "account.login" => {
            // Re-authentication with the password (account.state.reauth).
            require_builtin(st)?;
            rate(st, user, "reauth").await?;
            let hash: Option<String> = sqlx::query_scalar("SELECT password_hash FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if !verify_password(p["password"].as_str().unwrap_or_default(), hash).await {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-credentials", "That password isn't right.".into()));
            }
            // With two-factor sign-in on, the password alone doesn't do.
            let totp: bool = sqlx::query_scalar("SELECT totp_enabled FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if totp {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "totp-required", "Enter a code from your authenticator app.".into()));
            }
            mark_reauthed(db, user).await?;
            json!({})
        }
        "account.verify-token-mfa" => {
            require_builtin(st)?;
            rate(st, user, "reauth").await?;
            let secret: Option<String> =
                sqlx::query_scalar("SELECT totp_secret FROM users WHERE user_id = $1 AND totp_enabled").bind(me).fetch_optional(db).await?.flatten();
            let secret = secret.ok_or_else(|| ApiError::BadRequest("two-factor authentication is off".into()))?;
            let ok = if let Some(code) = p["mfa-recovery-code"].as_str() {
                use_recovery_code(db, me, code).await?
            } else {
                let token = match &p["mfa-token"] {
                    Value::Number(n) => format!("{:06}", n.as_u64().unwrap_or(0)),
                    v => v.as_str().unwrap_or_default().to_string(),
                };
                totp_ok(&secret, &token, now_secs())
            };
            if !ok {
                return Err(ApiError::Coded(StatusCode::BAD_REQUEST, "invalid-totp", "That code isn't right.".into()));
            }
            mark_reauthed(db, user).await?;
            json!({})
        }
        "account.delete" => {
            require_fresh(db, user).await?;
            delete_account(st, me).await?
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

/// Deletes account `me`. Workspaces only they are in go with it; one they
/// own with other people in it must get another owner first.
async fn delete_account(st: &AppState, me: Uuid) -> ApiResult<Value> {
    let db = &st.db;
    let blocking: Vec<String> = sqlx::query_scalar(
        "SELECT w.name FROM members m JOIN workspaces w USING (workspace_id)
         WHERE m.user_id = $1 AND m.role = 'owner' AND w.deleted IS NULL
           AND EXISTS (SELECT 1 FROM members o WHERE o.workspace_id = m.workspace_id AND o.user_id <> $1)
           AND NOT EXISTS (SELECT 1 FROM members o WHERE o.workspace_id = m.workspace_id AND o.user_id <> $1 AND o.role = 'owner')",
    )
    .bind(me)
    .fetch_all(db)
    .await?;
    if !blocking.is_empty() {
        return Err(ApiError::Coded(
            StatusCode::CONFLICT,
            "owns-workspaces",
            format!("Make someone else an owner of {} first, or delete it.", blocking.join(", ")),
        ));
    }
    let workspaces: Vec<Uuid> = sqlx::query_scalar("SELECT workspace_id FROM members WHERE user_id = $1").bind(me).fetch_all(db).await?;
    let mut tx = db.begin().await?;
    // Their own workspaces (nobody else in them) are deleted with the account.
    sqlx::query(
        "UPDATE workspaces w SET deleted = now() WHERE w.deleted IS NULL
           AND EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = w.workspace_id AND m.user_id = $1)
           AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = w.workspace_id AND m.user_id <> $1)",
    )
    .bind(me)
    .execute(&mut *tx)
    .await?;
    for w in &workspaces {
        crate::workspaces::offboard(&mut tx, *w, me, None).await?;
    }
    // Memberships, sessions, tokens, shares to them, codes and the photo go with the row.
    sqlx::query("DELETE FROM users WHERE user_id = $1").bind(me).execute(&mut *tx).await?;
    tx.commit().await?;
    for w in workspaces {
        crate::account_events::members_changed(&st.hub, w, &[me]);
    }
    tracing::info!(user = %me, "deleted an account");
    Ok(json!({}))
}

/// `GET /avatars/{user-id}`: a profile photo, for anyone signed in.
pub async fn photo(State(st): State<AppState>, _user: CurrentUser, Path(id): Path<Uuid>) -> ApiResult<Response> {
    let row: Option<(String, Vec<u8>)> = sqlx::query_as("SELECT content_type, bytes FROM user_photos WHERE user_id = $1")
        .bind(id)
        .fetch_optional(&st.db)
        .await?;
    let (ct, bytes) = row.ok_or_else(|| ApiError::NotFound("photo".into()))?;
    Ok((
        [
            (header::CONTENT_TYPE, ct),
            (header::CACHE_CONTROL, "private, max-age=31536000, immutable".into()),
            (header::X_CONTENT_TYPE_OPTIONS, "nosniff".into()),
            (header::CONTENT_SECURITY_POLICY, "sandbox; default-src 'none'".into()),
        ],
        bytes,
    )
        .into_response())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn photos_must_be_small_pictures() {
        assert!(decode_photo("data:image/png;base64,iVBORw0KGgo=").is_ok());
        assert!(decode_photo("data:image/svg+xml;base64,PHN2Zz4=").is_err());
        assert!(decode_photo("https://example.com/a.png").is_err());
        let big = base64::engine::general_purpose::STANDARD.encode(vec![0u8; MAX_PHOTO_BYTES + 1]);
        assert!(decode_photo(&format!("data:image/png;base64,{big}")).is_err());
    }

    #[test]
    fn recovery_codes_are_normalized() {
        assert_eq!(normalize_code(" ABCDE-fghjk "), "abcdefghjk");
    }

    #[test]
    fn qr_codes_are_svg() {
        let svg = base64::engine::general_purpose::STANDARD.decode(qr_svg("otpauth://totp/x?secret=ABC").unwrap()).unwrap();
        assert!(String::from_utf8(svg).unwrap().contains("<svg"));
    }
}

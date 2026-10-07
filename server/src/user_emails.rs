//! More emails per account (the original's `account.state.email`,
//! `settings.account.email.views` and `settings.account.workspaces.views`).
//!
//! - `account.add-email {email}`: adds an email and mails it a six-digit
//!   code (needs a fresh session: a verified email can sign in).
//! - `account.send-verification-email {email}`: mails a new code.
//! - `account.verify-email {verify-token}`: the code verifies the email it
//!   was sent to (five tries per code, thirty minutes).
//! - `account.change-primary-email {email}`: a verified email becomes the
//!   default (the sign-in email); built-in sign-in only, fresh session.
//! - `account.remove-email {email}`: not the default one; workspaces that
//!   used it fall back to the default.
//! - `workspace.update-member-email {workspace-id, email}`: the email a
//!   workspace's notifications go to.
//!
//! `account.get-user` answers `emails` ([{email, email-confirmed,
//! default?}]) and each workspace's `email`. A verified email belongs to one
//! account: it can sign in with the password, get a password reset, and join
//! workspaces through its domain.

use axum::http::StatusCode;
use rand::Rng;
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::{hash_secret, CurrentUser};
use crate::config::AuthMode;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;

/// The most emails (verified or not) an account may have besides its default.
const MAX_EMAILS: i64 = 10;
/// Tries per code before a new one must be sent.
const MAX_ATTEMPTS: i32 = 5;
/// Codes mailed to one address a day.
const MAX_SENDS_PER_DAY: i32 = 5;

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "account.add-email"
            | "account.send-verification-email"
            | "account.verify-email"
            | "account.change-primary-email"
            | "account.remove-email"
            | "workspace.update-member-email"
    )
}

fn normalize(email: &str) -> ApiResult<String> {
    let e = email.trim().to_lowercase();
    match e.split_once('@') {
        Some((a, b)) if !a.is_empty() && (b.contains('.') || b == "localhost") && !e.contains(char::is_whitespace) && e.len() <= 254 => Ok(e),
        _ => Err(ApiError::BadRequest("That doesn't look like an email address.".into())),
    }
}

fn email_param(p: &Value) -> ApiResult<String> {
    normalize(p["email"].as_str().ok_or_else(|| ApiError::BadRequest("email is required".into()))?)
}

fn new_code() -> String {
    format!("{:06}", rand::thread_rng().gen_range(0..1_000_000u32))
}

/// Whether `email` is an account's default email or verified email, other than `me`'s.
async fn taken_by_other(db: &PgPool, me: Uuid, email: &str) -> ApiResult<bool> {
    Ok(sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM users WHERE lower(email) = $1 AND user_id <> $2
                          AND idp_subject NOT LIKE 'invited:%' AND idp_subject NOT LIKE 'dev:%' AND NOT visitor)
             OR EXISTS (SELECT 1 FROM user_emails WHERE lower(email) = $1 AND user_id <> $2 AND verified IS NOT NULL)",
    )
    .bind(email)
    .bind(me)
    .fetch_one(db)
    .await?)
}

/// Mails a new code for `email` (one of `me`'s unverified emails).
async fn send_code(st: &AppState, me: Uuid, email: &str) -> ApiResult<()> {
    let code = new_code();
    let n = sqlx::query(
        "UPDATE user_emails SET code_hash = $3, code_expires = now() + interval '30 minutes', attempts = 0,
                sends_today = CASE WHEN sent > now() - interval '1 day' THEN sends_today + 1 ELSE 1 END, sent = now()
         WHERE user_id = $1 AND email = $2 AND verified IS NULL
           AND (sent IS NULL OR sent < now() - interval '30 seconds')
           AND (sent IS NULL OR sent < now() - interval '1 day' OR sends_today < $4)",
    )
    .bind(me)
    .bind(email)
    .bind(hash_secret(&code))
    .bind(MAX_SENDS_PER_DAY)
    .execute(&st.db)
    .await?
    .rows_affected();
    if n == 0 {
        let exists: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM user_emails WHERE user_id = $1 AND email = $2 AND verified IS NULL)")
            .bind(me)
            .bind(email)
            .fetch_one(&st.db)
            .await?;
        return Err(if exists {
            ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "A code was sent just now. Wait a little before asking for another.".into())
        } else {
            ApiError::NotFound("That email isn't waiting to be verified.".into())
        });
    }
    let text = format!(
        "Your Boards verification code is {code}.\n\nEnter it in Boards to add {email} to your account. It works for 30 minutes.\n\nIf you didn't ask for this, ignore this email."
    );
    // Without SMTP_URL, DEV_AUTH keeps the mail for /auth/dev-mail (queue answers false then).
    let queued = crate::mail::queue(st, crate::mail::Mail::plain(email, &format!("{code} is your Boards verification code"), &text, "verify-email")).await;
    if !queued && !(st.config.dev_auth && !crate::mail::enabled(st)) {
        return Err(ApiError::BadRequest("Email isn't set up on this server, so the email can't be verified.".into()));
    }
    Ok(())
}

/// The account's emails for `account.get-user`: the default first, then
/// the others as added. Original: account.state.email/sorted-user-emails.
pub async fn list(db: &PgPool, me: Uuid) -> ApiResult<Value> {
    let primary: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
    let rows: Vec<(String, bool)> =
        sqlx::query_as("SELECT email, verified IS NOT NULL FROM user_emails WHERE user_id = $1 AND lower(email) <> lower($2) ORDER BY created")
            .bind(me)
            .bind(&primary)
            .fetch_all(db)
            .await?;
    let mut out = vec![json!({ "email": primary, "email-confirmed": true, "default?": true })];
    out.extend(rows.into_iter().map(|(email, ok)| json!({ "email": email, "email-confirmed": ok, "default?": false })));
    Ok(Value::Array(out))
}

/// The emails each of `me`'s workspaces uses: workspace id → email.
pub async fn workspace_emails(db: &PgPool, me: Uuid) -> ApiResult<std::collections::HashMap<Uuid, String>> {
    let rows: Vec<(Uuid, String)> = sqlx::query_as(
        "SELECT m.workspace_id, coalesce(m.email, u.email) FROM members m JOIN users u USING (user_id) WHERE m.user_id = $1",
    )
    .bind(me)
    .fetch_all(db)
    .await?;
    Ok(rows.into_iter().collect())
}

/// The domains of `user`'s default email and verified emails (for joining
/// workspaces by email domain).
pub async fn domains(db: &PgPool, user: Uuid) -> ApiResult<Vec<String>> {
    let emails: Vec<String> = sqlx::query_scalar(
        "SELECT email FROM users WHERE user_id = $1 UNION SELECT email FROM user_emails WHERE user_id = $1 AND verified IS NOT NULL",
    )
    .bind(user)
    .fetch_all(db)
    .await?;
    let mut out: Vec<String> = emails.iter().filter_map(|e| e.rsplit_once('@').map(|(_, d)| d.to_ascii_lowercase())).collect();
    out.sort();
    out.dedup();
    Ok(out)
}

/// Whether `email` is `me`'s default email or one of their verified emails.
async fn is_own_verified(db: &PgPool, me: Uuid, email: &str) -> ApiResult<bool> {
    Ok(sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM users WHERE user_id = $1 AND lower(email) = $2)
             OR EXISTS (SELECT 1 FROM user_emails WHERE user_id = $1 AND lower(email) = $2 AND verified IS NOT NULL)",
    )
    .bind(me)
    .bind(email)
    .fetch_one(db)
    .await?)
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    if user.token_workspace.is_some() || user.visitor {
        return Err(ApiError::Forbidden("API tokens and anonymous visitors can't change account emails".into()));
    }
    Ok(match action {
        "account.add-email" => {
            // A verified email can sign in, so adding one is a sensitive change.
            if !crate::account_settings::is_fresh(db, user).await? {
                return Err(ApiError::Coded(StatusCode::UNAUTHORIZED, "fresh-token-required", "Confirm it's you first.".into()));
            }
            let email = email_param(p)?;
            if is_own_verified(db, me, &email).await? {
                return Err(ApiError::BadRequest("That email is already on your account.".into()));
            }
            if taken_by_other(db, me, &email).await? {
                return Err(ApiError::BadRequest("That email belongs to another account.".into()));
            }
            let count: i64 = sqlx::query_scalar("SELECT count(*) FROM user_emails WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let pending: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM user_emails WHERE user_id = $1 AND email = $2)")
                .bind(me)
                .bind(&email)
                .fetch_one(db)
                .await?;
            if !pending {
                if count >= MAX_EMAILS {
                    return Err(ApiError::BadRequest(format!("An account can have up to {MAX_EMAILS} more emails. Remove one first.")));
                }
                sqlx::query("INSERT INTO user_emails (user_id, email) VALUES ($1, $2)").bind(me).bind(&email).execute(db).await?;
            }
            if let Err(e) = send_code(st, me, &email).await {
                if !pending {
                    sqlx::query("DELETE FROM user_emails WHERE user_id = $1 AND email = $2 AND verified IS NULL").bind(me).bind(&email).execute(db).await?;
                }
                return Err(e);
            }
            json!({ "email": email })
        }
        "account.send-verification-email" => {
            let email = email_param(p)?;
            send_code(st, me, &email).await?;
            json!({ "email": email })
        }
        "account.verify-email" => {
            let code: String = p["verify-token"].as_str().unwrap_or("").chars().filter(char::is_ascii_digit).collect();
            let bad = |m: &str| ApiError::BadRequest(m.into());
            if code.len() != 6 {
                return Err(bad("Enter the 6 digit code from the email."));
            }
            let hash = hash_secret(&code);
            let found: Option<String> = sqlx::query_scalar(
                "SELECT email FROM user_emails WHERE user_id = $1 AND verified IS NULL AND code_hash = $2
                   AND code_expires > now() AND attempts < $3",
            )
            .bind(me)
            .bind(&hash)
            .bind(MAX_ATTEMPTS)
            .fetch_optional(db)
            .await?;
            let Some(email) = found else {
                // A wrong code uses up a try of every code waiting.
                sqlx::query("UPDATE user_emails SET attempts = attempts + 1 WHERE user_id = $1 AND verified IS NULL AND code_hash IS NOT NULL")
                    .bind(me)
                    .execute(db)
                    .await?;
                return Err(bad("That code isn't right, or it expired. Check the email, or resend the code."));
            };
            if taken_by_other(db, me, &email).await? {
                return Err(bad("That email belongs to another account."));
            }
            let done = sqlx::query("UPDATE user_emails SET verified = now(), code_hash = NULL, code_expires = NULL WHERE user_id = $1 AND email = $2")
                .bind(me)
                .bind(&email)
                .execute(db)
                .await;
            match done {
                Err(sqlx::Error::Database(e)) if e.is_unique_violation() => return Err(bad("That email belongs to another account.")),
                other => {
                    other?;
                }
            }
            // Boards shared with this email before it was the account's now are.
            crate::sharing::claim_placeholder_shares(db, me, &email).await?;
            json!({ "email": email, "email-confirmed": true })
        }
        "account.change-primary-email" => {
            if st.config.auth != AuthMode::Builtin {
                return Err(ApiError::BadRequest("Your default email comes from your identity provider.".into()));
            }
            if !crate::account_settings::is_fresh(db, user).await? {
                return Err(ApiError::Coded(StatusCode::UNAUTHORIZED, "fresh-token-required", "Confirm it's you first.".into()));
            }
            let email = email_param(p)?;
            let mut tx = db.begin().await?;
            let old: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1 FOR UPDATE").bind(me).fetch_one(&mut *tx).await?;
            if old.eq_ignore_ascii_case(&email) {
                return Ok(json!({ "email": old }));
            }
            let stored: Option<String> =
                sqlx::query_scalar("DELETE FROM user_emails WHERE user_id = $1 AND lower(email) = $2 AND verified IS NOT NULL RETURNING email")
                    .bind(me)
                    .bind(&email)
                    .fetch_optional(&mut *tx)
                    .await?;
            let Some(stored) = stored else {
                return Err(ApiError::BadRequest("Verify that email before making it the default.".into()));
            };
            // The old default stays on the account as a verified email.
            sqlx::query("INSERT INTO user_emails (user_id, email, verified) VALUES ($1, $2, now()) ON CONFLICT (user_id, email) DO UPDATE SET verified = now()")
                .bind(me)
                .bind(&old)
                .execute(&mut *tx)
                .await?;
            sqlx::query("UPDATE users SET email = $2 WHERE user_id = $1").bind(me).bind(&stored).execute(&mut *tx).await?;
            tx.commit().await?;
            json!({ "email": stored })
        }
        "account.remove-email" => {
            let email = email_param(p)?;
            let primary: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            if primary.eq_ignore_ascii_case(&email) {
                return Err(ApiError::BadRequest("Make another email the default before removing this one.".into()));
            }
            let n = sqlx::query("DELETE FROM user_emails WHERE user_id = $1 AND lower(email) = $2").bind(me).bind(&email).execute(db).await?.rows_affected();
            if n == 0 {
                return Err(ApiError::NotFound("That email isn't on your account.".into()));
            }
            // Workspaces that used it fall back to the default.
            sqlx::query("UPDATE members SET email = NULL WHERE user_id = $1 AND lower(email) = $2").bind(me).bind(&email).execute(db).await?;
            json!({})
        }
        "workspace.update-member-email" => {
            let w: Uuid = p["workspace-id"]
                .as_str()
                .and_then(|s| s.parse().ok())
                .ok_or_else(|| ApiError::BadRequest("workspace-id is required".into()))?;
            let email = email_param(p)?;
            if !is_own_verified(db, me, &email).await? {
                return Err(ApiError::BadRequest("Use one of your verified emails.".into()));
            }
            let primary: String = sqlx::query_scalar("SELECT email FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let stored = if primary.eq_ignore_ascii_case(&email) { None } else { Some(email.clone()) };
            let n = sqlx::query("UPDATE members SET email = $3 WHERE workspace_id = $1 AND user_id = $2")
                .bind(w)
                .bind(me)
                .bind(stored)
                .execute(db)
                .await?
                .rows_affected();
            if n == 0 {
                return Err(ApiError::NotFound("workspace".into()));
            }
            json!({ "workspace-id": w, "email": email })
        }
        _ => return Err(ApiError::UnknownAction(action.into())),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn codes_are_six_digits() {
        for _ in 0..50 {
            let c = new_code();
            assert_eq!(c.len(), 6);
            assert!(c.chars().all(|ch| ch.is_ascii_digit()));
        }
    }

    #[test]
    fn emails_are_normalized() {
        assert_eq!(normalize("  Ann@Example.COM ").unwrap(), "ann@example.com");
        assert!(normalize("nope").is_err());
        assert!(normalize("a b@example.com").is_err());
        assert!(normalize("@example.com").is_err());
    }
}

//! Email, when `SMTP_URL` is set: invitations, password reset links, access
//! and role requests, and notifications (notify_mail.rs). Without it, the app
//! shows those links for an admin to pass on.
//!
//! `SMTP_URL` is lettre's form: `smtps://user:pass@smtp.example.com` (TLS),
//! `smtp://user:pass@smtp.example.com:587?tls=required` (STARTTLS), or
//! `smtp://localhost:25` (plain, for a local relay).
//!
//! Sending goes through a queue, the `mail_outbox` table: `queue` adds a row
//! and returns at once, and a worker (`spawn_worker`) sends what is due, a
//! few at a time. A failed send is tried again later (after 1, 5, 15 and 60
//! minutes, then every 3 hours, 8 tries in all); a restart picks up where it
//! left off, and several servers share the queue (rows are claimed with
//! `FOR UPDATE SKIP LOCKED`). Sent rows are forgotten after 30 days.
//!
//! In development (`DEV_AUTH=1` without `SMTP_URL`) mail is captured instead
//! of sent: it is queued and marked sent without leaving the server, and
//! `GET /auth/dev-mail?to=` lists it (see `dev_mail`). `DEV_MAIL=off` turns
//! the capture off, to try the server as it is without email.
//!
//! With neither, email is off (`on` is false) and everything that would send
//! it says so instead: no queue worker and nothing queued or recorded for
//! email, `/app-config` `email: false` (the app hides the notification email
//! settings and the digest, and the sign-in page says to ask an admin for a
//! password reset), invitations answer `emailed: false` with their link to
//! pass on, `/auth/forgot` says to ask an admin, a new password's link is
//! shown rather than mailed, and requests and notifications aren't mailed.

use std::time::Duration;

use axum::extract::{Query, State};
use axum::response::{IntoResponse, Response};
use axum::Json;
use chrono::{DateTime, Utc};
use lettre::message::header::{ContentType, Header, HeaderName, HeaderValue};
use lettre::message::{Mailbox, MultiPart};
use lettre::{AsyncSmtpTransport, AsyncTransport, Message, Tokio1Executor};
use serde::Deserialize;
use serde_json::json;
use uuid::Uuid;

use crate::state::AppState;

/// Whether email reaches people (`SMTP_URL` is set).
pub fn enabled(st: &AppState) -> bool {
    st.config.smtp_url.is_some()
}

/// Whether mail is kept for `GET /auth/dev-mail` instead of sent.
fn capturing(st: &AppState) -> bool {
    st.config.smtp_url.is_none() && st.config.dev_auth && std::env::var("DEV_MAIL").as_deref() != Ok("off")
}

/// Whether the server does email at all: sends it, or captures it in
/// development. Off, nothing is queued and the app offers no email.
pub fn on(st: &AppState) -> bool {
    enabled(st) || capturing(st)
}

/// `on`, for code without the state at hand (set when the server starts).
static ON: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// Whether email is on (see `on`), as set at start.
pub fn is_on() -> bool {
    ON.load(std::sync::atomic::Ordering::Relaxed)
}

/// A message to send.
#[derive(Debug, Clone, Default)]
pub struct Mail {
    pub to: String,
    pub subject: String,
    pub text: String,
    pub html: Option<String>,
    /// A one-click unsubscribe address (RFC 8058), for notification email.
    pub unsubscribe: Option<String>,
    /// What it is, for the logs and tests (`invite`, `mention`, `digest`, …).
    pub kind: &'static str,
    /// The workspace it is sent for, if any (counted in its usage).
    pub workspace: Option<uuid::Uuid>,
}

impl Mail {
    pub fn plain(to: &str, subject: &str, text: &str, kind: &'static str) -> Self {
        Mail { to: to.trim().to_string(), subject: subject.to_string(), text: text.to_string(), kind, ..Default::default() }
    }
}

/// Queues `mail` and wakes the worker. Answers whether it will reach the
/// person (false with email off, when nothing is queued; captured mail in
/// development counts as reaching them). Never waits on the mail server.
pub async fn queue(st: &AppState, mail: Mail) -> bool {
    if !on(st) {
        return false;
    }
    if mail.to.parse::<Mailbox>().is_err() {
        tracing::warn!(kind = mail.kind, "not queueing mail to an invalid address");
        return false;
    }
    if let Some(w) = mail.workspace {
        crate::usage::email(w);
    }
    let done = sqlx::query(
        "INSERT INTO mail_outbox (mail_id, to_email, subject, body_text, body_html, unsubscribe_url, kind) VALUES ($1, $2, $3, $4, $5, $6, $7)",
    )
    .bind(Uuid::new_v4())
    .bind(&mail.to)
    .bind(&mail.subject)
    .bind(&mail.text)
    .bind(&mail.html)
    .bind(&mail.unsubscribe)
    .bind(mail.kind)
    .execute(&st.db)
    .await;
    match done {
        Ok(_) => {
            st.mail_wake.notify_one();
            true
        }
        Err(e) => {
            tracing::warn!(error = %e, "couldn't queue email");
            false
        }
    }
}

/// Queues a plain-text message (invitations, resets, requests). See `queue`.
pub async fn send(st: &AppState, to: &str, subject: &str, body: &str) -> bool {
    queue(st, Mail::plain(to, subject, body, "other")).await
}

/// How long to wait before try `attempts + 1` after `attempts` failed ones,
/// or None to give up.
pub fn retry_delay(attempts: i32) -> Option<Duration> {
    let minutes = match attempts {
        1 => 1,
        2 => 5,
        3 => 15,
        4 => 60,
        5..=7 => 180,
        _ => return None,
    };
    Some(Duration::from_secs(minutes * 60))
}

/// `List-Unsubscribe: <url>`.
#[derive(Clone)]
struct ListUnsubscribe(String);

impl Header for ListUnsubscribe {
    fn name() -> HeaderName {
        HeaderName::new_from_ascii_str("List-Unsubscribe")
    }
    fn parse(s: &str) -> Result<Self, Box<dyn std::error::Error + Send + Sync>> {
        Ok(Self(s.to_string()))
    }
    fn display(&self) -> HeaderValue {
        HeaderValue::new(Self::name(), format!("<{}>", self.0))
    }
}

/// `List-Unsubscribe-Post: List-Unsubscribe=One-Click`.
#[derive(Clone)]
struct ListUnsubscribePost;

impl Header for ListUnsubscribePost {
    fn name() -> HeaderName {
        HeaderName::new_from_ascii_str("List-Unsubscribe-Post")
    }
    fn parse(_: &str) -> Result<Self, Box<dyn std::error::Error + Send + Sync>> {
        Ok(Self)
    }
    fn display(&self) -> HeaderValue {
        HeaderValue::new(Self::name(), "List-Unsubscribe=One-Click".into())
    }
}

type Row = (Uuid, String, String, String, Option<String>, Option<String>, i32);

fn build(st: &AppState, row: &Row) -> anyhow::Result<Message> {
    let (_, to, subject, text, html, unsubscribe, _) = row;
    let mut b = Message::builder().from(st.config.smtp_from.parse::<Mailbox>()?).to(to.parse::<Mailbox>()?).subject(subject.as_str());
    if let Some(u) = unsubscribe {
        b = b.header(ListUnsubscribe(u.clone())).header(ListUnsubscribePost);
    }
    Ok(match html {
        Some(h) => b.multipart(MultiPart::alternative_plain_html(text.clone(), h.clone()))?,
        None => b.header(ContentType::TEXT_PLAIN).body(text.clone())?,
    })
}

async fn deliver(st: &AppState, transport: Option<&AsyncSmtpTransport<Tokio1Executor>>, row: &Row) -> anyhow::Result<()> {
    let msg = build(st, row)?;
    match transport {
        Some(t) => {
            tokio::time::timeout(Duration::from_secs(60), t.send(msg)).await.map_err(|_| anyhow::anyhow!("timed out"))??;
        }
        None => tracing::info!(to = %row.1, subject = %row.2, "captured email (DEV_AUTH without SMTP_URL)"),
    }
    Ok(())
}

/// Sends up to `limit` due messages (all queued ones to `only_to`, due or
/// not, when given). Answers how many it looked at.
pub async fn send_due(st: &AppState, limit: i64, only_to: Option<&str>) -> anyhow::Result<usize> {
    let transport = match st.config.smtp_url.as_deref() {
        Some(url) => Some(AsyncSmtpTransport::<Tokio1Executor>::from_url(url)?.timeout(Some(Duration::from_secs(30))).build()),
        None if capturing(st) => None,
        None => return Ok(0),
    };
    // Claim the rows for ten minutes (another server skips them meanwhile;
    // if this one stops mid-way they come due again).
    let rows: Vec<Row> = sqlx::query_as(
        "UPDATE mail_outbox SET not_before = now() + interval '10 minutes' WHERE mail_id IN (
             SELECT mail_id FROM mail_outbox
             WHERE sent IS NULL AND failed IS NULL AND (($2::text IS NULL AND not_before <= now()) OR lower(to_email) = lower($2))
             ORDER BY not_before LIMIT $1 FOR UPDATE SKIP LOCKED)
         RETURNING mail_id, to_email, subject, body_text, body_html, unsubscribe_url, attempts",
    )
    .bind(limit)
    .bind(only_to)
    .fetch_all(&st.db)
    .await?;
    for row in &rows {
        match deliver(st, transport.as_ref(), row).await {
            Ok(()) => {
                sqlx::query("UPDATE mail_outbox SET sent = now(), attempts = attempts + 1, last_error = NULL WHERE mail_id = $1")
                    .bind(row.0)
                    .execute(&st.db)
                    .await?;
            }
            Err(e) => {
                let attempts = row.6 + 1;
                tracing::warn!(error = %e, attempts, "couldn't send email");
                let (next, failed): (Option<DateTime<Utc>>, bool) = match retry_delay(attempts) {
                    Some(d) => (Some(Utc::now() + chrono::Duration::from_std(d)?), false),
                    None => (None, true),
                };
                sqlx::query(
                    "UPDATE mail_outbox SET attempts = $2, last_error = $3, not_before = COALESCE($4, not_before),
                     failed = CASE WHEN $5 THEN now() END WHERE mail_id = $1",
                )
                .bind(row.0)
                .bind(attempts)
                .bind(e.to_string().chars().take(500).collect::<String>())
                .bind(next)
                .bind(failed)
                .execute(&st.db)
                .await?;
            }
        }
    }
    Ok(rows.len())
}

/// Runs the queue for as long as the server runs: sends what is due when
/// woken by `queue` or every 15 seconds, turns notifications into email
/// (notify_mail.rs) and forgets old sent mail.
pub fn spawn_worker(st: AppState) {
    ON.store(on(&st), std::sync::atomic::Ordering::Relaxed);
    if !on(&st) {
        tracing::info!("email is off (no SMTP_URL): no mail queue");
        return;
    }
    tokio::spawn(async move {
        let mut last_purge = std::time::Instant::now() - Duration::from_secs(86400);
        loop {
            if let Err(e) = crate::notify_mail::run_pass(&st, Utc::now(), false).await {
                tracing::warn!(error = %e, "notification email pass failed");
            }
            loop {
                match send_due(&st, 20, None).await {
                    Ok(20) => continue,
                    Ok(_) => break,
                    Err(e) => {
                        tracing::warn!(error = %e, "mail queue pass failed");
                        break;
                    }
                }
            }
            if last_purge.elapsed() > Duration::from_secs(3600) {
                last_purge = std::time::Instant::now();
                let _ = sqlx::query("DELETE FROM mail_outbox WHERE (sent IS NOT NULL OR failed IS NOT NULL) AND created < now() - interval '30 days'")
                    .execute(&st.db)
                    .await;
            }
            let _ = tokio::time::timeout(Duration::from_secs(15), st.mail_wake.notified()).await;
        }
    });
}

#[derive(Deserialize)]
pub struct DevMailQuery {
    to: String,
    /// Run the notification and digest passes first (as at `at`, RFC 3339,
    /// default now), ignoring the notification delay, and send what's queued.
    #[serde(default)]
    run: Option<String>,
    #[serde(default)]
    at: Option<String>,
}

/// `GET /auth/dev-mail?to=&run=1&at=` (DEV_AUTH only): the mail queued for
/// `to`, newest first, for tests.
pub async fn dev_mail(State(st): State<AppState>, Query(q): Query<DevMailQuery>) -> Response {
    if !st.config.dev_auth {
        return axum::http::StatusCode::NOT_FOUND.into_response();
    }
    if q.run.is_some() && on(&st) {
        // The notifications of writes already answered are made first (commit.rs answers, then notifies).
        for _ in 0..100 {
            if crate::items::NOTIFYING.load(std::sync::atomic::Ordering::SeqCst) == 0 {
                break;
            }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        let at = q.at.as_deref().and_then(|a| DateTime::parse_from_rfc3339(a).ok()).map(|d| d.with_timezone(&Utc)).unwrap_or_else(Utc::now);
        if let Err(e) = crate::notify_mail::run_pass(&st, at, true).await {
            return (axum::http::StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response();
        }
        if let Err(e) = send_due(&st, 200, Some(&q.to)).await {
            return (axum::http::StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response();
        }
        // The worker may hold some of them (it claimed them first): wait for it to finish.
        for _ in 0..30 {
            let pending: bool = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM mail_outbox WHERE lower(to_email) = lower($1) AND sent IS NULL AND failed IS NULL AND attempts = 0)",
            )
            .bind(&q.to)
            .fetch_one(&st.db)
            .await
            .unwrap_or(false);
            if !pending {
                break;
            }
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
    }
    let rows: Vec<(Uuid, String, String, String, Option<String>, Option<String>, String, Option<DateTime<Utc>>, i32)> = sqlx::query_as(
        "SELECT mail_id, to_email, subject, body_text, body_html, unsubscribe_url, kind, sent, attempts FROM mail_outbox
         WHERE lower(to_email) = lower($1) ORDER BY created DESC LIMIT 100",
    )
    .bind(&q.to)
    .fetch_all(&st.db)
    .await
    .unwrap_or_default();
    Json(json!(rows
        .into_iter()
        .map(|(id, to, subject, text, html, unsubscribe, kind, sent, attempts)| json!({
            "mail-id": id, "to": to, "subject": subject, "text": text, "html": html,
            "unsubscribe": unsubscribe, "kind": kind, "sent": sent.is_some(), "attempts": attempts }))
        .collect::<Vec<_>>()))
    .into_response()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn retries_back_off_then_give_up() {
        let mins: Vec<Option<u64>> = (1..=9).map(|a| retry_delay(a).map(|d| d.as_secs() / 60)).collect();
        assert_eq!(mins, vec![Some(1), Some(5), Some(15), Some(60), Some(180), Some(180), Some(180), None, None]);
    }

    #[test]
    fn unsubscribe_headers() {
        let name = |n| HeaderName::new_from_ascii_str(n);
        assert_eq!(ListUnsubscribe("https://x/u/t".into()).display(), HeaderValue::new(name("List-Unsubscribe"), "<https://x/u/t>".into()));
        assert_eq!(ListUnsubscribePost.display(), HeaderValue::new(name("List-Unsubscribe-Post"), "List-Unsubscribe=One-Click".into()));
    }
}

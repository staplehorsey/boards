//! Notifications by email, the daily digest and unsubscribe links.
//!
//! **Preferences** are the original's (`notifications.preference`, its
//! settings page `settings.prefs.notifs`): kept in the user's data
//! (account.update-user-data) at `[:notifications :channels :email]` (the
//! email channel on or off, on by default) and `[:notifications :settings
//! :email <type>]`, where `<type>` is `:notifications.preference/comment`,
//! `mention`, `reaction`, `assigned`, `daily-digest`, `file-invite`,
//! `file-access-request`, `role-request` or `new-domain-member`. `allows`
//! is the original's Btc: every type is on by default except assignments and
//! reactions; the older `[:email-marketing …]` settings still count when a
//! type was never set.
//!
//! **What goes out:**
//! - a notification of the inbox (a mention, a reply or comment, an
//!   assignment), `NOTIFY_EMAIL_DELAY` seconds (default 60) after it was made
//!   and only if it is still unread then;
//! - a reaction to one's comment (email only, `mail_events`);
//! - file invitations, access and role requests and new members joining by
//!   email domain, as they happen (`notify`);
//! - the daily digest: at 8 in the morning of the person's time zone (as the
//!   app reported it), the unread notifications since the last digest (or the
//!   last day), when there are any.
//!
//! Each such email has a one-click unsubscribe link (`/unsubscribe/{token}`,
//! RFC 8058) that turns that type (or all email) off.

use axum::extract::{Path, Query, State};
use axum::http::header;
use axum::response::{Html, IntoResponse, Response};
use chrono::{DateTime, Duration, NaiveTime, TimeZone, Utc};
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::mail::{self, Mail};
use crate::state::AppState;
use crate::transit;

// ---------------------------------------------------------------------------
// Preferences

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Pref {
    Comment,
    Mention,
    Reaction,
    Assigned,
    DailyDigest,
    FileInvite,
    FileAccessRequest,
    RoleRequest,
    NewDomainMember,
}

impl Pref {
    pub const ALL: [Pref; 9] = [
        Pref::Comment,
        Pref::Mention,
        Pref::Reaction,
        Pref::Assigned,
        Pref::DailyDigest,
        Pref::FileInvite,
        Pref::FileAccessRequest,
        Pref::RoleRequest,
        Pref::NewDomainMember,
    ];

    pub fn name(self) -> &'static str {
        match self {
            Pref::Comment => "comment",
            Pref::Mention => "mention",
            Pref::Reaction => "reaction",
            Pref::Assigned => "assigned",
            Pref::DailyDigest => "daily-digest",
            Pref::FileInvite => "file-invite",
            Pref::FileAccessRequest => "file-access-request",
            Pref::RoleRequest => "role-request",
            Pref::NewDomainMember => "new-domain-member",
        }
    }

    pub fn parse(s: &str) -> Option<Pref> {
        Pref::ALL.into_iter().find(|p| p.name() == s)
    }

    fn key(self) -> String {
        format!(":notifications.preference/{}", self.name())
    }

    /// The type a notification of the inbox is, by its reason.
    pub fn for_reason(reason: &str) -> Option<Pref> {
        match reason {
            "mention" => Some(Pref::Mention),
            "reply" | "comment" => Some(Pref::Comment),
            "assignment" => Some(Pref::Assigned),
            "reaction" => Some(Pref::Reaction),
            _ => None,
        }
    }
}

fn truthy(v: &Value) -> bool {
    !matches!(v, Value::Null | Value::Bool(false))
}

/// Whether the person whose user data is `data` gets `pref` notifications on
/// `channel` (`email`). Original: Btc (notifications.preference).
pub fn allows(data: &Value, channel: &str, pref: Pref) -> bool {
    let ch = format!(":{channel}");
    let n = &data[":notifications"];
    let on = match &n[":channels"][&ch] {
        Value::Null => true,
        v => truthy(v),
    };
    let set = &n[":settings"][&ch][&pref.key()];
    let explicit = set.is_boolean();
    let value = if set.is_null() { !(channel == "email" && pref == Pref::Assigned) } else { truthy(set) };
    let legacy = &data[":email-marketing"];
    let frequency = &legacy[":frequency"];
    let email = channel == "email";
    match pref {
        Pref::NewDomainMember => {
            let g = &legacy[":notify-domain-join"];
            if explicit || g.is_null() { on && value } else { on && truthy(g) }
        }
        Pref::Comment => {
            if explicit || frequency.is_null() { on && value } else { frequency.as_str() == Some(":all") && on }
        }
        Pref::Mention => {
            if explicit || frequency.is_null() {
                on && value
            } else {
                matches!(frequency.as_str(), Some(":all" | ":urgent")) && on
            }
        }
        Pref::Reaction if email => explicit && on && value,
        Pref::DailyDigest if email => {
            let k = &legacy[":daily-digest"];
            if explicit {
                on && value
            } else if k.is_boolean() {
                on && truthy(k)
            } else {
                on
            }
        }
        Pref::DailyDigest => explicit && on && value,
        _ => on && value,
    }
}

// ---------------------------------------------------------------------------
// Writing the emails

pub fn escape(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;").replace('"', "&quot;").replace('\'', "&#39;")
}

/// The HTML of a notification email: a heading line, an optional quote, a
/// button and the footer.
fn html(lead: &str, quote: Option<&str>, button: (&str, &str), footer: &str, unsubscribe: Option<&str>) -> String {
    let quote = quote
        .filter(|q| !q.trim().is_empty())
        .map(|q| format!(r#"<blockquote style="margin:16px 0;padding:8px 12px;border-left:3px solid #d9d9e3;color:#444;white-space:pre-wrap">{}</blockquote>"#, escape(q)))
        .unwrap_or_default();
    let unsubscribe = unsubscribe
        .map(|u| format!(r#" <a href="{}" style="color:#888">Unsubscribe</a>"#, escape(u)))
        .unwrap_or_default();
    format!(
        r#"<!doctype html><html><body style="margin:0;padding:24px;background:#f6f6f8;font-family:system-ui,-apple-system,Segoe UI,sans-serif;color:#1d1d22">
<div style="max-width:520px;margin:0 auto;background:#fff;border-radius:12px;padding:24px">
<p style="margin:0;font-size:15px;line-height:1.5">{}</p>{}
<p style="margin:20px 0 0"><a href="{}" style="display:inline-block;padding:9px 16px;border-radius:8px;background:#6e56cf;color:#fff;text-decoration:none;font-weight:600">{}</a></p>
</div>
<p style="max-width:520px;margin:12px auto 0;font-size:12px;color:#888;line-height:1.5">{}{}</p>
</body></html>"#,
        lead,
        quote,
        escape(button.1),
        escape(button.0),
        escape(footer),
        unsubscribe
    )
}

/// The person's unsubscribe secret, made the first time it's needed.
async fn mail_token(db: &PgPool, user: Uuid) -> anyhow::Result<String> {
    Ok(sqlx::query_scalar("UPDATE users SET mail_token = COALESCE(mail_token, $2) WHERE user_id = $1 RETURNING mail_token")
        .bind(user)
        .bind(crate::auth::new_secret())
        .fetch_one(db)
        .await?)
}

fn unsubscribe_url(st: &AppState, token: &str, pref: Pref) -> String {
    format!("{}/unsubscribe/{token}?type={}", st.config.public_url, pref.name())
}

/// A person's email, user data and whether the account is real (not a
/// placeholder for someone a board was shared with).
async fn recipient(db: &PgPool, user: Uuid) -> anyhow::Result<Option<(String, Value)>> {
    let row: Option<(String, String)> = sqlx::query_as("SELECT email, data FROM users WHERE user_id = $1").bind(user).fetch_optional(db).await?;
    Ok(row.map(|(email, data)| (email, transit::decode(&data))))
}

/// As `recipient`, with the email the person chose for workspace `w`
/// (settings.account.workspaces; their default email otherwise).
async fn recipient_in(db: &PgPool, user: Uuid, w: Uuid) -> anyhow::Result<Option<(String, Value)>> {
    let row: Option<(String, String)> = sqlx::query_as(
        "SELECT coalesce(m.email, u.email), u.data FROM users u LEFT JOIN members m ON m.user_id = u.user_id AND m.workspace_id = $2
         WHERE u.user_id = $1",
    )
    .bind(user)
    .bind(w)
    .fetch_optional(db)
    .await?;
    Ok(row.map(|(email, data)| (email, transit::decode(&data))))
}

/// Emails `user` about something of type `pref` (an invitation to a file, a
/// request, a new member), if their preferences allow it: `subject`, a `lead`
/// sentence (plain text), an optional quote, and a button to `link`. Answers
/// whether it was queued.
pub async fn notify(st: &AppState, user: Uuid, pref: Pref, subject: &str, lead: &str, quote: Option<&str>, link: (&str, &str)) -> bool {
    if !mail::on(st) {
        return false;
    }
    let result: anyhow::Result<bool> = async {
        let Some((email, data)) = recipient(&st.db, user).await? else { return Ok(false) };
        if !allows(&data, "email", pref) {
            return Ok(false);
        }
        let token = mail_token(&st.db, user).await?;
        let unsubscribe = unsubscribe_url(st, &token, pref);
        Ok(mail::queue(st, compose(&email, subject, lead, quote, link, &unsubscribe, pref.name())).await)
    }
    .await;
    result.unwrap_or_else(|e| {
        tracing::warn!(error = %e, "couldn't queue a notification email");
        false
    })
}

/// The people who answer requests in `w`: its owners and admins.
pub async fn admins_of(db: &PgPool, w: Uuid) -> Vec<Uuid> {
    sqlx::query_scalar("SELECT user_id FROM members WHERE workspace_id = $1 AND role IN ('owner', 'admin')")
        .bind(w)
        .fetch_all(db)
        .await
        .unwrap_or_default()
}

/// `notify` for each admin of `w` (but `except`).
pub async fn notify_admins(st: &AppState, w: Uuid, except: Uuid, pref: Pref, subject: &str, lead: &str, quote: Option<&str>, link: (&str, &str)) {
    for a in admins_of(&st.db, w).await {
        if a != except {
            notify(st, a, pref, subject, lead, quote, link).await;
        }
    }
}

/// Someone joined `w` through its email domain (workspace discovery): its
/// admins hear of it.
pub async fn new_domain_member(st: &AppState, w: Uuid, user: Uuid) {
    let row: Option<(String, String, String)> = sqlx::query_as(
        "SELECT COALESCE(NULLIF(u.name, ''), u.email), u.email, w.name FROM users u, workspaces w WHERE u.user_id = $1 AND w.workspace_id = $2",
    )
    .bind(user)
    .bind(w)
    .fetch_optional(&st.db)
    .await
    .ok()
    .flatten();
    let Some((name, email, wname)) = row else { return };
    let link = format!("{}/?workspace={w}", st.config.public_url);
    notify_admins(
        st,
        w,
        user,
        Pref::NewDomainMember,
        &format!("{name} joined {wname}"),
        &format!("{name} ({email}) joined the {wname} workspace with their email domain."),
        None,
        ("Open Boards", &link),
    )
    .await;
}

fn compose(to: &str, subject: &str, lead: &str, quote: Option<&str>, link: (&str, &str), unsubscribe: &str, kind: &'static str) -> Mail {
    let footer = "You get this email because of your notification settings in Boards (Settings → Notifications).";
    let mut text = format!("{lead}\n");
    if let Some(q) = quote.filter(|q| !q.trim().is_empty()) {
        text.push_str(&format!("\n{}\n", q.lines().map(|l| format!("> {l}")).collect::<Vec<_>>().join("\n")));
    }
    text.push_str(&format!("\n{}: {}\n\n--\n{footer}\nUnsubscribe: {unsubscribe}\n", link.0, link.1));
    Mail {
        to: to.to_string(),
        subject: subject.to_string(),
        html: Some(html(&escape(lead), quote, link, footer, Some(unsubscribe))),
        text,
        unsubscribe: Some(unsubscribe.to_string()),
        kind,
        workspace: None,
    }
}

async fn name_of(db: &PgPool, user: Option<Uuid>) -> String {
    let Some(u) = user else { return "Someone".into() };
    let name: Option<String> = sqlx::query_scalar("SELECT COALESCE(NULLIF(name, ''), email) FROM users WHERE user_id = $1")
        .bind(u)
        .fetch_optional(db)
        .await
        .ok()
        .flatten();
    name.unwrap_or_else(|| "Someone".into())
}

async fn title_of(db: &PgPool, item: Option<Uuid>) -> Option<String> {
    let t: Option<String> = sqlx::query_scalar("SELECT title FROM items WHERE item_id = $1 AND deleted IS NULL")
        .bind(item?)
        .fetch_optional(db)
        .await
        .ok()
        .flatten();
    t.map(|t| if t.trim().is_empty() { "Untitled".to_string() } else { t })
}

/// What an inbox notification says, as a sentence: "Ann mentioned you in Plans".
fn sentence(reason: &str, actor: &str, place: &str) -> String {
    match reason {
        "mention" => format!("{actor} mentioned you in {place}"),
        "reply" => format!("{actor} replied in {place}"),
        "assignment" => format!("{actor} assigned you {place}"),
        _ => format!("{actor} commented in {place}"),
    }
}

type Pending = (Uuid, Uuid, Uuid, String, Option<Uuid>, Uuid, Option<Uuid>, String, Option<DateTime<Utc>>, Option<DateTime<Utc>>);

/// Turns the notifications made at least the delay before `now` (any age
/// with `immediate`) into email, then reactions, then sends the daily digests
/// due at `now`.
pub async fn run_pass(st: &AppState, now: DateTime<Utc>, immediate: bool) -> anyhow::Result<()> {
    let db = &st.db;
    let cutoff = if immediate { now + Duration::days(36500) } else { now - Duration::seconds(st.config.notify_email_delay_secs as i64) };
    let mut tx = db.begin().await?;
    let rows: Vec<Pending> = sqlx::query_as(
        "SELECT notification_id, workspace_id, user_id, reason, actor_id, item_id, board_id, excerpt, read, deleted FROM notifications
         WHERE email_state IS NULL AND created <= $1 ORDER BY created LIMIT 200 FOR UPDATE SKIP LOCKED",
    )
    .bind(cutoff)
    .fetch_all(&mut *tx)
    .await?;
    for (id, w, user, reason, actor, item, board, excerpt, read, deleted) in rows {
        let state = if read.is_some() || deleted.is_some() {
            "read"
        } else {
            match (Pref::for_reason(&reason), recipient_in(db, user, w).await?) {
                (Some(pref), Some((email, data))) if allows(&data, "email", pref) => {
                    let actor = name_of(db, actor).await;
                    let place = if reason == "assignment" {
                        title_of(db, Some(item)).await.unwrap_or_else(|| "a task".into())
                    } else {
                        title_of(db, board.or(Some(item))).await.unwrap_or_else(|| "a board".into())
                    };
                    let lead = sentence(&reason, &actor, &place);
                    let link = format!("{}/inbox/{id}?workspace={w}", st.config.public_url);
                    let token = mail_token(db, user).await?;
                    let quote = (reason != "assignment").then_some(excerpt.as_str());
                    let mail = Mail { workspace: Some(w), ..compose(&email, &lead, &lead, quote, ("Open in Boards", &link), &unsubscribe_url(st, &token, pref), pref.name()) };
                    if mail::queue(st, mail).await { "queued" } else { "not-sent" }
                }
                (Some(_), Some(_)) => "off",
                _ => "not-sent",
            }
        };
        sqlx::query("UPDATE notifications SET email_state = $2 WHERE notification_id = $1").bind(id).bind(state).execute(&mut *tx).await?;
    }
    tx.commit().await?;

    // Reactions to one's comments (email only).
    let mut tx = db.begin().await?;
    let rows: Vec<(Uuid, Uuid, Uuid, Option<Uuid>, Uuid, Option<Uuid>, String)> = sqlx::query_as(
        "SELECT event_id, user_id, workspace_id, actor_id, item_id, board_id, detail FROM mail_events
         WHERE email_state IS NULL AND created <= $1 ORDER BY created LIMIT 200 FOR UPDATE SKIP LOCKED",
    )
    .bind(cutoff)
    .fetch_all(&mut *tx)
    .await?;
    for (id, user, w, actor, item, board, emoji) in rows {
        let state = match recipient_in(db, user, w).await? {
            Some((email, data)) if allows(&data, "email", Pref::Reaction) => {
                let actor = name_of(db, actor).await;
                let place = title_of(db, board).await.unwrap_or_else(|| "a board".into());
                let lead = format!("{actor} reacted {emoji} to your comment in {place}");
                let excerpt: Option<String> = sqlx::query_scalar("SELECT data FROM items WHERE item_id = $1")
                    .bind(item)
                    .fetch_optional(db)
                    .await?
                    .map(|d: String| crate::notifications::plain_text(&transit::decode(&d)[":content"]));
                let link = match board {
                    Some(b) => format!("{}/?item={b}&workspace={w}", st.config.public_url),
                    None => format!("{}/?workspace={w}", st.config.public_url),
                };
                let token = mail_token(db, user).await?;
                let mail = Mail { workspace: Some(w), ..compose(&email, &lead, &lead, excerpt.as_deref(), ("Open in Boards", &link), &unsubscribe_url(st, &token, Pref::Reaction), "reaction") };
                if mail::queue(st, mail).await { "queued" } else { "not-sent" }
            }
            Some(_) => "off",
            None => "not-sent",
        };
        sqlx::query("UPDATE mail_events SET email_state = $2 WHERE event_id = $1").bind(id).bind(state).execute(&mut *tx).await?;
    }
    tx.commit().await?;

    digests(st, now).await
}

// ---------------------------------------------------------------------------
// The daily digest

/// The hour of the morning the digest goes out, in the person's time zone.
pub const DIGEST_HOUR: u32 = 8;

/// The digest due at `now` for someone whose clock is `gmt_offset` seconds
/// behind UTC (the browser's `getTimezoneOffset() * 60`, so New York is
/// 14400) and whose last digest went out at `last`: today's 8:00 their time,
/// once it has passed and no digest went out since. A digest covers the
/// notifications up to that time.
pub fn digest_due(now: DateTime<Utc>, gmt_offset: i32, last: Option<DateTime<Utc>>) -> Option<DateTime<Utc>> {
    let offset = Duration::seconds(-(gmt_offset as i64));
    let local_now = now + offset;
    let morning = local_now.date_naive().and_time(NaiveTime::from_hms_opt(DIGEST_HOUR, 0, 0).unwrap());
    let due_at = Utc.from_utc_datetime(&morning) - offset;
    (now >= due_at && last.is_none_or(|l| l < due_at)).then_some(due_at)
}

async fn digests(st: &AppState, now: DateTime<Utc>) -> anyhow::Result<()> {
    let db = &st.db;
    // People with unread notifications since their last digest (or a day).
    let people: Vec<(Uuid, String, String, Option<i32>, Option<DateTime<Utc>>)> = sqlx::query_as(
        "SELECT u.user_id, u.email, u.data, u.gmt_offset, u.digest_sent FROM users u
         WHERE u.idp_subject NOT LIKE 'invited:%' AND EXISTS (
             SELECT 1 FROM notifications n WHERE n.user_id = u.user_id AND n.read IS NULL AND n.deleted IS NULL
               AND n.created <= $1 AND n.created > COALESCE(u.digest_sent, $1 - interval '2 days'))",
    )
    .bind(now)
    .fetch_all(db)
    .await?;
    for (user, email, data, offset, last) in people {
        let Some(due_at) = digest_due(now, offset.unwrap_or(0), last) else { continue };
        // The unread notifications since the last digest (or a day), up to this morning's.
        let since = last.unwrap_or(due_at - Duration::days(1)).max(due_at - Duration::days(7));
        let rows: Vec<(Uuid, String, String, Option<Uuid>, Uuid, Option<Uuid>, String)> = sqlx::query_as(
            "SELECT n.workspace_id, w.name, n.reason, n.actor_id, n.item_id, n.board_id, n.excerpt FROM notifications n
             JOIN workspaces w USING (workspace_id)
             JOIN members m ON m.workspace_id = n.workspace_id AND m.user_id = n.user_id
             WHERE n.user_id = $1 AND n.read IS NULL AND n.deleted IS NULL AND n.created > $2 AND n.created <= $3
             ORDER BY w.name, n.created DESC",
        )
        .bind(user)
        .bind(since)
        .bind(due_at)
        .fetch_all(db)
        .await?;
        if rows.is_empty() {
            continue;
        }
        // Claim it (another server may be on the same pass).
        let claimed = sqlx::query("UPDATE users SET digest_sent = $3 WHERE user_id = $1 AND digest_sent IS NOT DISTINCT FROM $2")
            .bind(user)
            .bind(last)
            .bind(now)
            .execute(db)
            .await?
            .rows_affected()
            > 0;
        if !claimed || !allows(&transit::decode(&data), "email", Pref::DailyDigest) {
            continue;
        }
        let token = mail_token(db, user).await?;
        let unsubscribe = unsubscribe_url(st, &token, Pref::DailyDigest);
        let count = rows.len();
        let subject = format!("Your daily digest: {count} unread notification{}", if count == 1 { "" } else { "s" });
        let mut text = format!("Good morning! Here is what you missed in Boards.\n");
        let mut items_html = String::new();
        let mut current: Option<Uuid> = None;
        let first_workspace = rows[0].0;
        for (w, wname, reason, actor, item, board, excerpt) in rows.iter().take(50) {
            if current != Some(*w) {
                current = Some(*w);
                text.push_str(&format!("\n{wname}\n"));
                items_html.push_str(&format!(r#"<h3 style="margin:20px 0 6px;font-size:14px">{}</h3>"#, escape(wname)));
            }
            let actor = name_of(db, *actor).await;
            let place = if reason == "assignment" {
                title_of(db, Some(*item)).await.unwrap_or_else(|| "a task".into())
            } else {
                title_of(db, board.or(Some(*item))).await.unwrap_or_else(|| "a board".into())
            };
            let line = sentence(reason, &actor, &place);
            let quote: String = excerpt.chars().take(140).collect();
            text.push_str(&format!("- {line}{}\n", if quote.is_empty() { String::new() } else { format!(": \"{quote}\"") }));
            items_html.push_str(&format!(
                r#"<p style="margin:6px 0;font-size:14px;line-height:1.4">{}{}</p>"#,
                escape(&line),
                if quote.is_empty() { String::new() } else { format!(r#"<br><span style="color:#666">{}</span>"#, escape(&quote)) }
            ));
        }
        if count > 50 {
            text.push_str(&format!("\n…and {} more.\n", count - 50));
        }
        let link = format!("{}/inbox?workspace={first_workspace}", st.config.public_url);
        let footer = "You get the daily digest because of your notification settings in Boards (Settings → Notifications).";
        text.push_str(&format!("\nOpen your inbox: {link}\n\n--\n{footer}\nUnsubscribe: {unsubscribe}\n"));
        let lead = format!("Good morning! You have {count} unread notification{}.{items_html}", if count == 1 { "" } else { "s" });
        let html = html(&lead, None, ("Open your inbox", &link), footer, Some(&unsubscribe));
        mail::queue(st, Mail { to: email, subject, text, html: Some(html), unsubscribe: Some(unsubscribe), kind: "digest", workspace: Some(first_workspace) }).await;
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// Reactions (from items::write, through notifications::after_write)

/// The (user, emoji) pairs of a comment's `:reactions`.
pub fn reaction_pairs(data: &Value) -> Vec<(String, String)> {
    let mut out = vec![];
    let by_user = &data[":reactions"][":user-reactions"];
    let mut add = |user: &Value, emojis: &Value| {
        let user = user.as_str().unwrap_or("").to_string();
        let list = emojis["#set"].as_array().or_else(|| emojis.as_array());
        for e in list.into_iter().flatten() {
            if let Some(e) = e.as_str() {
                out.push((user.clone(), e.to_string()));
            }
        }
    };
    match by_user {
        Value::Object(m) => {
            for (k, v) in m {
                add(&Value::String(k.trim_matches('"').to_string()), v);
            }
        }
        // A map with non-string keys: `{"#cmap": [k, v, k, v…]}`.
        v => {
            if let Some(list) = v["#cmap"].as_array() {
                for pair in list.chunks(2) {
                    if let [k, v] = pair {
                        add(k, v);
                    }
                }
            }
        }
    }
    out
}

/// Records, for email, the reactions `actor` added to someone else's comment.
pub async fn after_comment_write(db: &PgPool, workspace: Uuid, actor: Uuid, comment: Uuid, board: Option<Uuid>, data: &Value, old: Option<&Value>) {
    let Some(author) = data[":user-id"].as_str().and_then(|s| Uuid::parse_str(s).ok()) else { return };
    // With email off, nothing reads them.
    if author == actor || !mail::is_on() {
        return;
    }
    let before = old.map(reaction_pairs).unwrap_or_default();
    let me = actor.to_string();
    for (user, emoji) in reaction_pairs(data) {
        if user == me && !before.contains(&(user.clone(), emoji.clone())) {
            let _ = sqlx::query("INSERT INTO mail_events (event_id, user_id, kind, workspace_id, actor_id, item_id, board_id, detail) VALUES ($1, $2, 'reaction', $3, $4, $5, $6, $7)")
                .bind(Uuid::new_v4())
                .bind(author)
                .bind(workspace)
                .bind(actor)
                .bind(comment)
                .bind(board)
                .bind(emoji.trim_start_matches(':'))
                .execute(db)
                .await;
        }
    }
}

// ---------------------------------------------------------------------------
// Unsubscribing

#[derive(Deserialize)]
pub struct UnsubscribeQuery {
    #[serde(rename = "type")]
    kind: Option<String>,
}

fn page(body: String) -> Response {
    (
        [(header::CACHE_CONTROL, "no-store"), (header::X_FRAME_OPTIONS, "DENY")],
        Html(format!(
            r#"<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Email notifications</title></head>
<body style="font-family:system-ui,sans-serif;max-width:480px;margin:64px auto;padding:0 16px;color:#1d1d22">{body}</body></html>"#
        )),
    )
        .into_response()
}

fn label(pref: Option<Pref>) -> &'static str {
    match pref {
        Some(Pref::Comment) => "comment",
        Some(Pref::Mention) => "mention",
        Some(Pref::Reaction) => "reaction",
        Some(Pref::Assigned) => "assignment",
        Some(Pref::DailyDigest) => "daily digest",
        Some(Pref::FileInvite) => "file invitation",
        Some(Pref::FileAccessRequest) => "file access request",
        Some(Pref::RoleRequest) => "editor role request",
        Some(Pref::NewDomainMember) => "new member",
        None => "notification",
    }
}

/// `GET /unsubscribe/{token}?type=`: asks to confirm (a link checker opening
/// the link changes nothing).
pub async fn unsubscribe_page(State(st): State<AppState>, Path(token): Path<String>, Query(q): Query<UnsubscribeQuery>) -> Response {
    let known: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM users WHERE mail_token = $1)")
        .bind(&token)
        .fetch_one(&st.db)
        .await
        .unwrap_or(false);
    if !known {
        return page("<h1 style=\"font-size:20px\">This link no longer works</h1>".into());
    }
    let pref = q.kind.as_deref().and_then(Pref::parse);
    let query = pref.map(|p| format!("?type={}", p.name())).unwrap_or_default();
    page(format!(
        r#"<h1 style="font-size:20px">Stop {} emails?</h1><p>You can turn them on again in Boards, in Settings → Notifications.</p>
<form method="post" action="/unsubscribe/{}{}"><button style="padding:8px 16px;border-radius:8px;border:0;background:#6e56cf;color:#fff;font-weight:600;cursor:pointer">Unsubscribe</button></form>"#,
        label(pref),
        escape(&token),
        escape(&query)
    ))
}

/// `POST /unsubscribe/{token}?type=` (the page's button, or a mail client's
/// one-click unsubscribe): turns that type's email off, or all email
/// notifications without a type.
pub async fn unsubscribe(State(st): State<AppState>, Path(token): Path<String>, Query(q): Query<UnsubscribeQuery>) -> Response {
    let pref = q.kind.as_deref().and_then(Pref::parse);
    let path: Vec<&str> = match pref {
        Some(_) => vec![":notifications", ":settings", ":email"],
        None => vec![":notifications", ":channels"],
    };
    let key = match pref {
        Some(p) => p.key(),
        None => ":email".to_string(),
    };
    let done: anyhow::Result<Option<Uuid>> = async {
        let mut tx = st.db.begin().await?;
        let row: Option<(Uuid, String)> = sqlx::query_as("SELECT user_id, data FROM users WHERE mail_token = $1 FOR UPDATE")
            .bind(&token)
            .fetch_optional(&mut *tx)
            .await?;
        let Some((user, data)) = row else { return Ok(None) };
        let mut data = transit::decode(&data);
        if !data.is_object() {
            data = json!({});
        }
        let mut slot = &mut data;
        for k in path {
            if !slot[k].is_object() {
                slot[k] = json!({});
            }
            slot = &mut slot[k];
        }
        slot[&key] = Value::Bool(false);
        sqlx::query("UPDATE users SET data = $2 WHERE user_id = $1").bind(user).bind(transit::encode(&data)).execute(&mut *tx).await?;
        tx.commit().await?;
        Ok(Some(user))
    }
    .await;
    match done {
        Ok(Some(user)) => {
            crate::account_events::user_changed(&st.hub, user);
            page(format!(
                r#"<h1 style="font-size:20px">You're unsubscribed</h1><p>You won't get {} emails any more. You can turn them on again in Boards, in Settings → Notifications.</p>"#,
                label(pref)
            ))
        }
        Ok(None) => page("<h1 style=\"font-size:20px\">This link no longer works</h1>".into()),
        Err(e) => {
            tracing::warn!(error = %e, "unsubscribe failed");
            (axum::http::StatusCode::INTERNAL_SERVER_ERROR, "Something went wrong").into_response()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn email(data: Value, pref: Pref) -> bool {
        allows(&data, "email", pref)
    }

    #[test]
    fn defaults_follow_the_original() {
        let none = json!({});
        let on: Vec<&str> = Pref::ALL.into_iter().filter(|p| email(none.clone(), *p)).map(Pref::name).collect();
        assert_eq!(on, vec!["comment", "mention", "daily-digest", "file-invite", "file-access-request", "role-request", "new-domain-member"]);
    }

    #[test]
    fn settings_and_the_channel() {
        let d = json!({":notifications": {":settings": {":email": {":notifications.preference/assigned": true, ":notifications.preference/mention": false, ":notifications.preference/reaction": true}}}});
        assert!(email(d.clone(), Pref::Assigned));
        assert!(!email(d.clone(), Pref::Mention));
        assert!(email(d.clone(), Pref::Reaction));
        assert!(email(d, Pref::Comment));
        let off = json!({":notifications": {":channels": {":email": false}, ":settings": {":email": {":notifications.preference/assigned": true}}}});
        assert!(Pref::ALL.into_iter().all(|p| !email(off.clone(), p)));
    }

    #[test]
    fn legacy_settings_count_until_a_type_is_set() {
        let urgent = json!({":email-marketing": {":frequency": ":urgent", ":daily-digest": false, ":notify-domain-join": false}});
        assert!(!email(urgent.clone(), Pref::Comment));
        assert!(email(urgent.clone(), Pref::Mention));
        assert!(!email(urgent.clone(), Pref::DailyDigest));
        assert!(!email(urgent.clone(), Pref::NewDomainMember));
        let mut set = urgent.clone();
        set[":notifications"] = json!({":settings": {":email": {":notifications.preference/comment": true}}});
        assert!(email(set, Pref::Comment));
    }

    #[test]
    fn the_digest_is_due_at_eight_local_once_a_day() {
        let at = |s: &str| DateTime::parse_from_rfc3339(s).unwrap().with_timezone(&Utc);
        // New York in summer: UTC-4, getTimezoneOffset() = 240 minutes.
        let ny = 240 * 60;
        assert_eq!(digest_due(at("2026-10-07T11:59:00Z"), ny, None), None);
        assert_eq!(digest_due(at("2026-10-07T12:00:00Z"), ny, None), Some(at("2026-10-07T12:00:00Z")));
        assert_eq!(digest_due(at("2026-10-07T20:00:00Z"), ny, Some(at("2026-10-07T12:05:00Z"))), None);
        assert_eq!(digest_due(at("2026-10-08T12:01:00Z"), ny, Some(at("2026-10-07T12:05:00Z"))), Some(at("2026-10-08T12:00:00Z")));
        // Tokyo, UTC+9: 8:00 there is 23:00 UTC the day before.
        assert_eq!(digest_due(at("2026-10-06T23:00:00Z"), -9 * 3600, Some(at("2026-10-05T23:10:00Z"))), Some(at("2026-10-06T23:00:00Z")));
    }

    #[test]
    fn reactions_by_user() {
        let d = json!({":reactions": {":user-reactions": {"0b5c": {"#set": [":+1:", "🎉"]}}}});
        assert_eq!(reaction_pairs(&d), vec![("0b5c".into(), ":+1:".into()), ("0b5c".into(), "🎉".into())]);
    }
}

//! The workspace's people beyond its member list: pending invitations
//! (resend, revoke, expired ones) and guests (people outside the workspace
//! who have boards shared with them). Original: settings.people.invite.state
//! and workspace.state.guests.
//!
//! - `workspace.get-pending-invitations {workspace-id}` → `[{invitation-id,
//!   email, role, created, expired?, invited-by, created-by-user-id}]`
//!   (admins, or editors where they may invite: their own).
//! - `workspace.resend-invitation {invitation-id}`: a new link (the old one
//!   stops working), emailed again; for an expired one too. → `{invite-url,
//!   emailed}`. `workspace.revoke-invitation {invitation-id}` (also the
//!   original's `invite-id`) removes it. Admins, and whoever sent it.
//! - `guests.list {workspace-id}` (admins) → `[{user-id, email, name,
//!   invited? (no account yet), shared-items [{item-id, title, item-type,
//!   role, via}]}]`.
//! - `guests.promote {workspace-id, user-id, role}`: makes a guest a member
//!   (admin, member, commenter or viewer). `guests.remove {workspace-id,
//!   user-id}`: takes back what was shared with them in the workspace.

use std::time::Duration;

use axum::http::StatusCode;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// How long an invitation link works.
pub const INVITATION_DAYS: i32 = 14;

pub fn handles(action: &str) -> bool {
    matches!(
        action,
        "workspace.get-pending-invitations" | "workspace.resend-invitation" | "workspace.revoke-invitation"
            | "guests.list" | "guests.promote" | "guests.remove"
            | "account.list-invitations" | "account.accept-invitation" | "account.decline-invitation"
    )
}

fn uuid_param(p: &Value, keys: &[&str]) -> ApiResult<Uuid> {
    keys.iter()
        .find_map(|k| p.get(*k).and_then(Value::as_str).and_then(|s| Uuid::parse_str(s).ok()))
        .ok_or_else(|| ApiError::BadRequest(format!("{} is required", keys[0])))
}

/// Emails an invitation link (when email is set up). Whether it went.
pub async fn email_invitation(st: &AppState, by: Uuid, w: Uuid, email: &str, url: &str) -> ApiResult<bool> {
    if !crate::mail::on(st) {
        return Ok(false);
    }
    let (inviter, wname): (String, String) =
        sqlx::query_as("SELECT u.name, w.name FROM users u, workspaces w WHERE u.user_id = $1 AND w.workspace_id = $2")
            .bind(by)
            .bind(w)
            .fetch_one(&st.db)
            .await?;
    let text = format!("{inviter} invited you to the {wname} workspace on Boards.\n\nJoin here:\n{url}\n\nThe link works for {INVITATION_DAYS} days.");
    let mail = crate::mail::Mail {
        workspace: Some(w),
        ..crate::mail::Mail::plain(email, &format!("{inviter} invited you to {wname} on Boards"), &text, "other")
    };
    Ok(crate::mail::queue(st, mail).await)
}

/// The workspace of invitation `id` and who sent it; the caller must be an
/// admin there, or its sender.
async fn invitation_for_change(st: &AppState, user: &CurrentUser, id: Uuid) -> ApiResult<(Uuid, String, Option<Uuid>)> {
    let row: Option<(Uuid, String, Option<Uuid>)> =
        sqlx::query_as("SELECT workspace_id, email, invited_by FROM invitations WHERE invitation_id = $1 AND accepted IS NULL AND revoked IS NULL")
            .bind(id)
            .fetch_optional(&st.db)
            .await?;
    let (w, email, by) = row.ok_or_else(|| ApiError::NotFound("invitation".into()))?;
    let role = ws::require(&st.db, w, user, Role::Viewer).await?;
    if role < Role::Admin && by != Some(user.user_id) {
        return Err(ApiError::Forbidden("only admins and whoever sent it can change an invitation".into()));
    }
    Ok((w, email, by))
}

/// Users outside workspace `w` (not members) who have something in it
/// shared with them, directly or by opening it by its public access.
const GUESTS: &str = "
    SELECT s.grantee_id AS user_id, s.item_id, s.role, 'user' AS via FROM shares s JOIN items i USING (item_id)
     WHERE i.workspace_id = $1 AND i.deleted IS NULL AND s.grantee_kind = 'user'
    UNION ALL
    SELECT v.user_id, v.item_id, CASE p.access WHEN 'readwrite' THEN 'member' WHEN 'comment' THEN 'commenter' ELSE 'viewer' END,
           'link' AS via FROM public_visits v JOIN item_public p USING (item_id) JOIN items i USING (item_id)
     WHERE i.workspace_id = $1 AND i.deleted IS NULL AND p.access <> 'disabled'";

async fn is_guest(st: &AppState, w: Uuid, user: Uuid) -> ApiResult<bool> {
    Ok(sqlx::query_scalar(&format!(
        "SELECT EXISTS (SELECT 1 FROM ({GUESTS}) g WHERE g.user_id = $2
           AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = $1 AND m.user_id = $2))"
    ))
    .bind(w)
    .bind(user)
    .fetch_one(&st.db)
    .await?)
}

/// SQL: the open invitations addressed to an email of account $1 (its
/// default email or a verified one), to workspaces it isn't in.
const MY_INVITATIONS: &str = "
    SELECT i.invitation_id FROM invitations i JOIN workspaces w USING (workspace_id)
     WHERE i.accepted IS NULL AND i.revoked IS NULL AND i.created > now() - make_interval(days => 14)
       AND w.deleted IS NULL
       AND lower(i.email) IN (SELECT lower(email) FROM users WHERE user_id = $1
                              UNION SELECT lower(email) FROM user_emails WHERE user_id = $1 AND verified IS NOT NULL)
       AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = i.workspace_id AND m.user_id = $1)";

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    if action.starts_with("account.") && (user.visitor || user.token_workspace.is_some()) {
        return Err(ApiError::Forbidden("sign in to see your invitations".into()));
    }
    Ok(match action {
        "account.list-invitations" => {
            // Invitations to the account's emails: joined from the workspace menu
            // without the link (the email shows they are the person invited).
            let rows: Vec<(Uuid, Uuid, String, String, Option<String>, chrono::DateTime<chrono::Utc>)> = sqlx::query_as(&format!(
                "SELECT i.invitation_id, i.workspace_id, w.name, i.role, u.name, i.created
                   FROM invitations i JOIN workspaces w USING (workspace_id) LEFT JOIN users u ON u.user_id = i.invited_by
                  WHERE i.invitation_id IN ({MY_INVITATIONS}) ORDER BY i.created DESC"
            ))
            .bind(me)
            .fetch_all(db)
            .await?;
            json!(rows
                .into_iter()
                .map(|(id, w, name, role, by, created)| json!({
                    "invitation-id": id, "workspace-id": w, "workspace-name": name, "role": role,
                    "invited-by": by, "created": created }))
                .collect::<Vec<_>>())
        }
        "account.accept-invitation" => {
            let id = uuid_param(p, &["invitation-id"])?;
            let mut tx = db.begin().await?;
            let row: Option<(Uuid, String)> = sqlx::query_as(&format!(
                "UPDATE invitations SET accepted = now() WHERE invitation_id = $2 AND invitation_id IN ({MY_INVITATIONS})
                 RETURNING workspace_id, role"
            ))
            .bind(me)
            .bind(id)
            .fetch_optional(&mut *tx)
            .await?;
            let (w, role) = row.ok_or_else(|| ApiError::NotFound("invitation".into()))?;
            // Viewers and commenters are free; an editor needs a seat (unless a member already).
            let already: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM members WHERE workspace_id = $1 AND user_id = $2)")
                .bind(w)
                .bind(me)
                .fetch_one(&mut *tx)
                .await?;
            if !already {
                crate::billing::seat_guard(st, &mut tx, w, me, Role::parse(&role)?).await?;
            }
            sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, $3) ON CONFLICT (workspace_id, user_id) DO NOTHING")
                .bind(w)
                .bind(me)
                .bind(role)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, w, &[me]);
            json!({ "workspace-id": w })
        }
        "account.decline-invitation" => {
            let id = uuid_param(p, &["invitation-id"])?;
            let n = sqlx::query(&format!("UPDATE invitations SET revoked = now() WHERE invitation_id = $2 AND invitation_id IN ({MY_INVITATIONS})"))
                .bind(me)
                .bind(id)
                .execute(db)
                .await?
                .rows_affected();
            if n == 0 {
                return Err(ApiError::NotFound("invitation".into()));
            }
            json!({})
        }
        "workspace.get-pending-invitations" => {
            let w = uuid_param(p, &["workspace-id"])?;
            let role = ws::require(db, w, user, Role::Viewer).await?;
            let admin = role >= Role::Admin;
            if !admin && ws::settings(db, w).await?.admin_only_invites {
                return Err(ApiError::Forbidden("needs the admin role".into()));
            }
            #[allow(clippy::type_complexity)]
            let rows: Vec<(Uuid, String, String, chrono::DateTime<chrono::Utc>, bool, Option<Uuid>, Option<String>)> = sqlx::query_as(
                "SELECT i.invitation_id, i.email, i.role, i.created, i.created < now() - make_interval(days => $2),
                        i.invited_by, u.name
                 FROM invitations i LEFT JOIN users u ON u.user_id = i.invited_by
                 WHERE i.workspace_id = $1 AND i.accepted IS NULL AND i.revoked IS NULL AND ($3 OR i.invited_by = $4)
                 ORDER BY i.created",
            )
            .bind(w)
            .bind(INVITATION_DAYS)
            .bind(admin)
            .bind(me)
            .fetch_all(db)
            .await?;
            json!(rows
                .into_iter()
                .map(|(id, email, role, created, expired, by, by_name)| json!({
                    "invitation-id": id, "invite-id": id, "email": email, "role": role, "created": created,
                    "expired?": expired, "created-by-user-id": by, "invited-by": by_name,
                }))
                .collect::<Vec<_>>())
        }
        "workspace.resend-invitation" => {
            let id = uuid_param(p, &["invitation-id", "invite-id"])?;
            if !st.limiter.allow(&format!("resend-invite:{me}"), 20, Duration::from_secs(3600)).await {
                return Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many invitations resent. Try again later.".into()));
            }
            let (w, email, _) = invitation_for_change(st, user, id).await?;
            crate::billing::check_can_add_member(st, w).await?;
            let token = new_secret();
            sqlx::query("UPDATE invitations SET token_hash = $2, created = now() WHERE invitation_id = $1")
                .bind(id)
                .bind(hash_secret(&token))
                .execute(db)
                .await?;
            let url = format!("{}/invite/{}", st.config.public_url, token);
            let emailed = email_invitation(st, me, w, &email, &url).await?;
            json!({ "invite-url": url, "emailed": emailed })
        }
        "workspace.revoke-invitation" => {
            let id = uuid_param(p, &["invitation-id", "invite-id"])?;
            invitation_for_change(st, user, id).await?;
            sqlx::query("UPDATE invitations SET revoked = now() WHERE invitation_id = $1").bind(id).execute(db).await?;
            json!({})
        }
        "guests.list" => {
            let w = uuid_param(p, &["workspace-id"])?;
            ws::require(db, w, user, Role::Admin).await?;
            #[allow(clippy::type_complexity)]
            let rows: Vec<(Uuid, String, String, bool, Uuid, String, String, String, String)> = sqlx::query_as(&format!(
                "SELECT g.user_id, u.email, u.name, u.idp_subject LIKE 'invited:%', g.item_id, i.title, i.item_type, g.role, g.via
                 FROM ({GUESTS}) g JOIN users u USING (user_id) JOIN items i USING (item_id)
                 WHERE NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = $1 AND m.user_id = g.user_id)
                 ORDER BY lower(u.email), i.title"
            ))
            .bind(w)
            .fetch_all(db)
            .await?;
            let mut guests: Vec<Value> = vec![];
            for (id, email, name, invited, item, title, item_type, role, via) in rows {
                let shared = json!({"item-id": item, "title": if title.trim().is_empty() { "Untitled".into() } else { title },
                                    "item-type": item_type, "role": if role == "member" { "editor" } else { role.as_str() }, "via": via});
                match guests.last_mut() {
                    Some(g) if g["user-id"] == json!(id) => g["shared-items"].as_array_mut().unwrap().push(shared),
                    _ => guests.push(json!({"user-id": id, "email": email, "name": name, "invited?": invited, "shared-items": [shared]})),
                }
            }
            json!(guests)
        }
        "guests.promote" => {
            let w = uuid_param(p, &["workspace-id"])?;
            let mine = ws::require(db, w, user, Role::Admin).await?;
            let target = uuid_param(p, &["user-id"])?;
            let role = Role::parse(p["role"].as_str().unwrap_or("member"))?;
            if role > mine.min(Role::Admin) {
                return Err(ApiError::Forbidden(format!("you can't make someone {}", role.as_str())));
            }
            if !is_guest(st, w, target).await? {
                return Err(ApiError::NotFound("guest".into()));
            }
            let placeholder: bool = sqlx::query_scalar("SELECT idp_subject LIKE 'invited:%' FROM users WHERE user_id = $1").bind(target).fetch_one(db).await?;
            if placeholder {
                return Err(ApiError::BadRequest("they haven't signed up yet: invite them to the workspace instead".into()));
            }
            let mut tx = db.begin().await?;
            crate::billing::seat_guard(st, &mut tx, w, target, role).await?;
            sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
                .bind(w)
                .bind(target)
                .bind(role.as_str())
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, w, &[target]);
            json!({ "user-id": target, "role": role.as_str() })
        }
        "guests.remove" => {
            let w = uuid_param(p, &["workspace-id"])?;
            ws::require(db, w, user, Role::Admin).await?;
            let target = uuid_param(p, &["user-id"])?;
            if !is_guest(st, w, target).await? {
                return Err(ApiError::NotFound("guest".into()));
            }
            let mut tx = db.begin().await?;
            sqlx::query(
                "DELETE FROM shares s USING items i WHERE s.item_id = i.item_id AND i.workspace_id = $1
                   AND s.grantee_kind = 'user' AND s.grantee_id = $2",
            )
            .bind(w)
            .bind(target)
            .execute(&mut *tx)
            .await?;
            sqlx::query(
                "DELETE FROM public_visits v USING items i
                 WHERE v.item_id = i.item_id AND i.workspace_id = $1 AND v.user_id = $2",
            )
            .bind(w)
            .bind(target)
            .execute(&mut *tx)
            .await?;
            tx.commit().await?;
            crate::account_events::members_changed(&st.hub, w, &[target]);
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

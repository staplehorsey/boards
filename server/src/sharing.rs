//! Sharing boards and folders: with a person (by email; they become a guest
//! if they aren't a member), a team, or anyone with the link. A share gives
//! `viewer`, `commenter` (comments only) or `member` (can edit) access to the item and everything inside
//! it.
//!
//! Anonymous visitors of a link (visitors.rs) view what it shares, or get
//! its access when the link allows them (`allow-anonymous`).
//!
//! Access to an item is the best of: the caller's workspace role, and any
//! share on the item or an ancestor that reaches them (directly, through a
//! team, or through a link they've opened).

use axum::http::StatusCode;
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// The ids of `item` and its ancestors, nearest first.
pub(crate) async fn lineage(db: &PgPool, item: Uuid) -> ApiResult<Vec<Uuid>> {
    Ok(sqlx::query_scalar(
        "WITH RECURSIVE up(item_id, parent_id, depth) AS (
             SELECT item_id, parent_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, i.parent_id, up.depth + 1 FROM items i JOIN up ON i.item_id = up.parent_id WHERE up.depth < 64)
         SELECT item_id FROM up ORDER BY depth",
    )
    .bind(item)
    .fetch_all(db)
    .await?)
}

/// The lineage (as `lineage` gives it) of each of `items`, in one query.
pub(crate) async fn lineages<'e>(db: impl sqlx::PgExecutor<'e>, items: &[Uuid]) -> ApiResult<std::collections::HashMap<Uuid, Vec<Uuid>>> {
    let rows: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "WITH RECURSIVE up(start, item_id, parent_id, depth) AS (
             SELECT item_id, item_id, parent_id, 0 FROM items WHERE item_id = ANY($1)
             UNION ALL
             SELECT up.start, i.item_id, i.parent_id, up.depth + 1 FROM items i JOIN up ON i.item_id = up.parent_id WHERE up.depth < 64)
         SELECT start, item_id FROM up ORDER BY start, depth",
    )
    .bind(items)
    .fetch_all(db)
    .await?;
    let mut out: std::collections::HashMap<Uuid, Vec<Uuid>> = std::collections::HashMap::new();
    for (start, id) in rows {
        out.entry(start).or_default().push(id);
    }
    Ok(out)
}

/// The access `user` has to `item` through shares (not workspace roles). A
/// visitor (visitors.rs) is reached only by links, and only as a viewer
/// unless the link allows anonymous visitors its access.
async fn shared_role(db: &PgPool, item: Uuid, user: &CurrentUser) -> ApiResult<Option<Role>> {
    let ids = lineage(db, item).await?;
    let rows: Vec<(String, String, bool)> = sqlx::query_as(
        "SELECT s.role, s.grantee_kind, s.allow_anonymous FROM shares s
         WHERE s.item_id = ANY($1) AND (
             (s.grantee_kind = 'user' AND s.grantee_id = $2)
          OR (s.grantee_kind = 'team' AND EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = s.grantee_id AND tm.user_id = $2))
          OR (s.grantee_kind = 'link' AND EXISTS (SELECT 1 FROM share_visits v WHERE v.share_id = s.share_id AND v.user_id = $2)
              -- Links work only while the workspace allows public link access.
              AND EXISTS (SELECT 1 FROM items i JOIN workspaces w USING (workspace_id) WHERE i.item_id = s.item_id AND w.external_links)))",
    )
    .bind(&ids)
    .bind(user.user_id)
    .fetch_all(db)
    .await?;
    Ok(rows.iter().filter_map(|(role, kind, anonymous)| link_role(user.visitor, role, kind, *anonymous)).max())
}

/// What one share gives: a visitor gets nothing but links, as a viewer
/// unless the link allows anonymous visitors more.
fn link_role(visitor: bool, role: &str, kind: &str, allow_anonymous: bool) -> Option<Role> {
    let role = Role::parse(role).ok()?;
    match (visitor, kind) {
        (false, _) => Some(role),
        (true, "link") if allow_anonymous => Some(role),
        (true, "link") => Some(role.min(Role::Viewer)),
        (true, _) => None,
    }
}

/// The caller's access to `item`: workspace role or shares, whichever is
/// higher. Fails below `min`.
pub async fn require_item(st: &AppState, item: &Item, user: &CurrentUser, min: Role) -> ApiResult<Role> {
    if user.token_workspace.is_some_and(|w| w != item.workspace_id) {
        return Err(ApiError::Forbidden("token is for another workspace".into()));
    }
    // A visitor is never a member (visitors.rs).
    let mut by_role = if user.visitor { None } else { ws::role(&st.db, item.workspace_id, user.user_id).await? };
    // What's in a private team the user isn't in is theirs only by a share.
    if by_role.is_some() && crate::teams::hidden_items(&st.db, item.workspace_id, user.user_id).await?.contains(&item.item_id) {
        by_role = None;
    }
    let mut by_share = shared_role(&st.db, item.item_id, user).await?;
    // A workspace that shares nothing outside itself has no guests.
    if by_role.is_none() && by_share.is_some() && ws::settings(&st.db, item.workspace_id).await?.prevent_external_sharing {
        by_share = None;
    }
    match by_role.max(by_share) {
        Some(r) if r >= min => Ok(r),
        Some(_) => Err(ApiError::Forbidden(format!("needs {} access", min.as_str()))),
        None => Err(ApiError::Forbidden("this hasn't been shared with you".into())),
    }
}

/// `item` and everything inside it (for a guest's view of a shared board or
/// folder).
pub async fn subtree(db: &PgPool, item: Uuid) -> ApiResult<Vec<Item>> {
    Ok(sqlx::query_as(
        "WITH RECURSIVE down(item_id, depth) AS (
             SELECT item_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id WHERE down.depth < 64)
         SELECT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
         FROM items i JOIN down USING (item_id) ORDER BY i.stag",
    )
    .bind(item)
    .fetch_all(db)
    .await?)
}

/// What in `item` (and it) changed after stag `since`.
pub async fn subtree_since(db: &PgPool, item: Uuid, since: i64) -> ApiResult<Vec<Item>> {
    Ok(sqlx::query_as(
        "WITH RECURSIVE down(item_id, depth) AS (
             SELECT item_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id WHERE down.depth < 64)
         SELECT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
         FROM items i JOIN down USING (item_id) WHERE i.stag > $2 ORDER BY i.stag",
    )
    .bind(item)
    .bind(since)
    .fetch_all(db)
    .await?)
}

/// Whether `item_id` is `root` or inside it.
pub async fn is_within(db: &PgPool, item_id: Uuid, root: Uuid) -> ApiResult<bool> {
    Ok(lineage(db, item_id).await?.contains(&root))
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn share_role(p: &Value) -> ApiResult<Role> {
    match p.get("role").and_then(Value::as_str).unwrap_or("viewer") {
        "viewer" => Ok(Role::Viewer),
        "commenter" => Ok(Role::Commenter),
        "member" | "editor" => Ok(Role::Member),
        other => Err(ApiError::BadRequest(format!("a share's role is viewer, commenter or editor, not {other}"))),
    }
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let me = user.user_id;
    Ok(match action {
        "items.share" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            if !matches!(item.item_type.as_str(), "file" | "folder") {
                return Err(ApiError::BadRequest("only boards and folders can be shared".into()));
            }
            // Editors of the item may share it, up to their own access.
            let mine = require_item(st, &item, user, Role::Member).await?;
            let role = share_role(p)?.min(mine);
            let share_id = Uuid::new_v4();
            let internal_only = ws::settings(db, item.workspace_id).await?.prevent_external_sharing;
            let outside = || {
                ApiError::Coded(StatusCode::FORBIDDEN, "external-sharing-disabled", "This workspace doesn't share outside itself.".into())
            };
            if internal_only && p.get("email").and_then(Value::as_str).is_none() && p.get("team-id").and_then(Value::as_str).is_none() {
                return Err(outside());
            }
            if let Some(email) = p.get("email").and_then(Value::as_str) {
                let email = email.trim().to_lowercase();
                if !email.contains('@') {
                    return Err(ApiError::BadRequest("bad email".into()));
                }
                // The account with that email, or a placeholder it takes over
                // when they sign up.
                let existing: Option<Uuid> = sqlx::query_scalar(
                    "SELECT user_id FROM users WHERE lower(email) = $1 ORDER BY idp_subject LIKE 'invited:%', created LIMIT 1",
                )
                .bind(&email)
                .fetch_optional(db)
                .await?;
                if internal_only && !matches!(existing, Some(u) if ws::role(db, item.workspace_id, u).await?.is_some()) {
                    return Err(outside());
                }
                let grantee = match existing {
                    Some(u) => u,
                    None => sqlx::query_scalar(
                        "INSERT INTO users (user_id, idp_subject, email) VALUES ($1, 'invited:' || $2, $2) RETURNING user_id",
                    )
                    .bind(Uuid::new_v4())
                    .bind(&email)
                    .fetch_one(db)
                    .await?,
                };
                sqlx::query(
                    "INSERT INTO shares (share_id, item_id, grantee_kind, grantee_id, role, created_by) VALUES ($1, $2, 'user', $3, $4, $5)
                     ON CONFLICT (item_id, grantee_kind, grantee_id) WHERE grantee_id IS NOT NULL DO UPDATE SET role = EXCLUDED.role",
                )
                .bind(share_id)
                .bind(item.item_id)
                .bind(grantee)
                .bind(role.as_str())
                .bind(me)
                .execute(db)
                .await?;
                let url = format!("{}/?item={}", st.config.public_url, item.item_id);
                // The person hears of it by email (a file invitation), unless it's themselves.
                if grantee != me {
                    let inviter: String = sqlx::query_scalar("SELECT COALESCE(NULLIF(name, ''), email) FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
                    let title = if item.title.trim().is_empty() { "Untitled".to_string() } else { item.title.clone() };
                    let what = if item.item_type == "folder" { "a folder" } else { "a board" };
                    crate::notify_mail::notify(
                        st,
                        grantee,
                        crate::notify_mail::Pref::FileInvite,
                        &format!("{inviter} shared {title} with you"),
                        &format!("{inviter} shared {what} with you on Boards: {title}."),
                        p.get("message").and_then(Value::as_str),
                        ("Open", &url),
                    )
                    .await;
                }
                json!({ "share-id": share_id, "url": url })
            } else if let Some(team) = p.get("team-id").and_then(Value::as_str).and_then(|t| t.parse::<Uuid>().ok()) {
                let tw: Uuid = sqlx::query_scalar("SELECT workspace_id FROM teams WHERE team_id = $1")
                    .bind(team)
                    .fetch_optional(db)
                    .await?
                    .ok_or_else(|| ApiError::NotFound("team".into()))?;
                if tw != item.workspace_id {
                    return Err(ApiError::BadRequest("the team is in another workspace".into()));
                }
                sqlx::query(
                    "INSERT INTO shares (share_id, item_id, grantee_kind, grantee_id, role, created_by) VALUES ($1, $2, 'team', $3, $4, $5)
                     ON CONFLICT (item_id, grantee_kind, grantee_id) WHERE grantee_id IS NOT NULL DO UPDATE SET role = EXCLUDED.role",
                )
                .bind(share_id)
                .bind(item.item_id)
                .bind(team)
                .bind(role.as_str())
                .bind(me)
                .execute(db)
                .await?;
                json!({ "share-id": share_id })
            } else {
                // A link share, optionally behind a password; not where the
                // workspace turned public link access off.
                if !links_allowed(db, item.workspace_id).await? {
                    return Err(links_disabled());
                }
                let secret = new_secret();
                let password = match p.get("password").and_then(Value::as_str).filter(|s| !s.is_empty()) {
                    Some(pw) => Some(crate::accounts::hash_password(pw).await?),
                    None => None,
                };
                // Anonymous visitors only view, unless the link allows them its access
                // (the original's "Allow anonymous comments (and edits)").
                let anonymous = p.get("allow-anonymous").and_then(Value::as_bool).unwrap_or(false);
                sqlx::query(
                    "INSERT INTO shares (share_id, item_id, grantee_kind, link_hash, link_token, role, created_by, password_hash, allow_anonymous)
                     VALUES ($1, $2, 'link', $3, $4, $5, $6, $7, $8)",
                )
                .bind(share_id)
                .bind(item.item_id)
                .bind(hash_secret(&secret))
                .bind(link_token::seal(&secret))
                .bind(role.as_str())
                .bind(me)
                .bind(&password)
                .bind(anonymous)
                .execute(db)
                .await?;
                json!({ "share-id": share_id, "url": format!("{}/share/{}", st.config.public_url, secret), "token": secret,
                        "password?": password.is_some(), "allow-anonymous?": anonymous })
            }
        }
        "items.list-shares" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            let mine = require_item(st, &item, user, Role::Viewer).await?;
            // A link's address is for those who may share the item.
            let editor = mine >= Role::Member;
            let rows: Vec<(Uuid, String, Option<Uuid>, String, Option<String>, Option<String>, bool, bool, Option<String>)> = sqlx::query_as(
                "SELECT s.share_id, s.grantee_kind, s.grantee_id, s.role, u.email, t.name, s.password_hash IS NOT NULL,
                        s.allow_anonymous, s.link_token FROM shares s
                 LEFT JOIN users u ON s.grantee_kind = 'user' AND u.user_id = s.grantee_id
                 LEFT JOIN teams t ON s.grantee_kind = 'team' AND t.team_id = s.grantee_id
                 WHERE s.item_id = $1 ORDER BY s.created",
            )
            .bind(item.item_id)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, kind, grantee, role, email, team, password, anonymous, token)| {
                let token = token.filter(|_| editor).and_then(|t| link_token::open(&t));
                json!({
                "share-id": id, "kind": kind, "grantee-id": grantee, "role": match role.as_str() { "member" => "editor", "commenter" => "commenter", _ => "viewer" },
                "email": email, "team-name": team, "password?": password, "allow-anonymous?": anonymous,
                "url": token.as_ref().map(|t| format!("{}/share/{t}", st.config.public_url)), "token": token })
            }).collect::<Vec<_>>())
        }
        "items.set-share-password" => {
            // Puts a password on a link share, or (without `password`) takes it off.
            // People who unlocked it with the old password have to enter the new one.
            let share: Uuid = get(p, "share-id")?;
            let (item_id, kind): (Uuid, String) = sqlx::query_as("SELECT item_id, grantee_kind FROM shares WHERE share_id = $1")
                .bind(share)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("share".into()))?;
            if kind != "link" {
                return Err(ApiError::BadRequest("only link shares have a password".into()));
            }
            let item = items::get(db, item_id).await?;
            require_item(st, &item, user, Role::Member).await?;
            let password = match p.get("password").and_then(Value::as_str).filter(|s| !s.is_empty()) {
                Some(pw) => Some(crate::accounts::hash_password(pw).await?),
                None => None,
            };
            sqlx::query("UPDATE shares SET password_hash = $2 WHERE share_id = $1").bind(share).bind(&password).execute(db).await?;
            sqlx::query("DELETE FROM share_visits WHERE share_id = $1").bind(share).execute(db).await?;
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({ "password?": password.is_some() })
        }
        "items.set-share-anonymous" => {
            // Whether anonymous visitors of a link get its access (comments,
            // edits) or only view. Original: "Allow anonymous comments"
            // (`:allow-visitor-updates`).
            let share: Uuid = get(p, "share-id")?;
            let allow: bool = get(p, "allow")?;
            let (item_id, kind): (Uuid, String) = sqlx::query_as("SELECT item_id, grantee_kind FROM shares WHERE share_id = $1")
                .bind(share)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("share".into()))?;
            if kind != "link" {
                return Err(ApiError::BadRequest("only links have anonymous visitors".into()));
            }
            let item = items::get(db, item_id).await?;
            require_item(st, &item, user, Role::Member).await?;
            sqlx::query("UPDATE shares SET allow_anonymous = $2 WHERE share_id = $1").bind(share).bind(allow).execute(db).await?;
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({ "allow-anonymous?": allow })
        }
        "guests.leave-item" => {
            // A guest gives back a board or folder shared with them: their own
            // share of it, and the links of it they opened. Original:
            // items.state.pinlist.leave (leave-item).
            let item = items::get(db, get(p, "item-id")?).await?;
            if !user.visitor && ws::role(db, item.workspace_id, me).await?.is_some() {
                return Err(ApiError::BadRequest("You're a member of its workspace.".into()));
            }
            let shares = sqlx::query("DELETE FROM shares WHERE item_id = $1 AND grantee_kind = 'user' AND grantee_id = $2")
                .bind(item.item_id)
                .bind(me)
                .execute(db)
                .await?
                .rows_affected();
            let visits = sqlx::query(
                "DELETE FROM share_visits v USING shares s WHERE v.share_id = s.share_id AND s.item_id = $1 AND v.user_id = $2",
            )
            .bind(item.item_id)
            .bind(me)
            .execute(db)
            .await?
            .rows_affected();
            if shares + visits == 0 {
                return Err(ApiError::NotFound("this isn't shared with you".into()));
            }
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({})
        }
        "workspace.get-link-access" => {
            // Original: the Security settings' "Public link access".
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            json!({ "workspace-external-links": if links_allowed(db, w).await? { "allowed" } else { "disabled" } })
        }
        "workspace.set-link-access" => {
            // `workspace-external-links`: "allowed" (editors may share files by link and
            // embed them) or "disabled" (every link of the workspace stops working).
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Admin).await?;
            let allowed = match p.get("workspace-external-links").and_then(Value::as_str) {
                Some("allowed") => true,
                Some("disabled") => false,
                _ => return Err(ApiError::BadRequest("workspace-external-links: allowed or disabled".into())),
            };
            sqlx::query("UPDATE workspaces SET external_links = $2 WHERE workspace_id = $1").bind(w).bind(allowed).execute(db).await?;
            shares_changed(st, w, None);
            json!({ "workspace-external-links": if allowed { "allowed" } else { "disabled" } })
        }
        "items.unshare" => {
            let share: Uuid = get(p, "share-id")?;
            let item_id: Uuid = sqlx::query_scalar("SELECT item_id FROM shares WHERE share_id = $1")
                .bind(share)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("share".into()))?;
            let item = items::get(db, item_id).await?;
            require_item(st, &item, user, Role::Member).await?;
            sqlx::query("DELETE FROM shares WHERE share_id = $1").bind(share).execute(db).await?;
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({})
        }
        "items.open-share-link" => {
            // Records that the caller opened a link share; answers the item.
            // A link with a password asks for it once from each person (423
            // `password-required`, or `wrong-password` for a bad one).
            let secret: String = get(p, "token")?;
            let (share, item_id, password): (Uuid, Uuid, Option<String>) =
                sqlx::query_as("SELECT share_id, item_id, password_hash FROM shares WHERE link_hash = $1")
                    .bind(hash_secret(&secret))
                    .fetch_optional(db)
                    .await?
                    .ok_or_else(|| ApiError::NotFound("this link no longer works".into()))?;
            let link_workspace: Uuid = sqlx::query_scalar("SELECT workspace_id FROM items WHERE item_id = $1").bind(item_id).fetch_one(db).await?;
            if !links_allowed(db, link_workspace).await? {
                return Err(links_disabled());
            }
            if let Some(hash) = password {
                let unlocked: bool = sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM share_visits WHERE share_id = $1 AND user_id = $2)")
                    .bind(share)
                    .bind(me)
                    .fetch_one(db)
                    .await?;
                if !unlocked {
                    let Some(given) = p.get("password").and_then(Value::as_str).filter(|s| !s.is_empty()) else {
                        return Err(ApiError::Coded(StatusCode::LOCKED, "password-required", "This link is password protected.".into()));
                    };
                    // Ten tries per person, and a hundred in all (visitors are cheap to make).
                    if !st.limiter.allow(&format!("share-password:{share}:{me}"), 10, std::time::Duration::from_secs(600))
                        || !st.limiter.allow(&format!("share-password:{share}"), 100, std::time::Duration::from_secs(600))
                    {
                        return Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many tries. Wait a few minutes.".into()));
                    }
                    if !crate::accounts::verify_password(given, Some(hash)).await {
                        return Err(ApiError::Coded(StatusCode::LOCKED, "wrong-password", "That password isn't right.".into()));
                    }
                }
            }
            sqlx::query("INSERT INTO share_visits (share_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING")
                .bind(share)
                .bind(me)
                .execute(db)
                .await?;
            json!({ "item-id": item_id })
        }
        "items.list-shared-with-me" => {
            let rows: Vec<Item> = sqlx::query_as(
                "SELECT DISTINCT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
                 FROM shares s JOIN items i USING (item_id)
                 WHERE i.deleted IS NULL AND (
                     (s.grantee_kind = 'user' AND s.grantee_id = $1)
                  OR (s.grantee_kind = 'team' AND EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = s.grantee_id AND tm.user_id = $1))
                  OR (s.grantee_kind = 'link' AND EXISTS (SELECT 1 FROM share_visits v WHERE v.share_id = s.share_id AND v.user_id = $1)))
                   AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = i.workspace_id AND m.user_id = $1)",
            )
            .bind(me)
            .fetch_all(db)
            .await?;
            json!(rows)
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

/// How a link's token is kept so its editors can copy the link again
/// (`shares.link_token`; `link_hash` is what opening a link checks). Kept in
/// the clear for now: encrypting it at rest changes these two functions only.
mod link_token {
    /// What is stored for `token`.
    pub fn seal(token: &str) -> String {
        token.to_string()
    }

    /// The token back from what is stored (None if it can't be read).
    pub fn open(stored: &str) -> Option<String> {
        Some(stored.to_string())
    }
}

/// Whether workspace `w` allows public link access.
async fn links_allowed(db: &PgPool, w: Uuid) -> ApiResult<bool> {
    Ok(sqlx::query_scalar("SELECT external_links FROM workspaces WHERE workspace_id = $1").bind(w).fetch_optional(db).await?.unwrap_or(false))
}

fn links_disabled() -> ApiError {
    ApiError::Coded(StatusCode::FORBIDDEN, "public-links-disabled", "Public link access is turned off for this workspace.".into())
}

/// The shares of `item` in `w` changed (or, without one, the workspace's link
/// access): the open guest sockets of it or of something inside it check their
/// access again (ws.rs). The event is `shares:<item-id>`, or `shares` for the
/// whole workspace; members' sockets don't pass it on.
fn shares_changed(st: &AppState, w: Uuid, item: Option<Uuid>) {
    let event = match item {
        Some(i) => format!("shares:{i}"),
        None => "shares".to_string(),
    };
    st.hub.publish(w, crate::hub::Event::Account { event, workspace_id: Some(w) });
}

/// When a user signs up with an email that had shares waiting (under an
/// `invited:` placeholder), the shares move to the real account.
pub async fn claim_placeholder_shares(db: &PgPool, user: Uuid, email: &str) -> ApiResult<()> {
    let placeholder: Option<Uuid> = sqlx::query_scalar("SELECT user_id FROM users WHERE idp_subject = 'invited:' || lower($1)")
        .bind(email)
        .fetch_optional(db)
        .await?;
    if let Some(p) = placeholder.filter(|p| *p != user) {
        sqlx::query("UPDATE shares SET grantee_id = $2 WHERE grantee_kind = 'user' AND grantee_id = $1
                     AND NOT EXISTS (SELECT 1 FROM shares s2 WHERE s2.item_id = shares.item_id AND s2.grantee_kind = 'user' AND s2.grantee_id = $2)")
            .bind(p)
            .bind(user)
            .execute(db)
            .await?;
        sqlx::query("DELETE FROM users WHERE user_id = $1").bind(p).execute(db).await?;
    }
    Ok(())
}

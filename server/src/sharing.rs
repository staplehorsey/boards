//! Sharing boards and folders: with a person (by email; they become a guest
//! if they aren't a member) or a team, as `viewer`, `commenter` (comments
//! only) or `member` (can edit), for the item and everything inside it; and
//! public access on the item's own address, as the original has it
//! (`:public {:access :password :allow-visitor-updates}`, with `:disabled`):
//! anyone who opens the board or folder's URL gets its access, once they
//! have entered its password if it has one.
//!
//! Anonymous visitors (visitors.rs) reach items only by public access, and
//! only view unless it allows visitor updates (`allow-visitor-updates`).
//!
//! Access to an item is the best of: the caller's workspace role, any share
//! on the item or an ancestor that reaches them (directly or through a team),
//! and the public access of the nearest item up the tree that says.

use axum::http::StatusCode;
use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, Item};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

/// The ids of `item` and its ancestors, nearest first.
pub(crate) async fn lineage(db: &PgPool, item: Uuid) -> ApiResult<Vec<Uuid>> {
    Ok(sqlx::query_scalar(
        "WITH RECURSIVE up(item_id, parent_id, workspace_id, depth) AS (
             SELECT item_id, parent_id, workspace_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, i.parent_id, i.workspace_id, up.depth + 1 FROM items i JOIN up ON i.item_id = up.parent_id AND i.workspace_id = up.workspace_id WHERE up.depth < 64)
         SELECT item_id FROM up ORDER BY depth",
    )
    .bind(item)
    .fetch_all(db)
    .await?)
}

/// The lineage (as `lineage` gives it) of each of `items`, in one query.
pub(crate) async fn lineages<'e>(db: impl sqlx::PgExecutor<'e>, items: &[Uuid]) -> ApiResult<std::collections::HashMap<Uuid, Vec<Uuid>>> {
    let rows: Vec<(Uuid, Uuid)> = sqlx::query_as(
        "WITH RECURSIVE up(start, item_id, parent_id, workspace_id, depth) AS (
             SELECT item_id, item_id, parent_id, workspace_id, 0 FROM items WHERE item_id = ANY($1)
             UNION ALL
             SELECT up.start, i.item_id, i.parent_id, i.workspace_id, up.depth + 1 FROM items i JOIN up ON i.item_id = up.parent_id AND i.workspace_id = up.workspace_id WHERE up.depth < 64)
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

/// The access `user` has to `item` through shares to them or their teams
/// (not workspace roles, not public access). A visitor has none.
async fn shared_role(db: &PgPool, ids: &[Uuid], user: &CurrentUser) -> ApiResult<Option<Role>> {
    if user.visitor {
        return Ok(None);
    }
    let rows: Vec<String> = sqlx::query_scalar(
        "SELECT s.role FROM shares s
         WHERE s.item_id = ANY($1) AND (
             (s.grantee_kind = 'user' AND s.grantee_id = $2)
          OR (s.grantee_kind = 'team' AND EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = s.grantee_id AND tm.user_id = $2)))",
    )
    .bind(ids)
    .bind(user.user_id)
    .fetch_all(db)
    .await?;
    Ok(rows.iter().filter_map(|r| Role::parse(r).ok()).max())
}

/// The public access that decides for an item: that of the nearest item up
/// its tree (it first) with one. Original: the item's `[:policy :public]`.
#[derive(Debug, Clone)]
pub struct PublicAccess {
    /// The item whose setting it is.
    pub item_id: Uuid,
    /// `disabled`, `view`, `comment` or `readwrite`.
    pub access: String,
    pub password_hash: Option<String>,
    pub allow_visitor_updates: bool,
}

/// Whether `item` is open to anyone with its link, without a password (what
/// a snapshot of it may be cached publicly for, loads.rs).
pub async fn open_to_anyone(db: &PgPool, item: Uuid) -> ApiResult<bool> {
    let ids = lineage(db, item).await?;
    Ok(public_access(db, &ids).await?.is_some_and(|p| p.access != "disabled" && p.password_hash.is_none()))
}

async fn public_access(db: &PgPool, ids: &[Uuid]) -> ApiResult<Option<PublicAccess>> {
    let rows: Vec<(Uuid, String, Option<String>, bool)> =
        sqlx::query_as("SELECT item_id, access, password_hash, allow_visitor_updates FROM item_public WHERE item_id = ANY($1)")
            .bind(ids)
            .fetch_all(db)
            .await?;
    Ok(ids.iter().find_map(|id| {
        rows.iter().find(|r| r.0 == *id).map(|(item_id, access, password_hash, allow)| PublicAccess {
            item_id: *item_id,
            access: access.clone(),
            password_hash: password_hash.clone(),
            allow_visitor_updates: *allow,
        })
    }))
}

/// What public access gives: the role (a visitor views only, unless visitor
/// updates are allowed), or nothing.
fn public_role(access: &str, visitor: bool, allow_visitor_updates: bool) -> Option<Role> {
    let role = match access {
        "view" => Role::Viewer,
        "comment" => Role::Commenter,
        "readwrite" => Role::Member,
        _ => return None,
    };
    Some(if visitor && !allow_visitor_updates { role.min(Role::Viewer) } else { role })
}

/// What `user` gets from the public access of `item` (whose lineage is
/// `ids`): None when there is none (or the workspace turned public links
/// off); `Err(public item)` when it is behind a password they haven't
/// entered.
async fn by_public(db: &PgPool, workspace: Uuid, ids: &[Uuid], user: &CurrentUser) -> ApiResult<Option<Result<Role, Uuid>>> {
    let Some(p) = public_access(db, ids).await? else { return Ok(None) };
    let Some(role) = public_role(&p.access, user.visitor, p.allow_visitor_updates) else { return Ok(None) };
    if !links_allowed(db, workspace).await? {
        return Ok(None);
    }
    if p.password_hash.is_some() && !visited(db, p.item_id, user.user_id).await? {
        return Ok(Some(Err(p.item_id)));
    }
    Ok(Some(Ok(role)))
}

async fn visited(db: &PgPool, item: Uuid, user: Uuid) -> ApiResult<bool> {
    Ok(sqlx::query_scalar("SELECT EXISTS (SELECT 1 FROM public_visits WHERE item_id = $1 AND user_id = $2)")
        .bind(item)
        .bind(user)
        .fetch_one(db)
        .await?)
}

/// Remembers that `user` opened `item` by its public access (so it is
/// listed as shared with them), unless they are a member of its workspace.
pub async fn note_public_visit(st: &AppState, item: &Item, user: &CurrentUser) -> ApiResult<()> {
    if ws::role(&st.db, item.workspace_id, user.user_id).await?.is_some() && !user.visitor {
        return Ok(());
    }
    let ids = lineage(&st.db, item.item_id).await?;
    if let Some(p) = public_access(&st.db, &ids).await? {
        if public_role(&p.access, user.visitor, p.allow_visitor_updates).is_some() {
            sqlx::query("INSERT INTO public_visits (item_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING")
                .bind(p.item_id)
                .bind(user.user_id)
                .execute(&st.db)
                .await?;
        }
    }
    Ok(())
}

/// Whether someone not signed in may open `item` (its public access lets
/// visitors in, the workspace allows public links and guests): what a
/// visitor session is made for.
pub async fn anyone_may_open(db: &PgPool, item: Uuid) -> ApiResult<bool> {
    let Some(workspace): Option<Uuid> = sqlx::query_scalar("SELECT workspace_id FROM items WHERE item_id = $1 AND deleted IS NULL")
        .bind(item)
        .fetch_optional(db)
        .await?
    else {
        return Ok(false);
    };
    let ids = lineage(db, item).await?;
    let open = public_access(db, &ids).await?.is_some_and(|p| public_role(&p.access, true, p.allow_visitor_updates).is_some());
    Ok(open && links_allowed(db, workspace).await? && !ws::settings(db, workspace).await?.prevent_external_sharing)
}

fn password_required() -> ApiError {
    ApiError::Coded(StatusCode::LOCKED, "password-required", "This is password protected.".into())
}

/// The caller's access to `item`: workspace role or shares, whichever is
/// higher. Fails below `min`.
pub async fn require_item(st: &AppState, item: &Item, user: &CurrentUser, min: Role) -> ApiResult<Role> {
    if user.token_workspace.is_some_and(|w| w != item.workspace_id) {
        return Err(ApiError::Forbidden("token is for another workspace".into()));
    }
    let ids = lineage(&st.db, item.item_id).await?;
    // A visitor is never a member (visitors.rs). A member's access is their
    // role, unless the item's sections or its settings say otherwise (what's in
    // a private team they aren't in is theirs only by a share; member_access.rs).
    let (member, by_role) = by_membership(st, item, user, &ids).await?;
    let mut by_share = shared_role(&st.db, &ids, user).await?;
    let mut locked = None;
    match by_public(&st.db, item.workspace_id, &ids, user).await? {
        Some(Ok(r)) => by_share = by_share.max(Some(r)),
        Some(Err(public_item)) => locked = Some(public_item),
        None => {}
    }
    // A workspace that shares nothing outside itself has no guests.
    if !member && (by_share.is_some() || locked.is_some()) && ws::settings(&st.db, item.workspace_id).await?.prevent_external_sharing {
        by_share = None;
        locked = None;
    }
    match by_role.max(by_share) {
        Some(r) if r >= min => Ok(r),
        // More is behind a password they haven't entered.
        _ if locked.is_some() => Err(password_required()),
        Some(_) => Err(ApiError::Forbidden(format!("needs {} access", min.as_str()))),
        None => Err(ApiError::Forbidden("this hasn't been shared with you".into())),
    }
}

/// Whether `user` is a member of `item`'s workspace, and the access that gives
/// them to the item (with lineage `ids`): their role, as its sections and
/// per-item settings allow (member_access.rs).
async fn by_membership(st: &AppState, item: &Item, user: &CurrentUser, ids: &[Uuid]) -> ApiResult<(bool, Option<Role>)> {
    if user.visitor {
        return Ok((false, None));
    }
    let ctx = crate::member_access::Ctx::load(&st.db, item.workspace_id, user.user_id).await?;
    Ok((ctx.role.is_some(), ctx.access(ids)))
}

/// `require_item` for managing an item's access (sharing it, its public
/// access): by the workspace role or a share given to the caller, never by
/// the public access itself. Someone who came in by a link can use it, but
/// can't take its password off, open it wider or share it onward.
pub async fn require_manager(st: &AppState, item: &Item, user: &CurrentUser, min: Role) -> ApiResult<Role> {
    let any = require_item(st, item, user, min).await?;
    let ids = lineage(&st.db, item.item_id).await?;
    let (member, by_role) = by_membership(st, item, user, &ids).await?;
    let mut by_share = shared_role(&st.db, &ids, user).await?;
    if !member && by_share.is_some() && ws::settings(&st.db, item.workspace_id).await?.prevent_external_sharing {
        by_share = None;
    }
    match by_role.max(by_share) {
        Some(r) if r >= min => Ok(r.min(any)),
        _ => Err(ApiError::Forbidden("only the workspace's members and the people it is shared with manage its access".into())),
    }
}

/// `item` and everything inside it (for a guest's view of a shared board or
/// folder).
pub async fn subtree(db: &PgPool, item: Uuid) -> ApiResult<Vec<Item>> {
    Ok(sqlx::query_as(
        "WITH RECURSIVE down(item_id, workspace_id, depth) AS (
             SELECT item_id, workspace_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, i.workspace_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id AND i.workspace_id = down.workspace_id WHERE down.depth < 64)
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
        "WITH RECURSIVE down(item_id, workspace_id, depth) AS (
             SELECT item_id, workspace_id, 0 FROM items WHERE item_id = $1
             UNION ALL
             SELECT i.item_id, i.workspace_id, down.depth + 1 FROM items i JOIN down ON i.parent_id = down.item_id AND i.workspace_id = down.workspace_id WHERE down.depth < 64)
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
            // Editors of the item may share it, up to their own access (not
            // by its public access: require_manager).
            let mine = require_manager(st, &item, user, Role::Member).await?;
            let role = share_role(p)?.min(mine);
            let share_id = Uuid::new_v4();
            let internal_only = ws::settings(db, item.workspace_id).await?.prevent_external_sharing;
            let outside = || {
                ApiError::Coded(StatusCode::FORBIDDEN, "external-sharing-disabled", "This workspace doesn't share outside itself.".into())
            };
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
                // The person hears of it, with the inviter's message (the invite
                // dialog's): by email, or in their inbox without mail.
                if grantee != me {
                    tell_shared(st, &item, me, grantee, p.get("message").and_then(Value::as_str), &url).await?;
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
                // Its members hear of it as a person does (the invite dialog's message).
                let url = format!("{}/?item={}", st.config.public_url, item.item_id);
                let members: Vec<Uuid> = sqlx::query_scalar("SELECT user_id FROM team_members WHERE team_id = $1").bind(team).fetch_all(db).await?;
                for m in members.into_iter().filter(|m| *m != me) {
                    tell_shared(st, &item, me, m, p.get("message").and_then(Value::as_str), &url).await?;
                }
                json!({ "share-id": share_id })
            } else {
                // Anyone with the link is the item's public access now
                // (items.set-public-access).
                return Err(ApiError::BadRequest("share with an email or a team; for anyone with the link, set the item's public access".into()));
            }
        }
        "items.list-inherited-shares" => {
            // The shares of the folders the item is in, nearest first: they
            // apply to it too. Original: the share menu's "Inherited from" list (pTf).
            let item = items::get(db, get(p, "item-id")?).await?;
            require_item(st, &item, user, Role::Viewer).await?;
            let ids: Vec<Uuid> = lineage(db, item.item_id).await?.into_iter().skip(1).collect();
            let rows: Vec<(Uuid, Uuid, String, Option<Uuid>, String, Option<String>, Option<String>, Option<String>)> = sqlx::query_as(
                "SELECT s.share_id, s.item_id, s.grantee_kind, s.grantee_id, s.role, u.email, t.name, NULLIF(u.name, '') FROM shares s
                 LEFT JOIN users u ON s.grantee_kind = 'user' AND u.user_id = s.grantee_id
                 LEFT JOIN teams t ON s.grantee_kind = 'team' AND t.team_id = s.grantee_id
                 WHERE s.item_id = ANY($1) ORDER BY array_position($1, s.item_id), s.created",
            )
            .bind(&ids)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, from, kind, grantee, role, email, team, name)| json!({
                "share-id": id, "from-item-id": from, "kind": kind, "grantee-id": grantee,
                "role": match role.as_str() { "member" => "editor", "commenter" => "commenter", _ => "viewer" },
                "email": email, "name": name, "team-name": team })).collect::<Vec<_>>())
        }
        "items.member-access-map" => {
            // The caller's access to each item with a members' setting, for the app.
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            json!(crate::member_access::map(db, w, me).await?)
        }
        "items.get-member-access" => {
            // What the workspace's members may do with the item (member_access.rs):
            // `kind` "private" (in a member's private section or a private team's:
            // one setting, "Workspace members") or "workspace" (editors and viewers);
            // the setting that decides (`own?`, else `inherited-from`), or the default.
            let item = items::get(db, get(p, "item-id")?).await?;
            require_item(st, &item, user, Role::Viewer).await?;
            let ids = lineage(db, item.item_id).await?;
            let private: bool = sqlx::query_scalar(
                "SELECT EXISTS (SELECT 1 FROM private_sections WHERE section_id = ANY($1))
                     OR EXISTS (SELECT 1 FROM teams WHERE private AND section_id = ANY($1))",
            )
            .bind(&ids)
            .fetch_one(db)
            .await?;
            let owner: Option<Uuid> = crate::private_sections::owner_of(db, &ids).await?;
            let rows: Vec<(Uuid, String, String)> =
                sqlx::query_as("SELECT item_id, editors, viewers FROM item_member_access WHERE item_id = ANY($1)")
                    .bind(&ids)
                    .fetch_all(db)
                    .await?;
            let nearest = ids.iter().find_map(|i| rows.iter().find(|r| r.0 == *i));
            let can_change = require_manager(st, &item, user, Role::Member).await.is_ok();
            let (editors, viewers) = match nearest {
                Some((_, e, v)) => (e.clone(), v.clone()),
                None if private => ("none".to_string(), "none".to_string()),
                None => ("edit".to_string(), "view".to_string()),
            };
            let mut out = json!({ "kind": if private { "private" } else { "workspace" }, "editors": editors, "viewers": viewers,
                                  "own?": nearest.is_some_and(|r| r.0 == item.item_id), "can-change?": can_change, "owner-id": owner });
            if let Some((from, ..)) = nearest.filter(|r| r.0 != item.item_id) {
                out["inherited-from"] = json!(from);
            }
            out
        }
        "items.set-member-access" => {
            // `editors` (none, view, comment, edit) and `viewers` (none, view), or
            // `reset` (the folder it is in decides again). For the item's editors.
            // Those whose access to it changes read their workspace again.
            let item = items::get(db, get(p, "item-id")?).await?;
            if !matches!(item.item_type.as_str(), "file" | "folder" | "multipage") {
                return Err(ApiError::BadRequest("only boards, docs and folders have members' access".into()));
            }
            require_manager(st, &item, user, Role::Member).await?;
            let before = crate::member_access::accesses(db, item.workspace_id, item.item_id).await?;
            if p.get("reset").and_then(Value::as_bool) == Some(true) {
                sqlx::query("DELETE FROM item_member_access WHERE item_id = $1").bind(item.item_id).execute(db).await?;
            } else {
                let current: Option<(String, String)> = sqlx::query_as("SELECT editors, viewers FROM item_member_access WHERE item_id = $1")
                    .bind(item.item_id)
                    .fetch_optional(db)
                    .await?;
                let ids = lineage(db, item.item_id).await?;
                let inherited: Option<(String, String)> = sqlx::query_as(
                    "SELECT editors, viewers FROM item_member_access WHERE item_id = ANY($1) AND item_id <> $2 ORDER BY array_position($1, item_id) LIMIT 1",
                )
                .bind(&ids)
                .bind(item.item_id)
                .fetch_optional(db)
                .await?;
                let private: bool = sqlx::query_scalar(
                    "SELECT EXISTS (SELECT 1 FROM private_sections WHERE section_id = ANY($1))
                         OR EXISTS (SELECT 1 FROM teams WHERE private AND section_id = ANY($1))",
                )
                .bind(&ids)
                .fetch_one(db)
                .await?;
                let (de, dv) = current.or(inherited).unwrap_or(if private { ("none".into(), "none".into()) } else { ("edit".into(), "view".into()) });
                let editors = p.get("editors").and_then(Value::as_str).map(str::to_string).unwrap_or(de);
                let viewers = p.get("viewers").and_then(Value::as_str).map(str::to_string).unwrap_or(dv);
                if !crate::member_access::valid_editors(&editors) || !crate::member_access::valid_viewers(&viewers) {
                    return Err(ApiError::BadRequest("editors: none, view, comment or edit; viewers: none or view".into()));
                }
                sqlx::query(
                    "INSERT INTO item_member_access (item_id, workspace_id, editors, viewers, updated_by) VALUES ($1, $2, $3, $4, $5)
                     ON CONFLICT (item_id) DO UPDATE SET editors = $3, viewers = $4, updated_by = $5, updated = now()",
                )
                .bind(item.item_id)
                .bind(item.workspace_id)
                .bind(&editors)
                .bind(&viewers)
                .bind(me)
                .execute(db)
                .await?;
            }
            let after = crate::member_access::accesses(db, item.workspace_id, item.item_id).await?;
            st.hub.publish(item.workspace_id, crate::hub::Event::Account { event: "member-access".into(), workspace_id: Some(item.workspace_id) });
            for (u, a) in &after {
                if before.get(u) != Some(a) {
                    st.hub.publish(*u, crate::hub::Event::Account { event: "team-access".into(), workspace_id: Some(item.workspace_id) });
                }
            }
            json!({})
        }
        "items.list-shares" => {
            let item = items::get(db, get(p, "item-id")?).await?;
            require_item(st, &item, user, Role::Viewer).await?;
            let rows: Vec<(Uuid, String, Option<Uuid>, String, Option<String>, Option<String>, Option<String>)> = sqlx::query_as(
                "SELECT s.share_id, s.grantee_kind, s.grantee_id, s.role, u.email, t.name, NULLIF(u.name, '') FROM shares s
                 LEFT JOIN users u ON s.grantee_kind = 'user' AND u.user_id = s.grantee_id
                 LEFT JOIN teams t ON s.grantee_kind = 'team' AND t.team_id = s.grantee_id
                 WHERE s.item_id = $1 ORDER BY s.created",
            )
            .bind(item.item_id)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, kind, grantee, role, email, team, name)| json!({
                "share-id": id, "kind": kind, "grantee-id": grantee,
                "role": match role.as_str() { "member" => "editor", "commenter" => "commenter", _ => "viewer" },
                "email": email, "name": name, "team-name": team })).collect::<Vec<_>>())
        }
        "items.get-public-access" => {
            // The public access of the item's own address: its own setting, or
            // (`inherited-from`) the one of the folder it is in that decides;
            // `own?` when the item has a setting of its own (Reset takes it
            // off). Original: `[:policy :public]`.
            let item = items::get(db, get(p, "item-id")?).await?;
            let mine = require_item(st, &item, user, Role::Viewer).await?;
            let ids = lineage(db, item.item_id).await?;
            let public = public_access(db, &ids).await?;
            let mut out = json!({ "access": "disabled", "password?": false, "allow-visitor-updates": false,
                                  "url": format!("{}/?item={}", st.config.public_url, item.item_id),
                                  "links-allowed?": links_allowed(db, item.workspace_id).await?,
                                  "can-change?": mine >= Role::Member, "own?": false });
            if let Some(pa) = public {
                out["own?"] = json!(pa.item_id == item.item_id);
                out["access"] = json!(pa.access);
                out["password?"] = json!(pa.password_hash.is_some());
                out["allow-visitor-updates"] = json!(pa.allow_visitor_updates);
                if pa.item_id != item.item_id {
                    out["inherited-from"] = json!(pa.item_id);
                }
            }
            out
        }
        "items.set-public-access" => {
            // `access` (disabled, view, comment, readwrite), `password` (empty or
            // null takes it off; absent keeps it), `allow-visitor-updates`. For
            // editors, up to their own access; not where the workspace turned
            // public links off or shares nothing outside itself.
            let item = items::get(db, get(p, "item-id")?).await?;
            if !matches!(item.item_type.as_str(), "file" | "folder" | "multipage") {
                return Err(ApiError::BadRequest("only boards, docs and folders have public access".into()));
            }
            let mine = require_manager(st, &item, user, Role::Member).await?;
            // `reset`: the item's own setting goes, and the folder it is in
            // decides again. Original: the share menu's Reset (QTf).
            if p.get("reset").and_then(Value::as_bool) == Some(true) {
                sqlx::query("DELETE FROM item_public WHERE item_id = $1").bind(item.item_id).execute(db).await?;
                sqlx::query("DELETE FROM public_visits WHERE item_id = $1").bind(item.item_id).execute(db).await?;
                shares_changed(st, item.workspace_id, Some(item.item_id));
                return Ok(json!({ "reset": true }));
            }
            let current: Option<(String, Option<String>, bool)> =
                sqlx::query_as("SELECT access, password_hash, allow_visitor_updates FROM item_public WHERE item_id = $1")
                    .bind(item.item_id)
                    .fetch_optional(db)
                    .await?;
            let access = match p.get("access").and_then(Value::as_str) {
                Some(a @ ("disabled" | "view" | "comment" | "readwrite")) => a.to_string(),
                Some(other) => return Err(ApiError::BadRequest(format!("access is disabled, view, comment or readwrite, not {other}"))),
                None => current.as_ref().map(|c| c.0.clone()).unwrap_or_else(|| "disabled".into()),
            };
            if access != "disabled" {
                if ws::settings(db, item.workspace_id).await?.prevent_external_sharing {
                    return Err(ApiError::Coded(StatusCode::FORBIDDEN, "external-sharing-disabled", "This workspace doesn't share outside itself.".into()));
                }
                if !links_allowed(db, item.workspace_id).await? {
                    return Err(links_disabled());
                }
                if public_role(&access, false, true).is_some_and(|r| r > mine) {
                    return Err(ApiError::Forbidden("you can't give more access than you have".into()));
                }
            }
            let (password, new_password) = match p.get("password") {
                None => (current.as_ref().and_then(|c| c.1.clone()), false),
                Some(Value::Null) => (None, true),
                Some(Value::String(pw)) if pw.is_empty() => (None, true),
                Some(Value::String(pw)) => {
                    if pw.chars().count() < 8 {
                        return Err(ApiError::BadRequest("a password has at least 8 characters".into()));
                    }
                    (Some(crate::accounts::hash_password(pw).await?), true)
                }
                Some(_) => return Err(ApiError::BadRequest("password: text".into())),
            };
            let allow = match p.get("allow-visitor-updates") {
                None => current.as_ref().map(|c| c.2).unwrap_or(false),
                Some(v) => v.as_bool().ok_or_else(|| ApiError::BadRequest("allow-visitor-updates: true or false".into()))?,
            };
            sqlx::query(
                "INSERT INTO item_public (item_id, access, password_hash, allow_visitor_updates, updated_by) VALUES ($1, $2, $3, $4, $5)
                 ON CONFLICT (item_id) DO UPDATE SET access = $2, password_hash = $3, allow_visitor_updates = $4, updated_by = $5, updated = now()",
            )
            .bind(item.item_id)
            .bind(&access)
            .bind(&password)
            .bind(allow)
            .bind(me)
            .execute(db)
            .await?;
            // People who entered the old password enter the new one.
            if new_password {
                sqlx::query("DELETE FROM public_visits WHERE item_id = $1").bind(item.item_id).execute(db).await?;
            }
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({ "access": access, "password?": password.is_some(), "allow-visitor-updates": allow })
        }
        "items.open-public" => {
            // Opens an item by its public access, with its password when it has
            // one (423 `password-required`, or `wrong-password`); the caller
            // then has it as shared with them.
            let item = items::get(db, get(p, "item-id")?).await?;
            // A member opens it as any item of their workspace.
            if !user.visitor && ws::role(db, item.workspace_id, me).await?.is_some() {
                return Ok(json!({ "item-id": item.item_id, "workspace-id": item.workspace_id, "member?": true }));
            }
            let ids = lineage(db, item.item_id).await?;
            let not_public = || ApiError::NotFound("this isn't shared".into());
            let pa = public_access(db, &ids).await?.ok_or_else(not_public)?;
            if public_role(&pa.access, user.visitor, pa.allow_visitor_updates).is_none() {
                return Err(not_public());
            }
            if !links_allowed(db, item.workspace_id).await? {
                return Err(links_disabled());
            }
            if let Some(hash) = &pa.password_hash {
                if !visited(db, pa.item_id, me).await? {
                    let Some(given) = p.get("password").and_then(Value::as_str).filter(|s| !s.is_empty()) else {
                        return Err(password_required());
                    };
                    // Ten tries per person, and a hundred in all (visitors are cheap to make).
                    if !st.limiter.allow(&format!("public-password:{}:{me}", pa.item_id), 10, std::time::Duration::from_secs(600)).await
                        || !st.limiter.allow(&format!("public-password:{}", pa.item_id), 100, std::time::Duration::from_secs(600)).await
                    {
                        return Err(ApiError::Coded(StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many tries. Wait a few minutes.".into()));
                    }
                    if !crate::accounts::verify_password(given, Some(hash.clone())).await {
                        return Err(ApiError::Coded(StatusCode::LOCKED, "wrong-password", "That password isn't right.".into()));
                    }
                }
            }
            // The workspace's own rules (no guests) still apply.
            require_item(st, &item, user, Role::Viewer).await.or_else(|e| match e {
                ApiError::Coded(StatusCode::LOCKED, ..) => Ok(Role::Viewer),
                e => Err(e),
            })?;
            sqlx::query("INSERT INTO public_visits (item_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING")
                .bind(pa.item_id)
                .bind(me)
                .execute(db)
                .await?;
            json!({ "item-id": item.item_id, "workspace-id": item.workspace_id, "member?": false })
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
            let ids = lineage(db, item.item_id).await?;
            let visits = sqlx::query("DELETE FROM public_visits WHERE item_id = ANY($1) AND user_id = $2")
            .bind(&ids)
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
            require_manager(st, &item, user, Role::Member).await?;
            sqlx::query("DELETE FROM shares WHERE share_id = $1").bind(share).execute(db).await?;
            shares_changed(st, item.workspace_id, Some(item.item_id));
            json!({})
        }
        "items.list-shared-with-me" => {
            let rows: Vec<Item> = sqlx::query_as(
                "SELECT DISTINCT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
                 FROM shares s JOIN items i USING (item_id)
                 WHERE i.deleted IS NULL AND (
                     (s.grantee_kind = 'user' AND s.grantee_id = $1)
                  OR (s.grantee_kind = 'team' AND EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = s.grantee_id AND tm.user_id = $1))
                  )
                   AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = i.workspace_id AND m.user_id = $1)
                 UNION
                 SELECT i.item_id, i.workspace_id, i.parent_id, i.item_type, i.data, i.title, i.stag, i.created, i.updated, i.deleted
                 FROM public_visits v JOIN items i USING (item_id)
                 WHERE v.user_id = $1 AND i.deleted IS NULL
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

/// Tells `grantee` that `me` shared `item` with them, with `message`: by email
/// when the server sends mail (and their settings allow it), else in their
/// inbox (a "share" notification in the item's workspace when they are one of
/// its members, else in their own first workspace). Original: the invite
/// dialog's message.
async fn tell_shared(st: &AppState, item: &Item, me: Uuid, grantee: Uuid, message: Option<&str>, url: &str) -> ApiResult<()> {
    let db = &st.db;
    let message = message.map(str::trim).filter(|m| !m.is_empty());
    if crate::mail::on(st) {
        let inviter: String = sqlx::query_scalar("SELECT COALESCE(NULLIF(name, ''), email) FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
        let title = if item.title.trim().is_empty() { "Untitled".to_string() } else { item.title.clone() };
        let what = if item.item_type == "folder" { "a folder" } else { "a board" };
        crate::notify_mail::notify(
            st,
            grantee,
            crate::notify_mail::Pref::FileInvite,
            &format!("{inviter} shared {title} with you"),
            &format!("{inviter} shared {what} with you on Boards: {title}."),
            message,
            ("Open", url),
        )
        .await;
        return Ok(());
    }
    let w: Option<Uuid> = sqlx::query_scalar(
        "SELECT m.workspace_id FROM members m JOIN workspaces w USING (workspace_id) WHERE m.user_id = $1 AND w.deleted IS NULL
         ORDER BY m.workspace_id = $2 DESC, w.created LIMIT 1",
    )
    .bind(grantee)
    .bind(item.workspace_id)
    .fetch_optional(db)
    .await?;
    // Someone without an account yet hears of it when they sign up (their shares wait).
    let Some(w) = w else { return Ok(()) };
    sqlx::query(
        "INSERT INTO notifications (notification_id, workspace_id, user_id, reason, actor_id, item_id, excerpt) VALUES ($1, $2, $3, 'share', $4, $5, $6)",
    )
    .bind(Uuid::new_v4())
    .bind(w)
    .bind(grantee)
    .bind(me)
    .bind(item.item_id)
    .bind(message.unwrap_or(""))
    .execute(db)
    .await?;
    st.hub.publish(grantee, crate::hub::Event::Account { event: "notifications".into(), workspace_id: Some(w) });
    Ok(())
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

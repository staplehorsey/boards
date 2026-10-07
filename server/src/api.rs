//! `POST /api/<action>`: the client's service calls, by the original's action
//! names. Bodies are JSON `{params}`; answers are the action's JSON body.

use axum::extract::{Path, State};
use axum::http::HeaderMap;
use axum::response::{IntoResponse, Response};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::items::{self, ItemWrite};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};
use crate::{account_events, billing, domains, sharing, teams, transit};

#[derive(Deserialize, Default)]
pub struct Call {
    #[serde(default)]
    pub params: Value,
}

fn param<T: serde::de::DeserializeOwned>(params: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(params.get(key).cloned().unwrap_or(Value::Null))
        .map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

fn opt_param<T: serde::de::DeserializeOwned>(params: &Value, key: &str) -> ApiResult<Option<T>> {
    match params.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(v) => serde_json::from_value(v.clone()).map(Some).map_err(|e| ApiError::BadRequest(format!("{key}: {e}"))),
    }
}

/// Puts `delta`'s settings into `into`: maps merge, anything else replaces.
fn merge(into: &mut Value, delta: &Value) {
    match (into, delta) {
        (Value::Object(a), Value::Object(b)) => {
            for (k, v) in b {
                match a.get_mut(k) {
                    Some(existing) if existing.is_object() && v.is_object() => merge(existing, v),
                    _ => {
                        a.insert(k.clone(), v.clone());
                    }
                }
            }
        }
        (slot, v) => *slot = v.clone(),
    }
}

pub async fn call(
    State(st): State<AppState>,
    Path(action): Path<String>,
    user: CurrentUser,
    headers: HeaderMap,
    body: Option<Json<Call>>,
) -> ApiResult<Response> {
    let p = body.map(|b| b.0.params).unwrap_or(Value::Null);
    let db = &st.db;
    let me = user.user_id;
    let out = match action.as_str() {
        // ---- account
        "account.get-user" => {
            let (email, name): (String, String) =
                sqlx::query_as("SELECT email, name FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let mut workspaces = vec![];
            for info in ws::list_for_user(db, me).await? {
                workspaces.push(billing::describe(&st, info).await?);
            }
            let data: String = sqlx::query_scalar("SELECT data FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let (tz, offset): (Option<String>, Option<i32>) =
                sqlx::query_as("SELECT tz_region, gmt_offset FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let mut out = json!({ "user-id": me, "email": email, "name": name, "data": data, "workspaces": workspaces,
                "ai?": crate::ai::enabled(&st), "tz-region": tz, "gmt-offset": offset });
            if let (Some(o), Value::Object(extra)) = (out.as_object_mut(), crate::accounts::security_info(&st, me).await?) {
                o.extend(extra);
            }
            out
        }
        "account.update-profile" => {
            // `name`, and the time zone the app reports (`tz-region`,
            // `gmt-offset` in seconds, the browser's getTimezoneOffset() * 60),
            // which the daily digest goes by (notify_mail.rs).
            if let Some(name) = opt_param::<String>(&p, "name")? {
                sqlx::query("UPDATE users SET name = $2 WHERE user_id = $1").bind(me).bind(name).execute(db).await?;
            }
            let tz: Option<String> = opt_param(&p, "tz-region")?;
            let offset: Option<i32> = opt_param(&p, "gmt-offset")?;
            if tz.is_some() || offset.is_some() {
                if offset.is_some_and(|o| o.abs() > 16 * 3600) || tz.as_ref().is_some_and(|t| t.len() > 64) {
                    return Err(ApiError::BadRequest("time zone".into()));
                }
                sqlx::query("UPDATE users SET tz_region = COALESCE($2, tz_region), gmt_offset = COALESCE($3, gmt_offset) WHERE user_id = $1")
                    .bind(me)
                    .bind(tz)
                    .bind(offset)
                    .execute(db)
                    .await?;
            }
            account_events::user_changed(&st.hub, me);
            json!({})
        }
        "account.get-avatar" => {
            // Someone who shares a workspace with the user: for avatars of people no longer in the open one.
            let id: Uuid = opt_param(&p, "user-id")?.unwrap_or(me);
            let row: Option<(String, String)> = sqlx::query_as(
                "SELECT u.name, u.email FROM users u WHERE u.user_id = $1 AND ($1 = $2 OR EXISTS (
                   SELECT 1 FROM members a JOIN members b USING (workspace_id) WHERE a.user_id = $1 AND b.user_id = $2))",
            )
            .bind(id)
            .bind(me)
            .fetch_optional(db)
            .await?;
            let (name, email) = row.ok_or_else(|| ApiError::NotFound("user".into()))?;
            let (first, last) = name.trim().split_once(char::is_whitespace).unwrap_or((name.trim(), ""));
            json!({ "user-id": id, "name": name, "first-name": first, "last-name": last.trim(), "email": email })
        }
        "ai.chat" => crate::ai_chat::chat(&st, &user, &p).await?,
        a if crate::reports::handles(a) => crate::reports::call(&st, &user, a, &p).await?,
        a if crate::emojis::handles(a) => crate::emojis::call(&st, &user, a, &p).await?,
        a if crate::favorites::handles(a) => crate::favorites::call(&st, &user, a, &p).await?,
        a if crate::requests::handles(a) => crate::requests::call(&st, &user, a, &p).await?,
        a if crate::notifications::handles(a) => crate::notifications::call(&st, &user, a, &p).await?,
        a @ ("voting.start" | "voting.get" | "voting.vote" | "voting.end") => crate::voting::call(&st, &user, a, &p).await?,
        "link.enrich" => {
            // The title and description of a public web page, for the link menu.
            let url: String = param(&p, "url")?;
            crate::links::enrich(&url, opt_param::<bool>(&p, "assets?")?.unwrap_or(false), st.config.link_allow_private).await?
        }
        "link.snapshot" => {
            // A picture of a public web page (a headless browser; docs/SERVER.md, "Page snapshots").
            // Each starts a browser: a few a minute per person.
            if !st.limiter.allow(&format!("snapshot:{}", user.user_id), 10, std::time::Duration::from_secs(60)) {
                return Err(ApiError::Coded(axum::http::StatusCode::TOO_MANY_REQUESTS, "rate-limited", "Too many snapshots. Wait a minute.".into()));
            }
            let shot = crate::snapshot::snapshot(crate::snapshot::request_from(&p)?, st.config.link_allow_private).await?;
            crate::snapshot::answer(&shot)
        }
        "ai.generate-ideas" => {
            // Sticky note ideas for `topic`, not repeating the `existing` notes (off without ANTHROPIC_API_KEY).
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Member).await?;
            let topic: String = param(&p, "topic")?;
            let existing: Vec<String> = opt_param(&p, "existing")?.unwrap_or_default();
            let count: usize = opt_param(&p, "count")?.unwrap_or(5);
            let existing: Vec<String> = existing.into_iter().take(40).map(|e| e.chars().take(200).collect()).collect();
            json!({ "ideas": crate::ai::generate_ideas(&st, &topic, &existing, count).await? })
        }
        "account.update-user-data" => {
            // `data` is a (nested) transit map of the settings to change, as
            // the original sends `{:data (assoc-in {} path value)}`.
            let delta: String = param(&p, "data")?;
            if delta.len() > 64 * 1024 {
                return Err(ApiError::BadRequest("settings are too large".into()));
            }
            let delta = transit::decode(&delta);
            if !delta.is_object() {
                return Err(ApiError::BadRequest("data must be a map".into()));
            }
            let mut tx = db.begin().await?;
            let current: String = sqlx::query_scalar("SELECT data FROM users WHERE user_id = $1 FOR UPDATE").bind(me).fetch_one(&mut *tx).await?;
            let mut data = transit::decode(&current);
            if !data.is_object() {
                data = json!({});
            }
            merge(&mut data, &delta);
            let text = transit::encode(&data);
            if text.len() > 256 * 1024 {
                return Err(ApiError::BadRequest("settings are too large".into()));
            }
            sqlx::query("UPDATE users SET data = $2 WHERE user_id = $1").bind(me).bind(text).execute(&mut *tx).await?;
            tx.commit().await?;
            account_events::user_changed(&st.hub, me);
            json!({})
        }

        // ---- workspaces
        "workspace.create" => {
            let name: String = param(&p, "name")?;
            let w = ws::create(db, me, name.trim()).await?;
            let subject: String = sqlx::query_scalar("SELECT idp_subject FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            crate::zitadel::create_org(&st, w, name.trim(), &subject).await;
            account_events::members_changed(&st.hub, w, &[me]);
            json!({ "workspace-id": w })
        }
        "workspace.get-sso-info" => {
            // Where an admin sets up the workspace's SSO and login policy.
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            let org: Option<String> = sqlx::query_scalar("SELECT idp_org_id FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(db).await?;
            let console = st.config.zitadel.as_ref().zip(org.as_ref())
                .map(|(z, o)| format!("{}/ui/console/org?org={o}", z.issuer.trim_end_matches('/')));
            json!({ "idp-org-id": org, "console-url": console })
        }
        "workspace.update" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            let name: String = param(&p, "name")?;
            sqlx::query("UPDATE workspaces SET name = $2 WHERE workspace_id = $1").bind(w).bind(name).execute(db).await?;
            account_events::workspace_changed(&st, w).await;
            json!({})
        }
        "workspace.delete" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Owner).await?;
            let users: Vec<Uuid> = sqlx::query_scalar("SELECT user_id FROM members WHERE workspace_id = $1").bind(w).fetch_all(db).await?;
            sqlx::query("UPDATE workspaces SET deleted = now() WHERE workspace_id = $1").bind(w).execute(db).await?;
            account_events::members_changed(&st.hub, w, &users);
            json!({})
        }
        "workspace.list-members" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Viewer).await?;
            json!(ws::members(db, w).await?)
        }
        "workspace.get-member-stats" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Viewer).await?;
            let (members, editors): (i64, i64) = sqlx::query_as(
                "SELECT count(*), count(*) FILTER (WHERE role NOT IN ('viewer', 'commenter')) FROM members WHERE workspace_id = $1",
            )
            .bind(w)
            .fetch_one(db)
            .await?;
            json!({ "members": members, "editors": editors })
        }
        "workspace.invite" | "workspace.create-invitation" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            billing::check_can_add_member(&st, w).await?;
            let email: String = param(&p, "email")?;
            let role = Role::parse(&opt_param::<String>(&p, "role")?.unwrap_or_else(|| "member".into()))?;
            let token = ws::invite(db, w, me, &email, role).await?;
            let url = format!("{}/invite/{}", st.config.public_url, token);
            // With email set up, the invitation is also emailed.
            let emailed = crate::mail::enabled(&st) && {
                let (inviter, wname): (String, String) = sqlx::query_as(
                    "SELECT u.name, w.name FROM users u, workspaces w WHERE u.user_id = $1 AND w.workspace_id = $2",
                )
                .bind(me)
                .bind(w)
                .fetch_one(db)
                .await?;
                crate::mail::send(&st, email.trim(), &format!("{inviter} invited you to {wname} on Boards"), &format!(
                    "{inviter} invited you to the {wname} workspace on Boards.\n\nJoin here:\n{url}\n\nThe link works for 14 days."
                )).await
            };
            json!({ "invite-url": url, "emailed": emailed })
        }
        "workspace.get-pending-invitations" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            let rows: Vec<(Uuid, String, String)> = sqlx::query_as(
                "SELECT invitation_id, email, role FROM invitations
                 WHERE workspace_id = $1 AND accepted IS NULL AND revoked IS NULL ORDER BY created",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, email, role)| json!({"invitation-id": id, "email": email, "role": role})).collect::<Vec<_>>())
        }
        "workspace.revoke-invitation" => {
            let id: Uuid = param(&p, "invitation-id")?;
            let w: Uuid = sqlx::query_scalar("SELECT workspace_id FROM invitations WHERE invitation_id = $1")
                .bind(id)
                .fetch_optional(db)
                .await?
                .ok_or_else(|| ApiError::NotFound("invitation".into()))?;
            ws::require(db, w, &user, Role::Admin).await?;
            sqlx::query("UPDATE invitations SET revoked = now() WHERE invitation_id = $1").bind(id).execute(db).await?;
            json!({})
        }
        "workspace.accept-invitation" => {
            let token: String = param(&p, "token")?;
            let w = ws::accept_invitation(db, &token, me).await?;
            account_events::members_changed(&st.hub, w, &[me]);
            json!({ "workspace-id": w })
        }
        "workspace.update-member" => {
            let w: Uuid = param(&p, "workspace-id")?;
            let mine = ws::require(db, w, &user, Role::Admin).await?;
            let target: Uuid = param(&p, "user-id")?;
            let role = Role::parse(&param::<String>(&p, "role")?)?;
            if role == Role::Owner && mine != Role::Owner {
                return Err(ApiError::Forbidden("only the owner can hand over ownership".into()));
            }
            sqlx::query("UPDATE members SET role = $3 WHERE workspace_id = $1 AND user_id = $2")
                .bind(w)
                .bind(target)
                .bind(role.as_str())
                .execute(db)
                .await?;
            account_events::members_changed(&st.hub, w, &[target]);
            json!({})
        }
        "workspace.remove-member" => {
            let w: Uuid = param(&p, "workspace-id")?;
            let target: Uuid = param(&p, "user-id")?;
            // Anyone may leave; admins may remove others (but not the owner).
            if target != me {
                ws::require(db, w, &user, Role::Admin).await?;
            }
            if ws::role(db, w, target).await? == Some(Role::Owner) {
                return Err(ApiError::Forbidden("the owner can't be removed".into()));
            }
            sqlx::query("DELETE FROM members WHERE workspace_id = $1 AND user_id = $2").bind(w).bind(target).execute(db).await?;
            account_events::members_changed(&st.hub, w, &[target]);
            json!({})
        }
        "workspace.bump-last-active" => {
            let w: Uuid = param(&p, "workspace-id")?;
            sqlx::query("UPDATE members SET last_active = now() WHERE workspace_id = $1 AND user_id = $2")
                .bind(w)
                .bind(me)
                .execute(db)
                .await?;
            json!({})
        }
        "workspace.get-plan-info" | "workspace.get-subscription-status" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Viewer).await?;
            billing::plan_info(&st, w).await?
        }
        "workspace.checkout" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            let plan: String = param(&p, "plan")?;
            json!({ "url": billing::checkout(&st, w, me, &plan).await? })
        }
        "account.create-customer-portal-session" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Admin).await?;
            json!({ "url": billing::portal(&st, w).await? })
        }

        a @ ("account.create-api-token" | "account.list-api-tokens" | "account.revoke-api-token") => {
            crate::mcp::token_call(&st, &user, a, &p).await?
        }

        a if crate::platform::handles(a) => crate::platform::call(&st, &user, a, &p).await?,
        a if crate::sso::handles(a) => crate::sso::call(&st, &user, a, &p).await?,
        a if crate::accounts::handles(a) => crate::accounts::call(&st, &user, a, &p).await?,

        "assets.presign" | "imager.presign-object-request" | "bucket.presign" => crate::assets::presign(&st, &user, &p).await?,
        "attachment.initiate-upload" => crate::assets::initiate(&st, &user, &p).await?,
        "attachment.complete-upload" => crate::assets::complete(&st, &user, &p).await?,
        "attachment.download" => crate::assets::download_url(&st, &user, &p).await?,
        "assets.get-link-access" => crate::assets::link_access(&st, &user, false, &p).await?,
        "assets.set-link-access" => crate::assets::link_access(&st, &user, true, &p).await?,

        // ---- teams and domains
        a if a.starts_with("team.") => teams::call(&st, &user, a, &p).await?,
        a @ ("workspace.create-domain" | "workspace.get-domain-info" | "workspace.verify-domain"
            | "workspace.update-domain" | "workspace.delete-domain" | "workspace.list-domain-joinable"
            | "workspace.join-by-domain") => domains::call(&st, &user, a, &p).await?,

        // ---- items
        "items.get-last-stag" => {
            let w: Uuid = param(&p, "workspace-id")?;
            ws::require(db, w, &user, Role::Viewer).await?;
            json!({ "stag": items::since(db, w, i64::MAX).await?.1 })
        }
        "items.sync" => {
            // Writes the client's changes (if any), then answers what changed
            // after `since`.
            let w: Uuid = param(&p, "workspace-id")?;
            let since: i64 = opt_param(&p, "since")?.unwrap_or(0);
            let writes: Vec<ItemWrite> = opt_param(&p, "items")?.unwrap_or_default();
            let origin: Option<Uuid> = opt_param(&p, "connection")?;
            if writes.is_empty() {
                ws::require(db, w, &user, Role::Viewer).await?;
                // A first load: the whole workspace, built once for everyone loading it now.
                if since == 0 {
                    let hidden = teams::hidden_roots(db, w, me).await?;
                    return st.loads.workspace(db, w, &hidden, &headers).await;
                }
            } else {
                let role = ws::require(db, w, &user, Role::Commenter).await?;
                items::check_writer(db, role, me, &writes).await?;
                teams::check_writes(db, w, me, &writes).await?;
                billing::check_writable(&st, w).await?;
                billing::check_object_limit(&st, w, &writes).await?;
                items::write(db, &st.hub, w, me, writes, origin).await?;
            }
            let (mut changed, stag) = items::since(db, w, since).await?;
            // What's in a private team the user isn't in stays out of their copy.
            let hidden = teams::hidden_items(db, w, me).await?;
            if !hidden.is_empty() {
                changed.retain(|i| !hidden.contains(&i.item_id));
            }
            json!({ "stag": stag, "items": changed })
        }
        "items.list-log" => {
            // The changes to a board's items, a page at a time: newest first
            // before `before-ktag`, or with `forward?` oldest first after
            // `after-ktag` (items::list_log has the entries' shape).
            let id: Uuid = param(&p, "item-id")?;
            let before: Option<i64> = opt_param(&p, "before-ktag")?;
            let after: Option<i64> = opt_param(&p, "after-ktag")?;
            let forward = opt_param::<bool>(&p, "forward?")?.unwrap_or(false);
            let limit: i64 = opt_param::<i64>(&p, "limit")?.unwrap_or(500).clamp(1, 500);
            let item = items::get(db, id).await?;
            sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            json!(items::list_log(db, id, before, after, forward, limit).await?)
        }
        "items.get" => {
            let id: Uuid = param(&p, "item-id")?;
            let item = items::get(db, id).await?;
            sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            json!(item)
        }
        "items.list" => {
            let parent: Uuid = param(&p, "parent-id")?;
            let item = items::get(db, parent).await?;
            sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            json!(items::children(db, parent).await?)
        }
        "items.sync-shared" => {
            // A shared board or folder and everything in it; with `since`,
            // what in it changed after that stag.
            let item = items::get(db, param(&p, "item-id")?).await?;
            let role = sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            match opt_param::<i64>(&p, "since")?.filter(|s| *s > 0) {
                None => return st.loads.shared(db, &item, role.as_str(), &headers).await,
                Some(since) => {
                    let stag = crate::loads::last_stag(db, item.workspace_id).await?;
                    let changed = sharing::subtree_since(db, item.item_id, since).await?;
                    json!({ "role": role.as_str(), "stag": stag, "items": changed })
                }
            }
        }
        a @ ("items.share" | "items.list-shares" | "items.unshare" | "items.open-share-link" | "items.set-share-password"
            | "items.list-shared-with-me") => sharing::call(&st, &user, a, &p).await?,

        other => return Err(ApiError::UnknownAction(other.to_string())),
    };
    Ok(Json(out).into_response())
}

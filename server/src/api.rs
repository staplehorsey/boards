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

/// The actions of the platform's parts: billing and plans, AI credits, usage and cost accounting, bug
/// and abuse reports, the platform admin's. A self-hosted server answers them 404 (config::Mode).
pub fn platform_only(action: &str) -> bool {
    matches!(
        action,
        "workspace.checkout" | "account.create-customer-portal-session" | "ai.usage"
    ) || crate::billing_plans::handles(action)
        || crate::ai_credits::handles(action)
        || crate::usage::handles(action)
        || crate::reports::handles(action)
        || crate::platform::handles(action)
}

pub async fn call(
    State(st): State<AppState>,
    Path(action): Path<String>,
    user: CurrentUser,
    headers: HeaderMap,
    body: Option<Json<Call>>,
) -> ApiResult<Response> {
    let p = body.map(|b| b.0.params).unwrap_or(Value::Null);
    // Anonymous visitors of a share link may call only a few actions.
    crate::visitors::check_action(&user, &action)?;
    // A self-hosted server has none of the platform's parts (config::Mode).
    if !st.config.platform() && platform_only(&action) {
        return Err(ApiError::NotFound(format!("{action} (this server runs with MODE=selfhost)")));
    }
    let db = &st.db;
    let me = user.user_id;
    let out = match action.as_str() {
        // ---- account
        "account.get-user" => {
            let (email, name, photo): (String, String, Option<String>) =
                sqlx::query_as("SELECT email, name, avatar_url FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let mut workspaces = vec![];
            let member_emails = crate::user_emails::workspace_emails(db, me).await?;
            // Each member's private section, and the section every member sees.
            if !user.visitor {
                crate::private_sections::ensure(&st, me).await?;
            }
            let private = crate::private_sections::of_user(db, me).await?;
            let shared = crate::private_sections::shared_of_user(db, me).await?;
            for info in ws::list_for_user(db, me).await? {
                let id = info.workspace_id;
                let mut w = billing::describe(&st, info).await?;
                // The email this workspace's notifications go to (settings.account.workspaces).
                if let (Some(o), Some(e)) = (w.as_object_mut(), member_emails.get(&id)) {
                    o.insert("email".into(), json!(e));
                }
                if let Some(o) = w.as_object_mut() {
                    o.insert("private-section-id".into(), json!(private.get(&id)));
                    o.insert("shared-section-id".into(), json!(shared.get(&id)));
                }
                workspaces.push(w);
            }
            let data: String = sqlx::query_scalar("SELECT data FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let (tz, offset): (Option<String>, Option<i32>) =
                sqlx::query_as("SELECT tz_region, gmt_offset FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let mut out = json!({ "user-id": me, "email": email, "name": name, "photo-url": photo, "data": data, "workspaces": workspaces,
                "ai?": crate::ai::enabled(&st) && !user.visitor, "ai-server-key?": st.config.anthropic.is_some(), "ai-keys?": crate::ai_keys::byo_possible(&st), "builtin-templates?": st.config.builtin_templates, "tz-region": tz, "gmt-offset": offset, "visitor?": user.visitor,
                "emails": if user.visitor { json!([]) } else { crate::user_emails::list(db, me).await? } });
            if let (Some(o), Value::Object(extra)) = (out.as_object_mut(), crate::accounts::security_info(&st, me).await?) {
                o.extend(extra);
            }
            // When the account was made, and what was shared with the person, by
            // whom: the tour for people invited to a file (original invite-data,
            // onboarding.tour.invite-to-file).
            let created: chrono::DateTime<chrono::Utc> =
                sqlx::query_scalar("SELECT created FROM users WHERE user_id = $1").bind(me).fetch_one(db).await?;
            let shared: Vec<(Uuid, Option<String>)> = sqlx::query_as(
                "SELECT s.item_id, u.name FROM shares s LEFT JOIN users u ON u.user_id = s.created_by
                  WHERE s.grantee_kind = 'user' AND s.grantee_id = $1 ORDER BY s.created DESC LIMIT 50",
            )
            .bind(me)
            .fetch_all(db)
            .await?;
            if let Some(o) = out.as_object_mut() {
                o.insert("created".into(), json!(created));
                o.insert("invite-data".into(), json!({
                    "shared-item-ids": shared.iter().map(|(id, _)| id).collect::<Vec<_>>(),
                    "inviter": shared.first().and_then(|(_, n)| n.clone()),
                }));
            }
            // A single sign-on session that a workspace's timeout ends early: when, and where to renew it.
            if let Some(session) = &user.session {
                let sso: Option<(chrono::DateTime<chrono::Utc>, String)> = sqlx::query_as(
                    "SELECT expires, sso_renew FROM sessions WHERE session_hash = $1 AND sso_renew IS NOT NULL
                       AND expires < created + interval '29 days'",
                )
                .bind(session)
                .fetch_optional(db)
                .await?;
                if let Some((expires, renew)) = sso {
                    out["sso-session-expires"] = json!(expires);
                    out["sso-renew-url"] = json!(renew);
                }
            }
            out
        }
        "account.get-avatar" => {
            // Someone who shares a workspace with the user: for avatars of people no longer in the open one.
            let id: Uuid = opt_param(&p, "user-id")?.unwrap_or(me);
            // An anonymous visitor (a viewer of a link, or the author of an anonymous comment).
            let visitor: bool = sqlx::query_scalar("SELECT visitor FROM users WHERE user_id = $1").bind(id).fetch_optional(db).await?.unwrap_or(false);
            if visitor {
                return Ok(Json(json!({ "user-id": id, "name": "Anonymous viewer", "first-name": "Anonymous", "last-name": "viewer", "email": "", "visitor?": true })).into_response());
            }
            let row: Option<(String, String, Option<String>)> = sqlx::query_as(
                "SELECT u.name, u.email, u.avatar_url FROM users u WHERE u.user_id = $1 AND ($1 = $2 OR EXISTS (
                   SELECT 1 FROM members a JOIN members b USING (workspace_id) WHERE a.user_id = $1 AND b.user_id = $2))",
            )
            .bind(id)
            .bind(me)
            .fetch_optional(db)
            .await?;
            let (name, email, photo) = row.ok_or_else(|| ApiError::NotFound("user".into()))?;
            let (first, last) = name.trim().split_once(char::is_whitespace).unwrap_or((name.trim(), ""));
            json!({ "user-id": id, "name": name, "first-name": first, "last-name": last.trim(), "email": email, "photo-url": photo })
        }
        "ai.chat" => crate::ai_chat::chat(&st, &user, &p).await?,
        a if crate::ai_chat::handles(a) => crate::ai_chat::call(&st, &user, a, &p).await?,
        "ai.usage" => crate::ai_usage::usage(&st, &user, &p).await?,
        a if crate::ai_keys::handles(a) => crate::ai_keys::call(&st, &user, a, &p).await?,
        a if crate::account_settings::handles(a) => crate::account_settings::call(&st, &user, a, &p).await?,
        a if crate::usage::handles(a) => crate::usage::call(&st, &user, a, &p).await?,
        a if crate::ai_credits::handles(a) => crate::ai_credits::call(&st, &user, a, &p).await?,
        a if crate::offboarding::handles(a) => crate::offboarding::call(&st, &user, a, &p).await?,
        a if crate::billing_plans::handles(a) => crate::billing_plans::call(&st, &user, a, &p).await?,
        a if crate::user_emails::handles(a) => crate::user_emails::call(&st, &user, a, &p).await?,
        a if crate::workspace_identity::handles(a) => crate::workspace_identity::call(&st, &user, a, &p).await?,
        a if crate::people::handles(a) => crate::people::call(&st, &user, a, &p).await?,
        a if crate::reports::handles(a) => crate::reports::call(&st, &user, a, &p).await?,
        a if crate::emojis::handles(a) => crate::emojis::call(&st, &user, a, &p).await?,
        a if crate::favorites::handles(a) => crate::favorites::call(&st, &user, a, &p).await?,
        a if crate::requests::handles(a) => crate::requests::call(&st, &user, a, &p).await?,
        a if crate::notifications::handles(a) => crate::notifications::call(&st, &user, a, &p).await?,
        a if crate::oauth::handles(a) => crate::oauth::call(&st, &user, a, &p).await?,
        a @ ("voting.start" | "voting.get" | "voting.vote" | "voting.end") => crate::voting::call(&st, &user, a, &p).await?,
        "link.enrich" => {
            // The title and description of a public web page, for the link menu.
            let url: String = param(&p, "url")?;
            crate::links::enrich(&url, opt_param::<bool>(&p, "assets?")?.unwrap_or(false), st.config.link_allow_private).await?
        }
        "link.snapshot" => {
            // A picture of a public web page (a headless browser; docs/SERVER.md, "Page snapshots").
            // Each starts a browser: a few a minute per person.
            if !st.limiter.allow(&format!("snapshot:{}", user.user_id), 10, std::time::Duration::from_secs(60)).await {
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
            json!({ "ideas": crate::ai::generate_ideas(&st, &user, w, &topic, &existing, count).await? })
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
            // The name and the policy switches (`data`, the original's workspace data: who may
            // invite, uploads, sharing outside the workspace).
            if let Some(name) = opt_param::<String>(&p, "name")?.map(|n| n.trim().to_string()).filter(|n| !n.is_empty()) {
                sqlx::query("UPDATE workspaces SET name = $2 WHERE workspace_id = $1").bind(w).bind(name).execute(db).await?;
            }
            if let Some(delta) = p.get("data").filter(|d| !d.is_null()) {
                let mut tx = db.begin().await?;
                let current: Value = sqlx::query_scalar("SELECT settings FROM workspaces WHERE workspace_id = $1 FOR UPDATE")
                    .bind(w)
                    .fetch_one(&mut *tx)
                    .await?;
                let next = ws::merge_settings(&current, delta)?;
                // The offboarding folder: a folder or section every admin sees.
                if let Some(parent) = next["user-offboarding"]["parent-id"].as_str().and_then(|s| s.parse::<Uuid>().ok()) {
                    if delta.get("user-offboarding").is_some() {
                        crate::offboarding::check_folder(db, w, me, parent).await?;
                    }
                }
                sqlx::query("UPDATE workspaces SET settings = $2 WHERE workspace_id = $1").bind(w).bind(&next).execute(&mut *tx).await?;
                // Sharing nothing outside the workspace includes its public links (the Security
                // settings' "Public link access", workspace.set-link-access): turning it on turns
                // them off too. Turning it off leaves the links as the admin set them.
                if delta.get("prevent-external-sharing?").and_then(Value::as_bool) == Some(true) {
                    sqlx::query("UPDATE workspaces SET external_links = false WHERE workspace_id = $1").bind(w).execute(&mut *tx).await?;
                }
                tx.commit().await?;
            }
            // The URL key and the avatar.
            let mut out = crate::workspace_identity::update(&st, w, &p).await?;
            account_events::workspace_changed(&st, w).await;
            out["data"] = ws::settings(db, w).await?.to_value();
            out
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
            // Admins invite; when the workspace allows it (allow-invites "all"), so do
            // its editors, as editors or below.
            let admin_only = ws::settings(db, w).await?.admin_only_invites;
            let mine = ws::require(db, w, &user, if admin_only { Role::Admin } else { Role::Member }).await?;
            let email: String = param(&p, "email")?;
            let role = Role::parse(&opt_param::<String>(&p, "role")?.unwrap_or_else(|| "member".into()))?;
            // Viewers and commenters are free; a second editor needs Teams.
            billing::check_can_add(&st, w, role).await?;
            if role > mine.min(Role::Admin) || (mine < Role::Admin && role > Role::Member) {
                return Err(ApiError::Forbidden(format!("you can't invite people as {}", role.as_str())));
            }
            let token = ws::invite(db, w, me, &email, role).await?;
            let url = format!("{}/invite/{}", st.config.public_url, token);
            // With email set up, the invitation is also emailed.
            let emailed = crate::people::email_invitation(&st, me, w, &email, &url).await?;
            json!({ "invite-url": url, "emailed": emailed })
        }
        "workspace.accept-invitation" => {
            let token: String = param(&p, "token")?;
            // (An editor's invitation still needs a seat when it is taken: billing::seat_guard.)
            let w = ws::accept_invitation(&st, &token, me).await?;
            account_events::members_changed(&st.hub, w, &[me]);
            json!({ "workspace-id": w })
        }
        "workspace.update-member" => {
            let w: Uuid = param(&p, "workspace-id")?;
            let mine = ws::require(db, w, &user, Role::Admin).await?;
            let target: Uuid = param(&p, "user-id")?;
            // A role, or the original's {admin, editor} switches.
            let role = match opt_param::<String>(&p, "role")? {
                Some(r) => Role::parse(&r)?,
                None => match (opt_param::<bool>(&p, "admin")?, opt_param::<bool>(&p, "editor")?) {
                    (Some(true), _) => Role::Admin,
                    (_, Some(true)) => Role::Member,
                    (_, Some(false)) => Role::Viewer,
                    _ => return Err(ApiError::BadRequest("role is required".into())),
                },
            };
            let theirs = ws::role(db, w, target).await?.ok_or_else(|| ApiError::NotFound("member".into()))?;
            if (role == Role::Owner || theirs == Role::Owner) && mine != Role::Owner {
                return Err(ApiError::Forbidden("only the owner can hand over ownership or change the owner's role".into()));
            }
            if theirs == Role::Owner && role != Role::Owner {
                // The owner steps down only by handing ownership to someone else.
                return Err(ApiError::Forbidden("make someone else the owner first".into()));
            }
            let mut tx = db.begin().await?;
            if theirs < Role::Member && role >= Role::Member {
                billing::seat_guard(&st, &mut tx, w, target, role).await?;
            }
            if role == Role::Owner && target != me {
                // One owner: handing over makes the previous owner an admin.
                sqlx::query("UPDATE members SET role = 'admin' WHERE workspace_id = $1 AND user_id = $2").bind(w).bind(me).execute(&mut *tx).await?;
            }
            sqlx::query("UPDATE members SET role = $3 WHERE workspace_id = $1 AND user_id = $2")
                .bind(w)
                .bind(target)
                .bind(role.as_str())
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            account_events::members_changed(&st.hub, w, &[target, me]);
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
            // What happens to their private section's files (an admin removing someone
            // chooses; someone leaving gets the default, move-later).
            let delay: Option<String> = if target != me { opt_param(&p, "offboarding-delay")? } else { None };
            let was_member = ws::role(db, w, target).await?.is_some();
            let mut tx = db.begin().await?;
            ws::offboard(&mut tx, w, target, delay.as_deref()).await?;
            tx.commit().await?;
            account_events::members_changed(&st.hub, w, &[target]);
            if was_member {
                crate::offboarding::schedule(&st, w, target, me, delay.as_deref()).await?
            } else {
                json!({})
            }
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
            let plan = if plan == "team" { "teams".to_string() } else { plan };
            // Team: the packs asked for, or enough for the editors now.
            let packs = match p["packs"].as_i64() {
                Some(n) => n,
                None => crate::billing_plans::packs_for(billing::editors(db, w).await?),
            };
            json!({ "url": billing::checkout(&st, w, me, &plan, packs).await? })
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
        "attachment.top-list" => crate::assets::top_list(&st, &user, &p).await?,
        "attachment.complete-upload" => crate::assets::complete(&st, &user, &p).await?,
        "attachment.download" => crate::assets::download_url(&st, &user, &p).await?,
        "assets.get-link-access" => crate::assets::link_access(&st, &user, false, &p).await?,
        "assets.set-link-access" => crate::assets::link_access(&st, &user, true, &p).await?,

        // ---- teams and domains
        a if a.starts_with("team.") => teams::call(&st, &user, a, &p).await?,
        a @ ("workspace.create-domain" | "workspace.get-domain-info" | "workspace.verify-domain"
            | "workspace.update-domain" | "workspace.delete-domain" | "workspace.list-domain-joinable"
            | "workspace.join-by-domain" | "workspace.list-joinable-member-photos") => domains::call(&st, &user, a, &p).await?,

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
            let mut writes: Vec<ItemWrite> = opt_param(&p, "items")?.unwrap_or_default();
            items::repair_writes(&mut writes);
            let origin: Option<Uuid> = opt_param(&p, "connection")?;
            if writes.is_empty() {
                ws::require(db, w, &user, Role::Viewer).await?;
                // A first load: the whole workspace, built once for everyone loading it now.
                if since == 0 {
                    let hidden = teams::hidden_roots(db, w, me).await?;
                    // With per-item settings, what is hidden item by item (member_access.rs).
                    let ctx = crate::member_access::Ctx::load(db, w, me).await?;
                    let hidden_all = if ctx.has_rows() { Some(crate::member_access::hidden_items_in(db, &ctx).await?) } else { None };
                    let snapshot = opt_param::<bool>(&p, "snapshot?")?.unwrap_or(false);
                    let res = st.loads.workspace(db, w, &hidden, hidden_all.as_ref(), snapshot, &headers).await?;
                    crate::usage::egress(w, response_size(&res));
                    return Ok(res);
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
            // What's in a private team the user isn't in, or another member's
            // private section, stays out of their copy (by the lineage of
            // what changed).
            let ctx = crate::member_access::Ctx::load(db, w, me).await?;
            if ctx.has_rows() && !changed.is_empty() {
                // Per-item settings: item by item (member_access.rs).
                let ids: Vec<Uuid> = changed.iter().map(|i| i.item_id).collect();
                let out = crate::member_access::hidden_among(db, &ctx, &ids).await?;
                changed.retain(|i| !out.contains(&i.item_id));
            }
            let hidden: Vec<Uuid> = if ctx.has_rows() { vec![] } else { ctx.hidden.iter().copied().collect() };
            if !hidden.is_empty() && !changed.is_empty() {
                let ids: Vec<Uuid> = changed.iter().map(|i| i.item_id).collect();
                let out: std::collections::HashSet<Uuid> = teams::within_roots(db, &ids, &hidden).await?.into_iter().map(|(id, _)| id).collect();
                changed.retain(|i| !out.contains(&i.item_id));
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
            let mut children = items::children(db, parent).await?;
            // Private teams' and other members' private sections stay out of a member's list.
            let ctx = crate::member_access::Ctx::load(db, item.workspace_id, me).await?;
            if ctx.has_rows() && ctx.role.is_some() {
                // And what per-item settings close (member_access.rs).
                let ids: Vec<Uuid> = children.iter().map(|c| c.item_id).collect();
                let out = crate::member_access::hidden_among(db, &ctx, &ids).await?;
                children.retain(|c| !out.contains(&c.item_id));
            } else if !ctx.hidden.is_empty() {
                children.retain(|c| !ctx.hidden.contains(&c.item_id));
            }
            json!(children)
        }
        "items.sync-shared" => {
            // A shared board or folder and everything in it; with `since`,
            // what in it changed after that stag.
            let item = items::get(db, param(&p, "item-id")?).await?;
            let role = sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            match opt_param::<i64>(&p, "since")?.filter(|s| *s > 0) {
                None => {
                    // Opened by its public access: it is listed as shared with them.
                    sharing::note_public_visit(&st, &item, &user).await?;
                    let snapshot = opt_param::<bool>(&p, "snapshot?")?.unwrap_or(false);
                    let res = st.loads.shared(db, &item, role.as_str(), snapshot, &headers).await?;
                    crate::usage::egress(item.workspace_id, response_size(&res));
                    return Ok(res);
                }
                Some(since) => {
                    let stag = crate::loads::last_stag(db, item.workspace_id).await?;
                    let changed = sharing::subtree_since(db, item.item_id, since).await?;
                    json!({ "role": role.as_str(), "stag": stag, "items": changed })
                }
            }
        }
        a @ ("items.share" | "items.list-shares" | "items.unshare" | "items.get-public-access" | "items.set-public-access" | "items.open-public" | "guests.leave-item"
            | "workspace.get-link-access" | "workspace.set-link-access"
            | "items.list-shared-with-me" | "items.list-inherited-shares" | "items.get-member-access" | "items.set-member-access" | "items.member-access-map") => sharing::call(&st, &user, a, &p).await?,

        other => return Err(ApiError::UnknownAction(other.to_string())),
    };
    Ok(Json(out).into_response())
}

/// The bytes a ready response sends (its body is in memory): egress, for usage.rs.
fn response_size(res: &axum::response::Response) -> usize {
    use http_body::Body as _;
    res.body().size_hint().exact().unwrap_or(0) as usize
}

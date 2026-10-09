//! Workspaces (tenants), their members, roles, invitations and teams.

use serde::Serialize;
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::{hash_secret, new_secret, CurrentUser};
use crate::error::{ApiError, ApiResult};

/// Roles, weakest first.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Role {
    Viewer,
    /// Reads, and writes comments only (the original's comment-only access).
    Commenter,
    Member,
    Admin,
    Owner,
}

impl Role {
    pub fn parse(s: &str) -> ApiResult<Role> {
        match s {
            "viewer" => Ok(Role::Viewer),
            "commenter" => Ok(Role::Commenter),
            "member" => Ok(Role::Member),
            "admin" => Ok(Role::Admin),
            "owner" => Ok(Role::Owner),
            _ => Err(ApiError::BadRequest(format!("unknown role {s}"))),
        }
    }
    pub fn as_str(self) -> &'static str {
        match self {
            Role::Viewer => "viewer",
            Role::Commenter => "commenter",
            Role::Member => "member",
            Role::Admin => "admin",
            Role::Owner => "owner",
        }
    }
}

/// `user`'s role in `workspace`, if a member.
/// A suspended workspace (Platform admin) answers 403 `workspace-suspended`
/// to everyone.
pub async fn role(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<Option<Role>> {
    let r: Option<(String, bool)> = sqlx::query_as(
        "SELECT m.role, w.suspended IS NOT NULL FROM members m JOIN workspaces w USING (workspace_id)
         WHERE m.workspace_id = $1 AND m.user_id = $2 AND w.deleted IS NULL",
    )
    .bind(workspace)
    .bind(user)
    .fetch_optional(db)
    .await?;
    match r {
        Some((_, true)) => Err(suspended()),
        Some((r, false)) => Role::parse(&r).map(Some),
        None => Ok(None),
    }
}

pub fn suspended() -> ApiError {
    ApiError::Coded(
        axum::http::StatusCode::FORBIDDEN,
        "workspace-suspended",
        "This workspace is suspended. Contact the people who run this server.".into(),
    )
}

/// Fails unless `user` has at least `min` in `workspace` (and, for a
/// workspace-scoped token, the token is for that workspace).
pub async fn require(db: &PgPool, workspace: Uuid, user: &CurrentUser, min: Role) -> ApiResult<Role> {
    if user.token_workspace.is_some_and(|w| w != workspace) {
        return Err(ApiError::Forbidden("token is for another workspace".into()));
    }
    match role(db, workspace, user.user_id).await? {
        Some(r) if r >= min => Ok(r),
        Some(_) => Err(ApiError::Forbidden(format!("needs the {} role", min.as_str()))),
        None => Err(ApiError::Forbidden("not a member of this workspace".into())),
    }
}

#[derive(Debug, Serialize, sqlx::FromRow)]
#[serde(rename_all = "kebab-case")]
pub struct WorkspaceInfo {
    pub workspace_id: Uuid,
    pub name: String,
    pub plan: String,
    pub plan_status: String,
    pub role: String,
    pub suspended: bool,
    /// The policy switches (described to the client as `data`).
    #[serde(skip)]
    pub settings: serde_json::Value,
    /// The URL key (`/w/{key}`).
    pub workspace_key: Option<String>,
    /// When the avatar last changed, if there is one (described as `photo-url`).
    #[serde(skip)]
    pub photo_updated: Option<chrono::DateTime<chrono::Utc>>,
}

pub async fn list_for_user(db: &PgPool, user: Uuid) -> ApiResult<Vec<WorkspaceInfo>> {
    Ok(sqlx::query_as(
        "SELECT w.workspace_id, w.name, w.plan, w.plan_status, m.role, w.suspended IS NOT NULL AS suspended, w.settings,
                w.workspace_key, (SELECT p.updated FROM workspace_photos p WHERE p.workspace_id = w.workspace_id) AS photo_updated
         FROM workspaces w JOIN members m USING (workspace_id)
         WHERE m.user_id = $1 AND w.deleted IS NULL ORDER BY w.created",
    )
    .bind(user)
    .fetch_all(db)
    .await?)
}

/// Creates a workspace owned by `owner`, with the root items the client
/// expects (the workspace item, a "My boards" section and the trash).
pub async fn create(db: &PgPool, owner: Uuid, name: &str) -> ApiResult<Uuid> {
    let workspace = Uuid::new_v4();
    let mut tx = db.begin().await?;
    // A new workspace starts its 14-day trial (billing.rs; with billing off it's never limited).
    sqlx::query("INSERT INTO workspaces (workspace_id, name, last_stag, plan, trial_ends) VALUES ($1, $2, 3, 'trial', now() + make_interval(days => $3))")
        .bind(workspace)
        .bind(name)
        .bind(crate::billing::TRIAL_DAYS as i32)
        .execute(&mut *tx)
        .await?;
    sqlx::query("INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, 'owner')")
        .bind(workspace)
        .bind(owner)
        .execute(&mut *tx)
        .await?;
    let section = Uuid::new_v4();
    let roots = [
        (workspace, None, "workspace", name.to_string(), 1),
        (section, Some(workspace), "section", "My boards".to_string(), 2),
        (Uuid::new_v4(), Some(workspace), "trash", String::new(), 3),
    ];
    for (id, parent, ty, title, stag) in roots {
        // Root items carry a plain JSON payload; the client fills in the rest.
        let data = serde_json::json!({ "name": title }).to_string();
        sqlx::query(
            "INSERT INTO items (item_id, workspace_id, parent_id, item_type, data, title, stag, created_by)
             VALUES ($1, $2, $3, $4, $5, $6, $7, $8)",
        )
        .bind(id)
        .bind(workspace)
        .bind(parent)
        .bind(ty)
        .bind(data)
        .bind(title)
        .bind(stag)
        .bind(owner)
        .execute(&mut *tx)
        .await?;
    }
    tx.commit().await?;
    Ok(workspace)
}

#[derive(Debug, Serialize, sqlx::FromRow)]
#[serde(rename_all = "kebab-case")]
pub struct Member {
    pub user_id: Uuid,
    pub email: String,
    pub name: String,
    pub role: String,
    /// The profile photo (`/avatars/…`), if any.
    pub photo_url: Option<String>,
    /// The first word of the name, and the rest (the client names people so).
    #[sqlx(skip)]
    pub first_name: String,
    #[sqlx(skip)]
    pub last_name: String,
}

pub async fn members(db: &PgPool, workspace: Uuid) -> ApiResult<Vec<Member>> {
    let mut members: Vec<Member> = sqlx::query_as(
        "SELECT u.user_id, u.email, u.name, m.role, u.avatar_url AS photo_url FROM members m JOIN users u USING (user_id)
         WHERE m.workspace_id = $1 ORDER BY m.joined",
    )
    .bind(workspace)
    .fetch_all(db)
    .await?;
    for m in &mut members {
        let name = m.name.trim();
        let (first, last) = name.split_once(char::is_whitespace).unwrap_or((name, ""));
        m.first_name = first.to_string();
        m.last_name = last.trim().to_string();
    }
    Ok(members)
}

pub async fn member_count(db: &PgPool, workspace: Uuid) -> ApiResult<i64> {
    Ok(sqlx::query_scalar("SELECT count(*) FROM members WHERE workspace_id = $1")
        .bind(workspace)
        .fetch_one(db)
        .await?)
}

/// Creates an invitation; returns its secret token (sent in the invite link).
pub async fn invite(db: &PgPool, workspace: Uuid, by: Uuid, email: &str, role: Role) -> ApiResult<String> {
    if role == Role::Owner {
        return Err(ApiError::BadRequest("invite as admin, then transfer ownership".into()));
    }
    let token = new_secret();
    sqlx::query(
        "INSERT INTO invitations (invitation_id, workspace_id, email, role, invited_by, token_hash)
         VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (workspace_id, lower(email)) WHERE accepted IS NULL AND revoked IS NULL
         DO UPDATE SET role = EXCLUDED.role, token_hash = EXCLUDED.token_hash, created = now()",
    )
    .bind(Uuid::new_v4())
    .bind(workspace)
    .bind(email.trim())
    .bind(role.as_str())
    .bind(by)
    .bind(hash_secret(&token))
    .execute(db)
    .await?;
    Ok(token)
}

/// `user`'s role in `w`, read in `tx`.
async fn role_of(tx: &mut sqlx::PgConnection, w: Uuid, user: Uuid) -> ApiResult<Option<String>> {
    Ok(sqlx::query_scalar("SELECT role FROM members WHERE workspace_id = $1 AND user_id = $2").bind(w).bind(user).fetch_optional(&mut *tx).await?)
}

/// Accepts invitation `token` as `user`; returns the workspace joined.
pub async fn accept_invitation(st: &crate::state::AppState, token: &str, user: Uuid) -> ApiResult<Uuid> {
    let mut tx = st.db.begin().await?;
    let row: Option<(Uuid, String)> = sqlx::query_as(
        "UPDATE invitations SET accepted = now()
         WHERE token_hash = $1 AND accepted IS NULL AND revoked IS NULL AND created > now() - interval '14 days'
         RETURNING workspace_id, role",
    )
    .bind(hash_secret(token))
    .fetch_optional(&mut *tx)
    .await?;
    let (workspace, role) = row.ok_or_else(|| ApiError::NotFound("invitation".into()))?;
    // An editor's invitation still needs a seat when it is taken (a member already is one).
    if role_of(&mut tx, workspace, user).await?.is_none() {
        crate::billing::seat_guard(st, &mut tx, workspace, user, Role::parse(&role)?).await?;
    }
    sqlx::query(
        "INSERT INTO members (workspace_id, user_id, role) VALUES ($1, $2, $3)
         ON CONFLICT (workspace_id, user_id) DO NOTHING",
    )
    .bind(workspace)
    .bind(user)
    .bind(role)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(workspace)
}

/// Takes `user` out of workspace `w` (a member leaving or removed, or an
/// account deleted): their membership, their teams there, the API tokens
/// scoped to it, their favorites, notifications and role request there.
/// What was in their private section moves (or not) by the workspace's
/// offboarding folder and the `offboarding-delay` (offboarding.rs).
pub async fn offboard(tx: &mut sqlx::Transaction<'_, sqlx::Postgres>, w: Uuid, user: Uuid, _delay: Option<&str>) -> ApiResult<()> {
    sqlx::query("DELETE FROM team_members tm USING teams t WHERE tm.team_id = t.team_id AND t.workspace_id = $1 AND tm.user_id = $2")
        .bind(w)
        .bind(user)
        .execute(&mut **tx)
        .await?;
    for table in ["api_tokens", "favorites", "notifications", "role_requests", "members"] {
        sqlx::query(&format!("DELETE FROM {table} WHERE workspace_id = $1 AND user_id = $2"))
            .bind(w)
            .bind(user)
            .execute(&mut **tx)
            .await?;
    }
    Ok(())
}

/// A workspace's policy switches, from its `settings` (the original's
/// workspace `:data`), with their defaults.
#[derive(Clone, Debug, PartialEq)]
pub struct Settings {
    /// Only admins invite people (`allow-invites` "admin"), or any member
    /// who can edit ("all", the original's default).
    pub admin_only_invites: bool,
    /// Files may be uploaded (`attachments` {"enabled?"}, on by default).
    pub attachments: bool,
    /// Nothing is shared with people outside the workspace (no guests, no
    /// links): `prevent-external-sharing?`, off by default.
    pub prevent_external_sharing: bool,
    /// How long a single sign-on session lasts, in seconds (none: 30 days).
    pub sso_session_secs: Option<i64>,
    /// The offboarding folder (`user-offboarding` {enabled?, parent-id}; offboarding.rs).
    pub offboarding: serde_json::Value,
}

impl Settings {
    pub fn from_value(v: &serde_json::Value) -> Settings {
        Settings {
            admin_only_invites: v["allow-invites"].as_str() == Some("admin"),
            attachments: v["attachments"]["enabled?"].as_bool().unwrap_or(true),
            prevent_external_sharing: v["prevent-external-sharing?"].as_bool().unwrap_or(false),
            sso_session_secs: v["saml"]["custom-timeout-secs"].as_i64(),
            offboarding: if v["user-offboarding"].is_object() {
                v["user-offboarding"].clone()
            } else {
                serde_json::json!({ "enabled?": false, "parent-id": null })
            },
        }
    }

    /// The settings as the client reads them (every key, defaults filled in).
    pub fn to_value(&self) -> serde_json::Value {
        serde_json::json!({
            "allow-invites": if self.admin_only_invites { "admin" } else { "all" },
            "attachments": { "enabled?": self.attachments },
            "prevent-external-sharing?": self.prevent_external_sharing,
            "saml": { "custom-timeout-secs": self.sso_session_secs },
            "user-offboarding": self.offboarding,
        })
    }
}

pub async fn settings(db: &PgPool, workspace: Uuid) -> ApiResult<Settings> {
    let v: Option<serde_json::Value> = sqlx::query_scalar("SELECT settings FROM workspaces WHERE workspace_id = $1")
        .bind(workspace)
        .fetch_optional(db)
        .await?;
    Ok(Settings::from_value(&v.unwrap_or_default()))
}

/// `current` with the changes in `delta` (workspace.update's `data`); only
/// the known switches, each checked.
pub fn merge_settings(current: &serde_json::Value, delta: &serde_json::Value) -> ApiResult<serde_json::Value> {
    let bad = |k: &str| ApiError::BadRequest(format!("data: {k}"));
    let mut out = if current.is_object() { current.clone() } else { serde_json::json!({}) };
    let Some(delta) = delta.as_object() else { return Err(bad("must be a map")) };
    for (k, v) in delta {
        match k.as_str() {
            "allow-invites" => {
                let s = v.as_str().map(|s| s.trim_start_matches(':')).filter(|s| *s == "admin" || *s == "all").ok_or_else(|| bad(k))?;
                out[k] = serde_json::Value::String(s.into());
            }
            "attachments" => {
                let on = v["enabled?"].as_bool().ok_or_else(|| bad(k))?;
                out[k] = serde_json::json!({ "enabled?": on });
            }
            "prevent-external-sharing?" => {
                out[k] = serde_json::Value::Bool(v.as_bool().ok_or_else(|| bad(k))?);
            }
            // The SSO session timeout (the original's saml.custom-timeout-secs):
            // between an hour and 30 days, or null for none.
            "saml" => {
                let secs = &v["custom-timeout-secs"];
                if secs.is_null() {
                    out[k] = serde_json::json!({});
                } else {
                    let n = secs.as_f64().filter(|n| (3600.0..=30.0 * 24.0 * 3600.0).contains(n)).ok_or_else(|| bad(k))?;
                    out[k] = serde_json::json!({ "custom-timeout-secs": n.round() as i64 });
                }
            }
            // The offboarding folder (offboarding.rs): {enabled?, parent-id}.
            "user-offboarding" => {
                let enabled = v["enabled?"].as_bool().ok_or_else(|| bad(k))?;
                let parent = match &v["parent-id"] {
                    serde_json::Value::Null => serde_json::Value::Null,
                    serde_json::Value::String(s) if uuid::Uuid::parse_str(s).is_ok() => serde_json::Value::String(s.clone()),
                    _ => return Err(bad(k)),
                };
                if enabled && parent.is_null() {
                    return Err(bad(k));
                }
                out[k] = serde_json::json!({ "enabled?": enabled, "parent-id": parent });
            }
            // Kept as the client sends it (the search index's language).
            "search-index" => {
                out[k] = v.clone();
            }
            other => return Err(bad(other)),
        }
    }
    Ok(out)
}

#[cfg(test)]
mod settings_tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn defaults_and_changes() {
        let s = Settings::from_value(&json!({}));
        assert!(!s.admin_only_invites && s.attachments && !s.prevent_external_sharing && s.sso_session_secs.is_none());
        let v = merge_settings(&json!({}), &json!({"allow-invites": ":admin"})).unwrap();
        assert!(Settings::from_value(&v).admin_only_invites);
        let v = merge_settings(&json!({}), &json!({"saml": {"custom-timeout-secs": 7200}})).unwrap();
        assert_eq!(Settings::from_value(&v).sso_session_secs, Some(7200));
        assert!(merge_settings(&json!({}), &json!({"saml": {"custom-timeout-secs": 60}})).is_err());
        let v = merge_settings(&json!({}), &json!({"allow-invites": ":all", "attachments": {"enabled?": false}})).unwrap();
        let s = Settings::from_value(&v);
        assert!(!s.admin_only_invites && !s.attachments);
        assert!(merge_settings(&json!({}), &json!({"allow-invites": "everyone"})).is_err());
        assert!(merge_settings(&json!({}), &json!({"owner": "me"})).is_err());
    }
}

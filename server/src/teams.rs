//! Teams: groups of members inside a workspace, which items can be shared
//! with. Actions by the original's names (`team.*`).
//!
//! A team has a section in the workspace's item tree (its boards live there),
//! an icon and a color. A private team's section, and everything inside it,
//! is seen and written only by the team's members: `hidden_items` is what the
//! sync, the live socket and the item reads leave out for everyone else.

use std::collections::HashSet;

use serde_json::{json, Value};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::items::{self, ItemWrite};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

/// The ids of the items `user` may not see in `workspace`: the sections of the
/// private teams they aren't in, others' private sections, and everything
/// inside them; and what a per-item setting closes to them, less what one
/// opens (member_access.rs). Empty (and cheap) when there are none.
pub async fn hidden_items(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<HashSet<Uuid>> {
    crate::member_access::hidden_items(db, workspace, user).await
}

/// The sections of the private teams in `workspace` that `user` isn't in,
/// and the other members' private sections (private_sections.rs): what lies
/// inside them (has one of them in its lineage) is hidden from them.
pub async fn hidden_roots(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<HashSet<Uuid>> {
    Ok(sqlx::query_scalar(&format!(
        "SELECT t.section_id FROM teams t
         WHERE t.workspace_id = $1 AND t.private AND t.section_id IS NOT NULL
           AND NOT EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = t.team_id AND tm.user_id = $2)
         UNION ALL {}",
        crate::private_sections::OTHERS_SQL
    ))
    .bind(workspace)
    .bind(user)
    .fetch_all(db)
    .await?
    .into_iter()
    .collect())
}

/// The people who may see `item` when it lies inside a private team's section:
/// that team's members; inside a member's private section: that member. None
/// when it doesn't.
pub async fn private_audience(db: &PgPool, item: Uuid) -> ApiResult<Option<HashSet<Uuid>>> {
    let lineage = crate::sharing::lineage(db, item).await?;
    // A per-item setting decides first (member_access.rs).
    if let Some(audience) = crate::member_access::audience(db, item, &lineage).await? {
        return Ok(Some(audience));
    }
    // In someone's private section: theirs alone.
    if let Some(owner) = crate::private_sections::owner_of(db, &lineage).await? {
        return Ok(Some(HashSet::from([owner])));
    }
    let team: Option<Uuid> = sqlx::query_scalar("SELECT team_id FROM teams WHERE private AND section_id = ANY($1)")
        .bind(&lineage)
        .fetch_optional(db)
        .await?;
    let Some(team) = team else { return Ok(None) };
    Ok(Some(team_users(db, team).await.into_iter().collect()))
}

/// Fails when `writes` touch an item `user` may not see, or put one into a
/// private team's section they aren't in; or change something in a team's
/// section where `user` may only read (a viewer of the team, or someone
/// outside an open team whose default member role is viewer).
pub async fn check_writes(db: &PgPool, workspace: Uuid, user: Uuid, writes: &[ItemWrite]) -> ApiResult<()> {
    // Per-item settings: each write by the access to what it changes and to
    // where it goes (member_access.rs).
    let ctx = crate::member_access::Ctx::load(db, workspace, user).await?;
    if ctx.has_rows() && ctx.role.is_some() {
        let mut ids: Vec<Uuid> = writes.iter().flat_map(|w| std::iter::once(w.item_id).chain(w.parent_id)).collect();
        ids.sort();
        ids.dedup();
        let lineages = crate::sharing::lineages(db, &ids).await?;
        for w in writes {
            let mut least: Option<Option<Role>> = None;
            for lineage in [lineages.get(&w.item_id), w.parent_id.and_then(|p| lineages.get(&p))].into_iter().flatten() {
                let a = ctx.access(lineage);
                least = Some(match least { None => a, Some(b) => b.min(a) });
            }
            match least {
                Some(None) => return Err(ApiError::Forbidden("this hasn't been shared with you".into())),
                Some(Some(r)) if r < Role::Member => items::check_writer(db, r, user, std::slice::from_ref(w)).await?,
                _ => {}
            }
        }
        return Ok(());
    }
    // (By the lineage of what is written, not by everything in the sections:
    // with a private section per member, those are much of the workspace.)
    let hidden = hidden_roots(db, workspace, user).await?;
    let read_only = read_only_roots(db, workspace, user).await?;
    if hidden.is_empty() && read_only.is_empty() {
        return Ok(());
    }
    let mut ids: Vec<Uuid> = writes.iter().flat_map(|w| std::iter::once(w.item_id).chain(w.parent_id)).collect();
    ids.sort();
    ids.dedup();
    let roots: Vec<Uuid> = hidden.iter().chain(read_only.iter()).copied().collect();
    let hits = within_roots(db, &ids, &roots).await?;
    if hits.iter().any(|(_, r)| hidden.contains(r)) {
        return Err(ApiError::Forbidden("this belongs to a private team".into()));
    }
    if hits.iter().any(|(_, r)| read_only.contains(r)) {
        return Err(ApiError::Forbidden("you can only view this team's boards".into()));
    }
    Ok(())
}

/// Which of `ids` lie in one of `roots` (are one, or have one among their
/// ancestors): (id, root) pairs. One query up from `ids`, however much the
/// roots hold.
pub async fn within_roots(db: &PgPool, ids: &[Uuid], roots: &[Uuid]) -> ApiResult<Vec<(Uuid, Uuid)>> {
    if ids.is_empty() || roots.is_empty() {
        return Ok(vec![]);
    }
    Ok(sqlx::query_as(
        "WITH RECURSIVE up(start, item_id, parent_id, workspace_id, depth) AS (
             SELECT item_id, item_id, parent_id, workspace_id, 0 FROM items WHERE item_id = ANY($1)
             UNION ALL
             SELECT up.start, i.item_id, i.parent_id, i.workspace_id, up.depth + 1 FROM items i JOIN up ON i.item_id = up.parent_id AND i.workspace_id = up.workspace_id WHERE up.depth < 64)
         SELECT start, item_id FROM up WHERE item_id = ANY($2)",
    )
    .bind(ids)
    .bind(roots)
    .fetch_all(db)
    .await?)
}

/// Whether the top-level section `section` of `workspace` is hidden from
/// `user`: a private team's they aren't in, or another member's private section.
pub async fn section_hidden(db: &PgPool, workspace: Uuid, user: Uuid, section: Uuid) -> ApiResult<bool> {
    Ok(sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM teams t WHERE t.workspace_id = $1 AND t.section_id = $3 AND t.private
                          AND NOT EXISTS (SELECT 1 FROM team_members tm WHERE tm.team_id = t.team_id AND tm.user_id = $2))
             OR EXISTS (SELECT 1 FROM private_sections WHERE workspace_id = $1 AND section_id = $3 AND user_id <> $2)",
    )
    .bind(workspace)
    .bind(user)
    .bind(section)
    .fetch_one(db)
    .await?)
}

/// Every private section of `workspace` (private teams' and members'), and
/// the items with a members' access setting (member_access.rs): what a first
/// load shared by all members leaves out (loads.rs).
pub async fn private_roots(db: &PgPool, workspace: Uuid) -> ApiResult<Vec<Uuid>> {
    Ok(sqlx::query_scalar(
        "SELECT section_id FROM teams WHERE workspace_id = $1 AND private AND section_id IS NOT NULL
         UNION SELECT section_id FROM private_sections WHERE workspace_id = $1
         UNION SELECT item_id FROM item_member_access WHERE workspace_id = $1",
    )
    .bind(workspace)
    .fetch_all(db)
    .await?)
}

/// The sections of the teams of `workspace` where `user` may only read.
pub async fn read_only_roots(db: &PgPool, workspace: Uuid, user: Uuid) -> ApiResult<HashSet<Uuid>> {
    let roots: Vec<Uuid> = sqlx::query_scalar(
        "SELECT t.section_id FROM teams t
         LEFT JOIN team_members tm ON tm.team_id = t.team_id AND tm.user_id = $2
         WHERE t.workspace_id = $1 AND t.section_id IS NOT NULL
           AND (tm.role = 'viewer' OR (tm.role IS NULL AND t.default_role = 'viewer'))
           AND NOT EXISTS (SELECT 1 FROM members m WHERE m.workspace_id = $1 AND m.user_id = $2 AND m.role IN ('admin', 'owner'))",
    )
    .bind(workspace)
    .bind(user)
    .fetch_all(db)
    .await?;
    Ok(roots.into_iter().collect())
}

#[derive(sqlx::FromRow)]
struct TeamRow {
    team_id: Uuid,
    workspace_id: Uuid,
    name: String,
    icon: Option<String>,
    color: Option<String>,
    private: bool,
    section_id: Option<Uuid>,
    home_item_id: Option<Uuid>,
    default_role: String,
    hide_home_tab_intro: bool,
}

const TEAM_COLUMNS: &str = "team_id, workspace_id, name, icon, color, private, section_id, home_item_id, default_role, hide_home_tab_intro";

/// `role` is the caller's role in the team, `admin` whether they manage it (a team admin, or a workspace admin).
fn team_json(row: &TeamRow, members: i64, role: Option<&str>, admin: bool) -> Value {
    json!({ "team-id": row.team_id, "name": row.name, "member-count": members, "icon": row.icon, "color": row.color,
            "private?": row.private, "section-id": row.section_id, "member?": role.is_some(), "admin?": admin || role == Some("admin"),
            "role": role, "home-item-id": row.home_item_id, "default-role": row.default_role,
            "hide-home-tab-intro?": row.hide_home_tab_intro })
}

async fn team_row(db: &PgPool, team: Uuid) -> ApiResult<TeamRow> {
    sqlx::query_as(&format!("SELECT {TEAM_COLUMNS} FROM teams WHERE team_id = $1"))
        .bind(team)
        .fetch_optional(db)
        .await?
        .ok_or_else(|| ApiError::NotFound("team".into()))
}

async fn team_role(db: &PgPool, team: Uuid, user: Uuid) -> ApiResult<Option<String>> {
    Ok(sqlx::query_scalar("SELECT role FROM team_members WHERE team_id = $1 AND user_id = $2")
        .bind(team)
        .bind(user)
        .fetch_optional(db)
        .await?)
}

/// A team's section item: named after the team, in the workspace's tree.
fn section_write(section: Uuid, workspace: Uuid, team: Uuid, name: &str, deleted: bool) -> ItemWrite {
    ItemWrite { restore: false,
        item_id: section,
        parent_id: Some(workspace),
        item_type: "section".into(),
        data: json!({ "name": name, "team-id": team }).to_string(),
        title: name.to_string(),
        deleted,
    }
}

/// Tells the workspace its teams changed and the `users` whose access to a
/// private team's section did, who read it all again.
fn announce(st: &AppState, w: Uuid, users: &[Uuid]) {
    st.hub.publish(w, Event::Account { event: "teams".into(), workspace_id: Some(w) });
    for u in users {
        st.hub.publish(*u, Event::Account { event: "team-access".into(), workspace_id: Some(w) });
    }
}

async fn team_users(db: &PgPool, team: Uuid) -> Vec<Uuid> {
    sqlx::query_scalar("SELECT user_id FROM team_members WHERE team_id = $1").bind(team).fetch_all(db).await.unwrap_or_default()
}

async fn require_private_plan(st: &AppState, w: Uuid) -> ApiResult<()> {
    let plan: String = sqlx::query_scalar("SELECT plan FROM workspaces WHERE workspace_id = $1").bind(w).fetch_one(&st.db).await?;
    if crate::billing::plan_features(st.config.billing, &plan)["private-teams"] == json!(false) {
        return Err(ApiError::Forbidden("private teams need the Teams plan".into()));
    }
    Ok(())
}

async fn team_workspace(st: &AppState, team: Uuid) -> ApiResult<Uuid> {
    sqlx::query_scalar("SELECT workspace_id FROM teams WHERE team_id = $1")
        .bind(team)
        .fetch_optional(&st.db)
        .await?
        .ok_or_else(|| ApiError::NotFound("team".into()))
}

/// Whether `user` may manage `team`: a workspace admin, or a team admin.
async fn require_team_admin(st: &AppState, team: Uuid, user: &CurrentUser) -> ApiResult<()> {
    let w = team_workspace(st, team).await?;
    if ws::require(&st.db, w, user, Role::Admin).await.is_ok() {
        return Ok(());
    }
    ws::require(&st.db, w, user, Role::Member).await?;
    let role: Option<String> = sqlx::query_scalar("SELECT role FROM team_members WHERE team_id = $1 AND user_id = $2")
        .bind(team)
        .bind(user.user_id)
        .fetch_optional(&st.db)
        .await?;
    if role.as_deref() == Some("admin") {
        Ok(())
    } else {
        Err(ApiError::Forbidden("needs a team admin".into()))
    }
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    Ok(match action {
        "team.create" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Member).await?;
            let name: String = get(p, "name")?;
            let private = p.get("private?").and_then(Value::as_bool).unwrap_or(false);
            if private {
                require_private_plan(st, w).await?;
            }
            let icon = p.get("icon").and_then(Value::as_str).map(str::to_string);
            let color = p.get("color").and_then(Value::as_str).map(str::to_string);
            let team = Uuid::new_v4();
            let section = Uuid::new_v4();
            let mut tx = db.begin().await?;
            sqlx::query("INSERT INTO teams (team_id, workspace_id, name, icon, color, private, section_id) VALUES ($1, $2, $3, $4, $5, $6, $7)")
                .bind(team)
                .bind(w)
                .bind(name.trim())
                .bind(icon)
                .bind(color)
                .bind(private)
                .bind(section)
                .execute(&mut *tx)
                .await?;
            sqlx::query("INSERT INTO team_members (team_id, user_id, role) VALUES ($1, $2, 'admin')")
                .bind(team)
                .bind(user.user_id)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            if let Err(e) = items::write_unchecked(db, &st.hub, w, user.user_id, vec![section_write(section, w, team, name.trim(), false)], None).await {
                sqlx::query("DELETE FROM teams WHERE team_id = $1").bind(team).execute(db).await?;
                return Err(e);
            }
            announce(st, w, &[]);
            json!({ "team-id": team, "section-id": section })
        }
        "team.get-workspace-teams" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let admin = ws::require(db, w, user, Role::Admin).await.is_ok();
            let rows: Vec<TeamRow> = sqlx::query_as(&format!("SELECT {TEAM_COLUMNS} FROM teams WHERE workspace_id = $1 ORDER BY created"))
                .bind(w)
                .fetch_all(db)
                .await?;
            let mut out = vec![];
            for r in rows {
                let n: i64 = sqlx::query_scalar("SELECT count(*) FROM team_members WHERE team_id = $1").bind(r.team_id).fetch_one(db).await?;
                let role = team_role(db, r.team_id, user.user_id).await?;
                // A private team shows only to its members and to the workspace's admins, who manage it.
                if r.private && role.is_none() && !admin {
                    continue;
                }
                out.push(team_json(&r, n, role.as_deref(), admin));
            }
            json!(out)
        }
        "team.get-team" | "team.get-members" => {
            let team: Uuid = get(p, "team-id")?;
            let row = team_row(db, team).await?;
            ws::require(db, row.workspace_id, user, Role::Viewer).await?;
            let members: Vec<(Uuid, String, String, String)> = sqlx::query_as(
                "SELECT u.user_id, u.email, u.name, tm.role FROM team_members tm JOIN users u USING (user_id) WHERE tm.team_id = $1",
            )
            .bind(team)
            .fetch_all(db)
            .await?;
            let role = members.iter().find(|m| m.0 == user.user_id).map(|m| m.3.clone());
            let admin = ws::require(db, row.workspace_id, user, Role::Admin).await.is_ok();
            if row.private && role.is_none() && !admin {
                return Err(ApiError::Forbidden("this team is private".into()));
            }
            let mut out = team_json(&row, members.len() as i64, role.as_deref(), admin);
            out["members"] = json!(members
                .into_iter()
                .map(|(id, email, name, role)| json!({"user-id": id, "email": email, "name": name, "role": role}))
                .collect::<Vec<_>>());
            out
        }
        "team.update" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let row = team_row(db, team).await?;
            let name = p.get("name").and_then(Value::as_str).map(|n| n.trim().to_string()).unwrap_or_else(|| row.name.clone());
            let icon = if p.get("icon").is_some() { p["icon"].as_str().map(str::to_string) } else { row.icon.clone() };
            let color = if p.get("color").is_some() { p["color"].as_str().map(str::to_string) } else { row.color.clone() };
            let private = p.get("private?").and_then(Value::as_bool).unwrap_or(row.private);
            if private && !row.private {
                require_private_plan(st, row.workspace_id).await?;
            }
            // The team's home tab: a board or doc right in its section (null removes it).
            // Original: team.state.home (set-team-home, remove-team-home).
            let home = if p.get("home-item-id").is_some() {
                match p["home-item-id"].as_str() {
                    None => None,
                    Some(s) => {
                        let id = Uuid::parse_str(s).map_err(|_| ApiError::BadRequest("home-item-id".into()))?;
                        let item = items::get(db, id).await?;
                        if item.item_type != "file" || item.deleted.is_some() || item.parent_id.is_none() || item.parent_id != row.section_id {
                            return Err(ApiError::BadRequest("a team's home is a board or doc in its section".into()));
                        }
                        Some(id)
                    }
                }
            } else {
                row.home_item_id
            };
            let default_role = match p.get("default-role").and_then(Value::as_str).map(|r| r.trim_start_matches(':')) {
                Some(r @ ("editor" | "viewer")) => r.to_string(),
                Some(_) => return Err(ApiError::BadRequest("default-role is editor or viewer".into())),
                None => row.default_role.clone(),
            };
            let hide_intro = p.get("hide-home-tab-intro?").and_then(Value::as_bool).unwrap_or(row.hide_home_tab_intro);
            sqlx::query(
                "UPDATE teams SET name = $2, icon = $3, color = $4, private = $5, home_item_id = $6, default_role = $7,
                        hide_home_tab_intro = $8 WHERE team_id = $1",
            )
            .bind(team)
            .bind(&name)
            .bind(icon)
            .bind(color)
            .bind(private)
            .bind(home)
            .bind(&default_role)
            .bind(hide_intro)
            .execute(db)
            .await?;
            // The section is named after the team.
            if let (Some(section), true) = (row.section_id, name != row.name) {
                items::write_unchecked(db, &st.hub, row.workspace_id, user.user_id, vec![section_write(section, row.workspace_id, team, &name, false)], None)
                    .await?;
            }
            // Making a team private (or open) changes who sees its section.
            let users = if private != row.private { team_users(db, team).await } else { vec![] };
            announce(st, row.workspace_id, &users);
            json!({})
        }
        "team.delete" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let row = team_row(db, team).await?;
            let users = team_users(db, team).await;
            // The section and everything in it are deleted with the team (not left
            // behind, visible, once the team no longer hides them).
            if let Some(section) = row.section_id {
                let mut writes: Vec<ItemWrite> = crate::sharing::subtree(db, section)
                    .await?
                    .into_iter()
                    .filter(|i| i.item_id != section && i.deleted.is_none())
                    .map(|i| ItemWrite { restore: false, item_id: i.item_id, parent_id: i.parent_id, item_type: i.item_type, data: i.data, title: i.title, deleted: true })
                    .collect();
                writes.push(section_write(section, row.workspace_id, team, &row.name, true));
                items::write_unchecked(db, &st.hub, row.workspace_id, user.user_id, writes, None).await?;
            }
            sqlx::query("DELETE FROM teams WHERE team_id = $1").bind(team).execute(db).await?;
            announce(st, row.workspace_id, &if row.private { users } else { vec![] });
            json!({})
        }
        "team.add-members" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let w = team_workspace(st, team).await?;
            let users: Vec<Uuid> = get(p, "user-ids")?;
            let joiner_role = if team_row(db, team).await?.default_role == "viewer" { "viewer" } else { "member" };
            for u in &users {
                // Only workspace members can join a team.
                if ws::role(db, w, *u).await?.is_none() {
                    return Err(ApiError::BadRequest(format!("{u} isn't a member of the workspace")));
                }
                sqlx::query("INSERT INTO team_members (team_id, user_id, role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
                    .bind(team)
                    .bind(u)
                    .bind(joiner_role)
                    .execute(db)
                    .await?;
            }
            let private = team_row(db, team).await?.private;
            announce(st, w, &if private { users } else { vec![] });
            json!({})
        }
        "team.join" => {
            // Anyone in the workspace may join an open team; a private one takes its admins' word.
            let team: Uuid = get(p, "team-id")?;
            let row = team_row(db, team).await?;
            ws::require(db, row.workspace_id, user, Role::Member).await?;
            if row.private {
                return Err(ApiError::Forbidden("a private team takes members by invitation".into()));
            }
            sqlx::query("INSERT INTO team_members (team_id, user_id, role) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING")
                .bind(team)
                .bind(user.user_id)
                .bind(if row.default_role == "viewer" { "viewer" } else { "member" })
                .execute(db)
                .await?;
            announce(st, row.workspace_id, &[]);
            json!({})
        }
        "team.update-member" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let target: Uuid = get(p, "user-id")?;
            let role: String = get(p, "role")?;
            let role = if role == "editor" { "member".to_string() } else { role };
            if !["admin", "member", "viewer"].contains(&role.as_str()) {
                return Err(ApiError::BadRequest("role is admin, member (editor) or viewer".into()));
            }
            sqlx::query("UPDATE team_members SET role = $3 WHERE team_id = $1 AND user_id = $2")
                .bind(team)
                .bind(target)
                .bind(role)
                .execute(db)
                .await?;
            json!({})
        }
        "team.remove-member" => {
            let team: Uuid = get(p, "team-id")?;
            let target: Uuid = get(p, "user-id")?;
            if target != user.user_id {
                require_team_admin(st, team, user).await?;
            } else {
                // Leaving a team (the original's Leave team): its last admin, with others still in it,
                // makes someone else an admin first, unless a workspace admin manages it anyway.
                let (admins, others): (i64, i64) = sqlx::query_as(
                    "SELECT count(*) FILTER (WHERE role = 'admin' AND user_id <> $2), count(*) FILTER (WHERE user_id <> $2)
                     FROM team_members WHERE team_id = $1",
                )
                .bind(team)
                .bind(target)
                .fetch_one(db)
                .await?;
                let me_admin = team_role(db, team, target).await?.as_deref() == Some("admin");
                if me_admin && admins == 0 && others > 0 {
                    return Err(ApiError::Coded(
                        axum::http::StatusCode::CONFLICT,
                        "last-team-admin",
                        "Make someone else a team admin before you leave.".into(),
                    ));
                }
            }
            sqlx::query("DELETE FROM team_members WHERE team_id = $1 AND user_id = $2").bind(team).bind(target).execute(db).await?;
            let row = team_row(db, team).await?;
            announce(st, row.workspace_id, &if row.private { vec![target] } else { vec![] });
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

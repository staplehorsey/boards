//! Teams: groups of members inside a workspace, which items can be shared
//! with. Actions by the original's names (`team.*`).

use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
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
            let team = Uuid::new_v4();
            let mut tx = db.begin().await?;
            sqlx::query("INSERT INTO teams (team_id, workspace_id, name) VALUES ($1, $2, $3)")
                .bind(team)
                .bind(w)
                .bind(name.trim())
                .execute(&mut *tx)
                .await?;
            sqlx::query("INSERT INTO team_members (team_id, user_id, role) VALUES ($1, $2, 'admin')")
                .bind(team)
                .bind(user.user_id)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            json!({ "team-id": team })
        }
        "team.get-workspace-teams" => {
            let w: Uuid = get(p, "workspace-id")?;
            ws::require(db, w, user, Role::Viewer).await?;
            let rows: Vec<(Uuid, String, i64)> = sqlx::query_as(
                "SELECT t.team_id, t.name, count(tm.user_id) FROM teams t LEFT JOIN team_members tm USING (team_id)
                 WHERE t.workspace_id = $1 GROUP BY t.team_id ORDER BY t.created",
            )
            .bind(w)
            .fetch_all(db)
            .await?;
            json!(rows.into_iter().map(|(id, name, n)| json!({"team-id": id, "name": name, "member-count": n})).collect::<Vec<_>>())
        }
        "team.get-team" | "team.get-members" => {
            let team: Uuid = get(p, "team-id")?;
            let w = team_workspace(st, team).await?;
            ws::require(db, w, user, Role::Viewer).await?;
            let name: String = sqlx::query_scalar("SELECT name FROM teams WHERE team_id = $1").bind(team).fetch_one(db).await?;
            let members: Vec<(Uuid, String, String, String)> = sqlx::query_as(
                "SELECT u.user_id, u.email, u.name, tm.role FROM team_members tm JOIN users u USING (user_id) WHERE tm.team_id = $1",
            )
            .bind(team)
            .fetch_all(db)
            .await?;
            json!({ "team-id": team, "name": name,
                    "members": members.into_iter().map(|(id, email, name, role)| json!({"user-id": id, "email": email, "name": name, "role": role})).collect::<Vec<_>>() })
        }
        "team.update" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let name: String = get(p, "name")?;
            sqlx::query("UPDATE teams SET name = $2 WHERE team_id = $1").bind(team).bind(name.trim()).execute(db).await?;
            json!({})
        }
        "team.delete" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            sqlx::query("DELETE FROM teams WHERE team_id = $1").bind(team).execute(db).await?;
            json!({})
        }
        "team.add-members" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let w = team_workspace(st, team).await?;
            let users: Vec<Uuid> = get(p, "user-ids")?;
            for u in users {
                // Only workspace members can join a team.
                if ws::role(db, w, u).await?.is_none() {
                    return Err(ApiError::BadRequest(format!("{u} isn't a member of the workspace")));
                }
                sqlx::query("INSERT INTO team_members (team_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING")
                    .bind(team)
                    .bind(u)
                    .execute(db)
                    .await?;
            }
            json!({})
        }
        "team.update-member" => {
            let team: Uuid = get(p, "team-id")?;
            require_team_admin(st, team, user).await?;
            let target: Uuid = get(p, "user-id")?;
            let role: String = get(p, "role")?;
            if role != "admin" && role != "member" {
                return Err(ApiError::BadRequest("role is admin or member".into()));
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
            }
            sqlx::query("DELETE FROM team_members WHERE team_id = $1 AND user_id = $2").bind(team).bind(target).execute(db).await?;
            json!({})
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

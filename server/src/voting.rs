//! Voting on a board (the original's voting sessions, "Start voting" in the
//! board's All tools menu): someone with edit access starts a session with a
//! number of votes per person (or unlimited) and optionally a timer; everyone
//! with edit access puts votes on objects, and sees only their own until the
//! session ends, when everyone sees the totals and who voted what.
//!
//! One session runs at a time per board. A session ends when someone ends it
//! (the one who started it, or an admin) or when its timer runs out. Clients
//! hear of a start or an end as `{"type":"voting","board-id":…,"session-id":…}`
//! and read the session again with `voting.get`.

use std::collections::BTreeMap;

use axum::http::StatusCode;
use chrono::{DateTime, Duration, Utc};
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::items;
use crate::sharing;
use crate::state::AppState;
use crate::workspaces::Role;

type SessionRow = (Uuid, Uuid, Option<Uuid>, Option<i32>, DateTime<Utc>, Option<DateTime<Utc>>, Option<DateTime<Utc>>);

const COLUMNS: &str = "session_id, workspace_id, started_by, votes_per_person, started, ends_at, ended";

fn running(row: &SessionRow) -> bool {
    row.6.is_none() && row.5.is_none_or(|e| e > Utc::now())
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

async fn board_item(st: &AppState, user: &CurrentUser, board: Uuid, min: Role) -> ApiResult<items::Item> {
    let item = items::get(&st.db, board).await?;
    if item.item_type != "file" {
        return Err(ApiError::BadRequest("voting is on boards".into()));
    }
    sharing::require_item(st, &item, user, min).await?;
    Ok(item)
}

async fn latest(st: &AppState, board: Uuid) -> ApiResult<Option<SessionRow>> {
    Ok(sqlx::query_as(&format!("SELECT {COLUMNS} FROM voting_sessions WHERE board_id = $1 ORDER BY started DESC LIMIT 1"))
        .bind(board)
        .fetch_optional(&st.db)
        .await?)
}

fn announce(st: &AppState, workspace: Uuid, board: Uuid, session: Uuid) {
    st.hub.publish(workspace, Event::Voting { board_id: board, session_id: session });
}

/// The session as the caller may see it: their own votes, and once it has
/// ended everyone's.
async fn describe(st: &AppState, row: &SessionRow, me: Uuid) -> ApiResult<Value> {
    let (session, _, started_by, per_person, started, ends_at, _) = row;
    let is_running = running(row);
    let mine: Vec<(Uuid, i32)> = sqlx::query_as("SELECT object_id, count FROM votes WHERE session_id = $1 AND user_id = $2")
        .bind(session)
        .bind(me)
        .fetch_all(&st.db)
        .await?;
    let used: i32 = mine.iter().map(|(_, c)| c).sum();
    let mut out = json!({
        "session-id": session,
        "started-by": started_by,
        "votes-per-person": per_person,
        "started": started.timestamp_millis(),
        "ends-at": ends_at.map(|e| e.timestamp_millis()),
        "running?": is_running,
        "mine": mine.iter().map(|(o, c)| (o.to_string(), *c)).collect::<BTreeMap<_, _>>(),
        "votes-left": per_person.map(|p| (p - used).max(0)),
    });
    if !is_running {
        let all: Vec<(Uuid, Uuid, i32)> = sqlx::query_as("SELECT user_id, object_id, count FROM votes WHERE session_id = $1")
            .bind(session)
            .fetch_all(&st.db)
            .await?;
        let mut totals: BTreeMap<String, i32> = BTreeMap::new();
        let mut by_user: BTreeMap<String, BTreeMap<String, i32>> = BTreeMap::new();
        for (user, object, count) in all {
            *totals.entry(object.to_string()).or_default() += count;
            by_user.entry(user.to_string()).or_default().insert(object.to_string(), count);
        }
        out["votes"] = json!(totals);
        out["votes-by-user"] = json!(by_user);
    }
    Ok(out)
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let me = user.user_id;
    Ok(match action {
        "voting.start" => {
            let board: Uuid = get(p, "board-id")?;
            let per_person: Option<i32> = match p.get("votes-per-person") {
                None | Some(Value::Null) => None,
                Some(v) => Some(serde_json::from_value::<i32>(v.clone()).ok().filter(|n| (1..=1000).contains(n))
                    .ok_or_else(|| ApiError::BadRequest("votes-per-person: 1 or more, or none for unlimited".into()))?),
            };
            let seconds: Option<i64> = match p.get("duration-seconds") {
                None | Some(Value::Null) => None,
                Some(v) => Some(serde_json::from_value::<i64>(v.clone()).ok().filter(|n| (10..=86400).contains(n))
                    .ok_or_else(|| ApiError::BadRequest("duration-seconds: 10 to 86400".into()))?),
            };
            let item = board_item(st, user, board, Role::Member).await?;
            if let Some(last) = latest(st, board).await? {
                if running(&last) {
                    return Err(ApiError::Coded(StatusCode::CONFLICT, "voting-in-progress", "Voting is already running on this board.".into()));
                }
            }
            let session = Uuid::new_v4();
            sqlx::query(
                "INSERT INTO voting_sessions (session_id, workspace_id, board_id, started_by, votes_per_person, ends_at)
                 VALUES ($1, $2, $3, $4, $5, $6)",
            )
            .bind(session)
            .bind(item.workspace_id)
            .bind(board)
            .bind(me)
            .bind(per_person)
            .bind(seconds.map(|s| Utc::now() + Duration::seconds(s)))
            .execute(&st.db)
            .await?;
            announce(st, item.workspace_id, board, session);
            let row = latest(st, board).await?.expect("just inserted");
            describe(st, &row, me).await?
        }
        "voting.get" => {
            // The running session of the board, else the last one that ended; null with none.
            let board: Uuid = get(p, "board-id")?;
            board_item(st, user, board, Role::Viewer).await?;
            match latest(st, board).await? {
                Some(row) => describe(st, &row, me).await?,
                None => Value::Null,
            }
        }
        "voting.vote" => {
            // `delta` +1 puts a vote on the object, -1 takes one of the caller's back.
            let board: Uuid = get(p, "board-id")?;
            let object: Uuid = get(p, "object-id")?;
            let delta: i32 = get(p, "delta")?;
            if delta != 1 && delta != -1 {
                return Err(ApiError::BadRequest("delta is 1 or -1".into()));
            }
            board_item(st, user, board, Role::Member).await?;
            let row = latest(st, board).await?.filter(running).ok_or_else(|| {
                ApiError::Coded(StatusCode::CONFLICT, "voting-not-running", "Voting isn't running on this board.".into())
            })?;
            let on_board: Option<Uuid> = sqlx::query_scalar(
                "SELECT item_id FROM items WHERE item_id = $1 AND parent_id = $2 AND item_type = 'object' AND deleted IS NULL",
            )
            .bind(object)
            .bind(board)
            .fetch_optional(&st.db)
            .await?;
            if on_board.is_none() {
                return Err(ApiError::NotFound("object".into()));
            }
            let mut tx = st.db.begin().await?;
            // Serialize a person's votes in the session.
            sqlx::query("SELECT session_id FROM voting_sessions WHERE session_id = $1 FOR UPDATE").bind(row.0).fetch_one(&mut *tx).await?;
            let used: i64 = sqlx::query_scalar("SELECT COALESCE(SUM(count), 0) FROM votes WHERE session_id = $1 AND user_id = $2")
                .bind(row.0)
                .bind(me)
                .fetch_one(&mut *tx)
                .await?;
            let have: i32 = sqlx::query_scalar("SELECT count FROM votes WHERE session_id = $1 AND user_id = $2 AND object_id = $3")
                .bind(row.0)
                .bind(me)
                .bind(object)
                .fetch_optional(&mut *tx)
                .await?
                .unwrap_or(0);
            if delta > 0 && row.3.is_some_and(|max| used >= max as i64) {
                return Err(ApiError::Coded(StatusCode::CONFLICT, "no-votes-left", "You have used all of your votes.".into()));
            }
            if delta < 0 && have == 0 {
                return Err(ApiError::Coded(StatusCode::CONFLICT, "no-vote-there", "You have no vote on that to take back.".into()));
            }
            let now = have + delta;
            if now == 0 {
                sqlx::query("DELETE FROM votes WHERE session_id = $1 AND user_id = $2 AND object_id = $3")
                    .bind(row.0).bind(me).bind(object).execute(&mut *tx).await?;
            } else {
                sqlx::query(
                    "INSERT INTO votes (session_id, user_id, object_id, count) VALUES ($1, $2, $3, $4)
                     ON CONFLICT (session_id, user_id, object_id) DO UPDATE SET count = EXCLUDED.count",
                )
                .bind(row.0).bind(me).bind(object).bind(now)
                .execute(&mut *tx)
                .await?;
            }
            tx.commit().await?;
            describe(st, &row, me).await?
        }
        "voting.end" => {
            let board: Uuid = get(p, "board-id")?;
            let item = board_item(st, user, board, Role::Member).await?;
            let row = latest(st, board).await?.filter(running).ok_or_else(|| {
                ApiError::Coded(StatusCode::CONFLICT, "voting-not-running", "Voting isn't running on this board.".into())
            })?;
            if row.2 != Some(me) {
                crate::workspaces::require(&st.db, item.workspace_id, user, Role::Admin).await.map_err(|_| {
                    ApiError::Forbidden("only the person who started the voting, or an admin, can end it".into())
                })?;
            }
            sqlx::query("UPDATE voting_sessions SET ended = now() WHERE session_id = $1").bind(row.0).execute(&st.db).await?;
            announce(st, item.workspace_id, board, row.0);
            let row = latest(st, board).await?.expect("exists");
            describe(st, &row, me).await?
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    })
}

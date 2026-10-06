//! Favorites: each user's pinlist in a workspace (the original's favorites
//! pinlist, `items.state.pinlist`), an ordered list of the items they starred.
//! It's the user's own: nobody else sees it, and it follows them across
//! browsers (the account event `favorites`, on their own channel).
//!
//! - `favorites.list {workspace-id}` → `[{item-id, idx}]` in order.
//! - `favorites.add {workspace-id, item-id}`: puts the item last (an item
//!   already there stays where it is); the caller needs to be able to read it.
//! - `favorites.remove {workspace-id, item-id}`.
//! - `favorites.reorder {workspace-id, item-id, before-id?}`: moves the item
//!   before `before-id`, or last without it.
//!
//! Every answer is `{items: [{item-id, idx}]}`, the list as it is now.

use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::{ApiError, ApiResult};
use crate::hub::Event;
use crate::items;
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};

pub fn handles(action: &str) -> bool {
    matches!(action, "favorites.list" | "favorites.add" | "favorites.remove" | "favorites.reorder")
}

fn get<T: serde::de::DeserializeOwned>(p: &Value, key: &str) -> ApiResult<T> {
    serde_json::from_value(p.get(key).cloned().unwrap_or(Value::Null)).map_err(|e| ApiError::BadRequest(format!("{key}: {e}")))
}

/// The user's favorites in `w`, in order.
pub async fn list(st: &AppState, w: Uuid, user: Uuid) -> ApiResult<Value> {
    let rows: Vec<(Uuid, i64)> = sqlx::query_as("SELECT item_id, idx FROM favorites WHERE workspace_id = $1 AND user_id = $2 ORDER BY idx, created")
        .bind(w)
        .bind(user)
        .fetch_all(&st.db)
        .await?;
    // Not what's in a private team the user has left.
    let hidden = crate::teams::hidden_items(&st.db, w, user).await?;
    Ok(json!({ "items": rows.into_iter().filter(|(id, _)| !hidden.contains(id)).map(|(id, idx)| json!({ "item-id": id, "idx": idx })).collect::<Vec<_>>() }))
}

pub async fn call(st: &AppState, user: &CurrentUser, action: &str, p: &Value) -> ApiResult<Value> {
    let db = &st.db;
    let w: Uuid = get(p, "workspace-id")?;
    ws::require(db, w, user, Role::Viewer).await?;
    let me = user.user_id;
    match action {
        "favorites.list" => return list(st, w, me).await,
        "favorites.add" => {
            let id: Uuid = get(p, "item-id")?;
            let item = items::get(db, id).await?;
            if item.workspace_id != w {
                return Err(ApiError::NotFound("item".into()));
            }
            crate::sharing::require_item(st, &item, user, Role::Viewer).await?;
            sqlx::query(
                "INSERT INTO favorites (user_id, workspace_id, item_id, idx)
                 VALUES ($1, $2, $3, COALESCE((SELECT max(idx) FROM favorites WHERE user_id = $1 AND workspace_id = $2), 0) + 1)
                 ON CONFLICT DO NOTHING",
            )
            .bind(me)
            .bind(w)
            .bind(id)
            .execute(db)
            .await?;
        }
        "favorites.remove" => {
            let id: Uuid = get(p, "item-id")?;
            sqlx::query("DELETE FROM favorites WHERE user_id = $1 AND workspace_id = $2 AND item_id = $3").bind(me).bind(w).bind(id).execute(db).await?;
        }
        "favorites.reorder" => {
            let id: Uuid = get(p, "item-id")?;
            let before: Option<Uuid> = match p.get("before-id") {
                None | Some(Value::Null) => None,
                Some(_) => Some(get(p, "before-id")?),
            };
            let mut tx = db.begin().await?;
            let mut order: Vec<Uuid> = sqlx::query_scalar(
                "SELECT item_id FROM favorites WHERE user_id = $1 AND workspace_id = $2 ORDER BY idx, created FOR UPDATE",
            )
            .bind(me)
            .bind(w)
            .fetch_all(&mut *tx)
            .await?;
            if !order.contains(&id) {
                return Err(ApiError::NotFound("favorite".into()));
            }
            order.retain(|i| *i != id);
            let at = before.and_then(|b| order.iter().position(|i| *i == b)).unwrap_or(order.len());
            order.insert(at, id);
            for (i, item) in order.iter().enumerate() {
                sqlx::query("UPDATE favorites SET idx = $4 WHERE user_id = $1 AND workspace_id = $2 AND item_id = $3")
                    .bind(me)
                    .bind(w)
                    .bind(item)
                    .bind(i as i64 + 1)
                    .execute(&mut *tx)
                    .await?;
            }
            tx.commit().await?;
        }
        other => return Err(ApiError::UnknownAction(other.to_string())),
    }
    st.hub.publish(me, Event::Account { event: "favorites".into(), workspace_id: Some(w) });
    list(st, w, me).await
}

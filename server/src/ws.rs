//! `GET /api/events.sub?workspace-id=…` (WebSocket): live sync and presence.
//!
//! The server pushes every committed item change in the workspace, and
//! presence from other connections. A client sends:
//!
//! - `{"type": "write", "items": [...]}` to write items (as `items.sync`);
//!   the server answers `{"type": "written", "stag": …}` and broadcasts.
//! - `{"type": "presence", "board-id": …, "state": {...}}` for its pointer,
//!   selection or editing state.

use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{Query, State};
use axum::response::Response;
use futures::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::ApiResult;
use crate::hub::Event;
use crate::items::{self, ItemWrite};
use crate::state::AppState;
use crate::workspaces::{self as ws, Role};
use crate::billing;

#[derive(Deserialize)]
pub struct Params {
    #[serde(rename = "workspace-id")]
    workspace_id: Uuid,
}

#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "kebab-case")]
enum ClientMsg {
    Write { items: Vec<ItemWrite> },
    Presence {
        #[serde(rename = "board-id")]
        board_id: Uuid,
        state: Value,
    },
    Ping,
}

pub async fn subscribe(
    State(st): State<AppState>,
    Query(q): Query<Params>,
    user: CurrentUser,
    upgrade: WebSocketUpgrade,
) -> ApiResult<Response> {
    let role = ws::require(&st.db, q.workspace_id, &user, Role::Viewer).await?;
    Ok(upgrade.on_upgrade(move |socket| run(st, socket, q.workspace_id, user.user_id, role)))
}

async fn run(st: AppState, socket: WebSocket, workspace: Uuid, user: Uuid, role: Role) {
    let connection = Uuid::new_v4();
    let mut events = st.hub.subscribe(workspace);
    let (mut tx, mut rx) = socket.split();
    let hello = json!({ "type": "hello", "connection": connection });
    if tx.send(Message::Text(hello.to_string().into())).await.is_err() {
        return;
    }
    loop {
        tokio::select! {
            ev = events.recv() => {
                let ev = match ev {
                    Ok(ev) => ev,
                    // Fell behind: tell the client to resync from its stag.
                    Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => {
                        let _ = tx.send(Message::Text(json!({"type": "resync"}).to_string().into())).await;
                        continue;
                    }
                    Err(_) => break,
                };
                // A connection doesn't hear its own presence.
                if matches!(&ev, Event::Presence { connection: c, .. } if *c == connection) {
                    continue;
                }
                let Ok(text) = serde_json::to_string(&ev) else { continue };
                if tx.send(Message::Text(text.into())).await.is_err() { break; }
            }
            msg = rx.next() => {
                let Some(Ok(msg)) = msg else { break };
                let Message::Text(text) = msg else { continue };
                let reply = match serde_json::from_str::<ClientMsg>(&text) {
                    Ok(ClientMsg::Write { items: writes }) => {
                        let result = async {
                            if role < Role::Member {
                                return Err(crate::error::ApiError::Forbidden("viewers can't edit".into()));
                            }
                            billing::check_writable(&st, workspace).await?;
                            items::write(&st.db, &st.hub, workspace, user, writes, Some(connection)).await
                        }.await;
                        match result {
                            Ok(written) => json!({"type": "written", "stag": written.last().map(|i| i.stag)}),
                            Err(e) => json!({"type": "error", "message": e.to_string()}),
                        }
                    }
                    Ok(ClientMsg::Presence { board_id, state }) => {
                        st.hub.publish(workspace, Event::Presence { board_id, user_id: user, connection, state });
                        continue;
                    }
                    Ok(ClientMsg::Ping) => json!({"type": "pong"}),
                    Err(e) => json!({"type": "error", "message": e.to_string()}),
                };
                if tx.send(Message::Text(reply.to_string().into())).await.is_err() { break; }
            }
        }
    }
    st.hub.publish(workspace, Event::Left { connection });
}

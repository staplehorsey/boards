//! `GET /api/events.sub?workspace-id=…` (WebSocket): live sync and presence.
//! A guest with a shared board or folder subscribes with `?item-id=…`
//! instead, and hears (and may write, if an editor) only what's inside it.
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
    workspace_id: Option<Uuid>,
    #[serde(rename = "item-id")]
    item_id: Option<Uuid>,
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
    let (workspace, role, root) = match (q.workspace_id, q.item_id) {
        (Some(w), _) => (w, ws::require(&st.db, w, &user, Role::Viewer).await?, None),
        (None, Some(i)) => {
            let item = items::get(&st.db, i).await?;
            let role = crate::sharing::require_item(&st, &item, &user, Role::Viewer).await?;
            (item.workspace_id, role, Some(i))
        }
        (None, None) => return Err(crate::error::ApiError::BadRequest("workspace-id or item-id".into())),
    };
    // A client that signs in with a token (`Sec-WebSocket-Protocol: boards,
    // bearer.<token>`, auth.rs) gets the `boards` protocol back.
    Ok(upgrade.protocols(["boards"]).on_upgrade(move |socket| run(st, socket, workspace, user, role, root)))
}

/// Whether `item` (or, for a new item, its parent) lies inside `root`.
async fn inside(st: &AppState, root: Uuid, item: Uuid, parent: Option<Uuid>) -> bool {
    if item == root {
        return true;
    }
    if crate::sharing::is_within(&st.db, item, root).await.unwrap_or(false) {
        return true;
    }
    match parent {
        Some(p) => crate::sharing::is_within(&st.db, p, root).await.unwrap_or(false),
        None => false,
    }
}

async fn run(st: AppState, socket: WebSocket, workspace: Uuid, who: CurrentUser, role: Role, root: Option<Uuid>) {
    let user = who.user_id;
    let mut role = role;
    // A guest's shared item and what it is inside, once: a change to the shares
    // of one of them is what may change the guest's access (sharing.rs).
    let root_lineage: Vec<Uuid> = match root {
        Some(r) => crate::sharing::lineage(&st.db, r).await.unwrap_or_default(),
        None => vec![],
    };
    let connection = Uuid::new_v4();
    let mut events = st.hub.subscribe(workspace);
    // The account's own events (profile, settings, the list of workspaces).
    let mut account = st.hub.subscribe(user);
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
                if matches!(ev, Event::Closed) {
                    break;
                }
                // A connection doesn't hear its own presence.
                if matches!(&ev, Event::Presence { connection: c, .. } if *c == connection) {
                    continue;
                }
                // Nor does anyone hear of what's in a private team they aren't in.
                let ev = if root.is_none() {
                    match ev {
                        Event::Items { stag, items, origin } => {
                            let hidden = crate::teams::hidden_items(&st.db, workspace, user).await.unwrap_or_default();
                            let kept: Vec<_> = items.into_iter().filter(|i| !hidden.contains(&i.item_id)).collect();
                            if kept.is_empty() { continue; }
                            Event::Items { stag, items: kept, origin }
                        }
                        Event::Presence { board_id, .. } | Event::Voting { board_id, .. }
                            if crate::teams::hidden_items(&st.db, workspace, user).await.unwrap_or_default().contains(&board_id) => continue,
                        ev => ev,
                    }
                } else { ev };
                // A guest hears only what's inside the shared item.
                let ev = match (root, ev) {
                    (Some(r), Event::Items { stag, items, origin }) => {
                        let mut kept = vec![];
                        for i in items {
                            if inside(&st, r, i.item_id, i.parent_id).await {
                                kept.push(i);
                            }
                        }
                        if kept.is_empty() { continue; }
                        Event::Items { stag, items: kept, origin }
                    }
                    (Some(r), Event::Presence { board_id, user_id, connection, state }) => {
                        if !inside(&st, r, board_id, None).await { continue; }
                        Event::Presence { board_id, user_id, connection, state }
                    }
                    (Some(r), Event::Voting { board_id, session_id }) => {
                        if !inside(&st, r, board_id, None).await { continue; }
                        Event::Voting { board_id, session_id }
                    }
                    // The item's shares changed (sharing.rs): a guest whose access
                    // went (a link removed, a new password) is let go; a changed
                    // access applies to what they may write.
                    (Some(r), Event::Account { event, .. }) => {
                        let concerned = match event.strip_prefix("shares") {
                            Some("") => true,
                            Some(id) => id.strip_prefix(':').and_then(|i| i.parse::<Uuid>().ok()).is_some_and(|i| root_lineage.contains(&i)),
                            None => false,
                        };
                        if concerned {
                            let access = match items::get(&st.db, r).await {
                                Ok(item) => crate::sharing::require_item(&st, &item, &who, Role::Viewer).await.ok(),
                                Err(_) => None,
                            };
                            match access {
                                Some(a) => role = a,
                                None => break,
                            }
                        }
                        continue;
                    }
                    // Share changes are for guests' sockets only.
                    (None, Event::Account { event, .. }) if event.starts_with("shares") => continue,
                    (_, ev) => ev,
                };
                let Ok(text) = serde_json::to_string(&ev) else { continue };
                if tx.send(Message::Text(text.into())).await.is_err() { break; }
            }
            ev = account.recv() => {
                let Ok(ev @ Event::Account { .. }) = ev else { continue };
                let Ok(text) = serde_json::to_string(&ev) else { continue };
                if tx.send(Message::Text(text.into())).await.is_err() { break; }
                // Membership of this workspace changed: a removed member is
                // let go (after hearing of it), a changed role applies to
                // what this socket may write.
                if let Event::Account { workspace_id: Some(w), .. } = &ev {
                    if *w == workspace && root.is_none() {
                        match ws::role(&st.db, workspace, user).await {
                            Ok(Some(r)) => role = r,
                            Ok(None) | Err(_) => break,
                        }
                    }
                }
            }
            msg = rx.next() => {
                let Some(Ok(msg)) = msg else { break };
                let Message::Text(text) = msg else { continue };
                let reply = match serde_json::from_str::<ClientMsg>(&text) {
                    Ok(ClientMsg::Write { items: writes }) => {
                        let result = async {
                            items::check_writer(&st.db, role, user, &writes).await?;
                            crate::teams::check_writes(&st.db, workspace, user, &writes).await?;
                            if let Some(r) = root {
                                for w in &writes {
                                    if !inside(&st, r, w.item_id, w.parent_id).await {
                                        return Err(crate::error::ApiError::Forbidden("outside what's shared with you".into()));
                                    }
                                }
                            }
                            billing::check_writable(&st, workspace).await?;
                            billing::check_object_limit(&st, workspace, &writes).await?;
                            items::write(&st.db, &st.hub, workspace, user, writes, Some(connection)).await
                        }.await;
                        match result {
                            Ok(written) => {
                                // The plan's limits, now (the objects used so far).
                                let plan: String = sqlx::query_scalar("SELECT plan FROM workspaces WHERE workspace_id = $1")
                                    .bind(workspace)
                                    .fetch_one(&st.db)
                                    .await
                                    .unwrap_or_default();
                                let limits = billing::limits(&st, workspace, &plan).await.unwrap_or_else(|_| json!({}));
                                json!({"type": "written", "stag": written.last().map(|i| i.stag), "limits": limits})
                            }
                            Err(e) => {
                                // Why, for the cases the client acts on (a plan's limits).
                                let code = match &e {
                                    crate::error::ApiError::Coded(_, code, _) => Some(*code),
                                    _ => None,
                                };
                                json!({"type": "error", "message": e.to_string(), "code": code})
                            }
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

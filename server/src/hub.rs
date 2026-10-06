//! Live updates: each workspace has a broadcast channel that carries
//! committed item changes and presence to every connected client.

use std::collections::HashMap;
use std::sync::Mutex;

use serde::Serialize;
use tokio::sync::broadcast;
use uuid::Uuid;

use crate::items::Item;

#[derive(Clone, Debug, Serialize)]
#[serde(tag = "type", rename_all = "kebab-case", rename_all_fields = "kebab-case")]
pub enum Event {
    /// Items committed at `stag` (by `origin`, the writing connection, if any).
    Items { stag: i64, items: Vec<Item>, origin: Option<Uuid> },
    /// A user's pointer, selection or editing state on a board.
    Presence { board_id: Uuid, user_id: Uuid, connection: Uuid, state: serde_json::Value },
    /// A connection left (its presence goes away).
    Left { connection: Uuid },
    /// The workspace was closed (suspended): connections end.
    Closed,
    /// A voting session on a board started or ended (see voting).
    Voting { board_id: Uuid, session_id: Uuid },
    /// Something about an account or workspace changed (see account_events).
    Account { event: String, workspace_id: Option<Uuid> },
}

#[derive(Default)]
pub struct Hub {
    channels: Mutex<HashMap<Uuid, broadcast::Sender<Event>>>,
}

impl Hub {
    fn sender(&self, workspace: Uuid) -> broadcast::Sender<Event> {
        let mut channels = self.channels.lock().unwrap();
        channels.retain(|_, tx| tx.receiver_count() > 0);
        channels.entry(workspace).or_insert_with(|| broadcast::channel(1024).0).clone()
    }

    pub fn subscribe(&self, workspace: Uuid) -> broadcast::Receiver<Event> {
        self.sender(workspace).subscribe()
    }

    pub fn publish(&self, workspace: Uuid, event: Event) {
        let channels = self.channels.lock().unwrap();
        if let Some(tx) = channels.get(&workspace) {
            let _ = tx.send(event);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::Event;
    use uuid::Uuid;

    #[test]
    fn events_use_the_documented_keys() {
        let id = Uuid::nil();
        let presence = serde_json::to_value(Event::Presence {
            board_id: id,
            user_id: id,
            connection: id,
            state: serde_json::json!({}),
        })
        .unwrap();
        assert_eq!(presence["type"], "presence");
        assert!(presence.get("board-id").is_some() && presence.get("user-id").is_some());
        let left = serde_json::to_value(Event::Left { connection: id }).unwrap();
        assert_eq!(left["type"], "left");
    }
}

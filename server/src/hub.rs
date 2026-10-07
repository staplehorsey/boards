//! Live updates: each workspace has a broadcast channel that carries
//! committed item changes to every connected client, and one for presence
//! (pointers, selections), which a connection that falls behind may miss.
//! An event is published once, with what it takes to decide who may hear it,
//! and encoded once: the connections only filter and send.

use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use axum::extract::ws::Utf8Bytes;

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

/// An event as published, shared by every connection that hears it: encoded
/// to JSON at most once, however many connections send it.
#[derive(Debug)]
pub struct Published {
    pub event: Event,
    /// Where the event happened, for deciding who may hear it without asking
    /// the database again for each connection: for `Items`, each item's
    /// lineage (the item and its ancestors, nearest first), in the order of
    /// `items`; for `Presence`, the board's. Empty when not known.
    pub lineage: Vec<Vec<Uuid>>,
    json: OnceLock<Utf8Bytes>,
}

impl Published {
    pub fn new(event: Event, lineage: Vec<Vec<Uuid>>) -> Self {
        Published { event, lineage, json: OnceLock::new() }
    }

    /// The event as the socket sends it.
    pub fn json(&self) -> Utf8Bytes {
        self.json.get_or_init(|| serde_json::to_string(&self.event).unwrap_or_default().into()).clone()
    }
}

/// What a connection hears of a channel: its events, and (apart, since
/// they may be dropped when a connection falls behind) presence.
pub struct Subscription {
    pub events: broadcast::Receiver<Arc<Published>>,
    pub presence: broadcast::Receiver<Arc<Published>>,
}

struct Room {
    events: broadcast::Sender<Arc<Published>>,
    presence: broadcast::Sender<Arc<Published>>,
}

/// How many events a connection may fall behind before it is told to
/// resync (events), or misses some (presence). (A broadcast channel sets
/// aside its whole buffer when made: a workspace's room has room for bursts,
/// a user's own, which hears little, is small.)
const EVENTS_BUFFER: usize = 4096;
const PRESENCE_BUFFER: usize = 1024;
const ACCOUNT_BUFFER: usize = 64;

#[derive(Default)]
pub struct Hub {
    channels: Mutex<HashMap<Uuid, Room>>,
    /// Subscriptions since rooms nobody hears were last cleared away.
    subscribed: AtomicUsize,
}

impl Hub {
    /// Subscribes to the events of workspace `key`.
    pub fn subscribe(&self, key: Uuid) -> Subscription {
        self.subscribe_with(key, EVENTS_BUFFER, PRESENCE_BUFFER)
    }

    /// Subscribes to the events of user `key`'s own account.
    pub fn subscribe_account(&self, key: Uuid) -> Subscription {
        self.subscribe_with(key, ACCOUNT_BUFFER, 1)
    }

    fn subscribe_with(&self, key: Uuid, events: usize, presence: usize) -> Subscription {
        let mut channels = self.channels.lock().unwrap();
        // Rooms nobody listens to any more go, now and then (not on every
        // subscription: there is one room per connected user as well).
        if self.subscribed.fetch_add(1, Ordering::Relaxed) % 256 == 255 {
            channels.retain(|_, r| r.events.receiver_count() > 0);
        }
        let room = channels.entry(key).or_insert_with(|| Room {
            events: broadcast::channel(events).0,
            presence: broadcast::channel(presence).0,
        });
        Subscription { events: room.events.subscribe(), presence: room.presence.subscribe() }
    }

    pub fn publish(&self, key: Uuid, event: Event) {
        self.publish_with(key, event, vec![]);
    }

    /// Publishes `event` with where it happened (see `Published::lineage`).
    pub fn publish_with(&self, key: Uuid, event: Event, lineage: Vec<Vec<Uuid>>) {
        let channels = self.channels.lock().unwrap();
        if let Some(room) = channels.get(&key) {
            let tx = if matches!(event, Event::Presence { .. }) { &room.presence } else { &room.events };
            let _ = tx.send(Arc::new(Published::new(event, lineage)));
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

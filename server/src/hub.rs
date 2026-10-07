//! Live updates: each workspace has a broadcast channel that carries
//! committed item changes to every connected client, and one for presence
//! (pointers, selections), which a connection that falls behind may miss.
//! An event is published once, with what it takes to decide who may hear it,
//! and encoded once: the connections only filter and send.
//!
//! Presence is gathered: what each connection sends goes into its room's
//! batch, and every `PRESENCE_TICK` the room sends one `presences` event per
//! board with the latest state of each connection that changed. However many
//! people move their pointers, a connection gets a frame a tick per board,
//! not one per pointer move.

use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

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
    /// A user's pointer, selection or editing state on a board (as published;
    /// connections hear it in `Presences`).
    Presence { board_id: Uuid, user_id: Uuid, connection: Uuid, state: serde_json::Value },
    /// The latest presence of the connections on a board that changed in the
    /// last tick (each as a `Presence` has it).
    Presences { board_id: Uuid, presences: Vec<PresenceState> },
    /// A connection left (its presence goes away).
    Left { connection: Uuid },
    /// The workspace was closed (suspended): connections end.
    Closed,
    /// A voting session on a board started or ended (see voting).
    Voting { board_id: Uuid, session_id: Uuid },
    /// Something about an account or workspace changed (see account_events).
    Account { event: String, workspace_id: Option<Uuid> },
}

#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "kebab-case")]
pub struct PresenceState {
    pub user_id: Uuid,
    pub connection: Uuid,
    pub state: serde_json::Value,
}

/// An event as published, shared by every connection that hears it: encoded
/// to JSON at most once, however many connections send it.
#[derive(Debug)]
pub struct Published {
    pub event: Event,
    /// Where the event happened, for deciding who may hear it without asking
    /// the database again for each connection: for `Items`, each item's
    /// lineage (the item and its ancestors, nearest first), in the order of
    /// `items`; for `Presence` and `Presences`, the board's. Empty when not known.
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

/// The presence gathered on one board in the current tick.
#[derive(Default)]
struct BoardBatch {
    lineage: Vec<Uuid>,
    /// By connection, in the order they first spoke this tick.
    states: Vec<PresenceState>,
}

#[derive(Default)]
struct Batch {
    boards: HashMap<Uuid, BoardBatch>,
    /// Whether a task is sending this room's batches.
    ticking: bool,
}

struct Room {
    events: broadcast::Sender<Arc<Published>>,
    presence: broadcast::Sender<Arc<Published>>,
    batch: Arc<Mutex<Batch>>,
}

/// How many events a connection may fall behind before it is told to
/// resync (events), or misses some (presence). (A broadcast channel sets
/// aside its whole buffer when made: a workspace's room has room for bursts,
/// a user's own, which hears little, is small.)
const EVENTS_BUFFER: usize = 4096;
const PRESENCE_BUFFER: usize = 256;
const ACCOUNT_BUFFER: usize = 64;
/// How often a room sends the presence gathered (the client sends its own
/// at most this often too).
const PRESENCE_TICK: Duration = Duration::from_millis(50);
/// Ticks without presence after which a room's sending task stops (the
/// next presence starts it again).
const IDLE_TICKS: u32 = 200;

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
            batch: Default::default(),
        });
        Subscription { events: room.events.subscribe(), presence: room.presence.subscribe() }
    }

    pub fn publish(&self, key: Uuid, event: Event) {
        self.publish_with(key, event, vec![]);
    }

    /// Publishes `event` with where it happened (see `Published::lineage`).
    /// Presence goes into the room's batch; a connection leaving takes its
    /// presence out of it.
    pub fn publish_with(&self, key: Uuid, event: Event, lineage: Vec<Vec<Uuid>>) {
        let channels = self.channels.lock().unwrap();
        let Some(room) = channels.get(&key) else { return };
        match event {
            Event::Presence { board_id, user_id, connection, state } => {
                let mut batch = room.batch.lock().unwrap();
                // A connection is on one board: a newer presence elsewhere replaces this one.
                for (b, board) in batch.boards.iter_mut() {
                    if *b != board_id {
                        board.states.retain(|s| s.connection != connection);
                    }
                }
                let board = batch.boards.entry(board_id).or_default();
                board.lineage = lineage.into_iter().next().unwrap_or_default();
                match board.states.iter_mut().find(|s| s.connection == connection) {
                    Some(s) => s.state = state,
                    None => board.states.push(PresenceState { user_id, connection, state }),
                }
                if !batch.ticking {
                    batch.ticking = true;
                    tokio::spawn(tick(room.batch.clone(), room.presence.clone()));
                }
            }
            event => {
                if let Event::Left { connection } = &event {
                    for board in room.batch.lock().unwrap().boards.values_mut() {
                        board.states.retain(|s| s.connection != *connection);
                    }
                }
                let _ = room.events.send(Arc::new(Published::new(event, lineage)));
            }
        }
    }
}

/// Sends a room's gathered presence every tick, until it has had none for a while.
async fn tick(batch: Arc<Mutex<Batch>>, tx: broadcast::Sender<Arc<Published>>) {
    let mut interval = tokio::time::interval(PRESENCE_TICK);
    interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    let mut idle = 0;
    loop {
        interval.tick().await;
        let boards = {
            let mut b = batch.lock().unwrap();
            let boards: Vec<(Uuid, BoardBatch)> = b.boards.drain().filter(|(_, board)| !board.states.is_empty()).collect();
            if boards.is_empty() {
                idle += 1;
                if idle >= IDLE_TICKS || tx.receiver_count() == 0 {
                    b.ticking = false;
                    return;
                }
            } else {
                idle = 0;
            }
            boards
        };
        for (board_id, board) in boards {
            let _ = tx.send(Arc::new(Published::new(Event::Presences { board_id, presences: board.states }, vec![board.lineage])));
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
        let batch = serde_json::to_value(Event::Presences {
            board_id: id,
            presences: vec![super::PresenceState { user_id: id, connection: id, state: serde_json::json!({"pos": null}) }],
        })
        .unwrap();
        assert_eq!(batch["type"], "presences");
        assert!(batch["presences"][0].get("user-id").is_some() && batch["presences"][0].get("connection").is_some());
    }

    /// A tick's presence: the latest of each connection, one event per board;
    /// a connection that left is not in it.
    #[tokio::test]
    async fn presence_is_gathered_per_tick() {
        let hub = super::Hub::default();
        let (w, board, other) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let (a, b, c) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut sub = hub.subscribe(w);
        let presence = |connection, board_id, n| Event::Presence { board_id, user_id: connection, connection, state: serde_json::json!({ "n": n }) };
        for n in 0..5 {
            hub.publish_with(w, presence(a, board, n), vec![vec![board, w]]);
        }
        hub.publish_with(w, presence(b, board, 0), vec![vec![board, w]]);
        hub.publish_with(w, presence(c, board, 0), vec![vec![board, w]]);
        hub.publish(w, Event::Left { connection: c });
        // b moved to another board.
        hub.publish_with(w, presence(b, other, 1), vec![vec![other, w]]);
        let mut got = vec![];
        for _ in 0..2 {
            let p = tokio::time::timeout(std::time::Duration::from_secs(2), sub.presence.recv()).await.unwrap().unwrap();
            let Event::Presences { board_id, presences } = &p.event else { panic!("{:?}", p.event) };
            got.push((*board_id, presences.iter().map(|s| (s.connection, s.state["n"].as_i64().unwrap())).collect::<Vec<_>>()));
        }
        got.sort_by_key(|(b, _)| *b != board);
        assert_eq!(got, vec![(board, vec![(a, 4)]), (other, vec![(b, 1)])]);
        assert!(matches!(sub.events.recv().await.unwrap().event, Event::Left { .. }));
    }
}

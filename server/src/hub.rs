//! Live updates: each workspace has a broadcast channel that carries
//! committed item changes to every connected client, and one for presence
//! (pointers, selections), which a connection that falls behind may miss.
//! An event is published once, with what it takes to decide who may hear it,
//! and encoded once: the connections only filter and send.
//!
//! Presence is gathered: what each connection sends goes into its room's
//! tables (presence.rs), and every `PRESENCE_TICK` the room sends a frame per
//! board with what changed, each entry encoded once; each socket sends its
//! client what is near it. However many people move their pointers, a
//! connection gets a frame a tick, not one per pointer move. Those who only
//! watch (viewers) hear it less often when there are many of them
//! (`viewer_ticks`).

use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;

use axum::extract::ws::Utf8Bytes;

use serde::{Deserialize, Serialize};
use tokio::sync::broadcast;
use uuid::Uuid;

use crate::items::Item;

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "kebab-case", rename_all_fields = "kebab-case")]
pub enum Event {
    /// Items committed at `stag` (by `origin`, the writing connection, if any).
    Items { stag: i64, items: Vec<Item>, origin: Option<Uuid> },
    /// A user's pointer, selection or editing state on a board (as published;
    /// connections hear it in frames, presence.rs). `editor`: they may edit.
    Presence {
        board_id: Uuid,
        user_id: Uuid,
        connection: Uuid,
        state: serde_json::Value,
        #[serde(default)]
        editor: bool,
    },
    /// The states on a board that changed in a tick, from another process
    /// (bus.rs); here, a frame (`Published::frame`).
    Presences { board_id: Uuid, presences: Vec<PresenceState> },
    /// A connection left (its presence goes away).
    Left { connection: Uuid },
    /// The workspace was closed (suspended): connections end.
    Closed,
    /// A voting session on a board started or ended (see voting).
    Voting { board_id: Uuid, session_id: Uuid },
    /// Something about an account or workspace changed (see account_events).
    Account { event: String, workspace_id: Option<Uuid> },
    /// What was published may not all have been heard (this process lost
    /// the other processes' events for a while, bus.rs): read what changed.
    Resync,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "kebab-case")]
pub struct PresenceState {
    pub user_id: Uuid,
    pub connection: Uuid,
    pub state: serde_json::Value,
    #[serde(default)]
    pub editor: bool,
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
    /// A tick's presence on a board (with `Event::Presences`).
    pub frame: Option<crate::presence::Frame>,
    json: OnceLock<Utf8Bytes>,
}

impl Published {
    pub fn new(event: Event, lineage: Vec<Vec<Uuid>>) -> Self {
        Published { event, lineage, frame: None, json: OnceLock::new() }
    }

    fn frame(frame: crate::presence::Frame, lineage: Vec<Uuid>) -> Self {
        let event = Event::Presences { board_id: frame.board, presences: vec![] };
        Published { event, lineage: vec![lineage], frame: Some(frame), json: OnceLock::new() }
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

#[derive(Default)]
struct Batch {
    tables: crate::presence::Tables,
    /// Whether a task is sending this room's frames.
    ticking: bool,
}

struct Room {
    events: broadcast::Sender<Arc<Published>>,
    presence: broadcast::Sender<Arc<Published>>,
    /// Presence for those who only watch (see `viewer_ticks`).
    viewer_presence: broadcast::Sender<Arc<Published>>,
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

/// Every how many ticks those who only watch hear presence, with `viewers`
/// of them: each tick for a few, down to 5 a second for thousands (the
/// presence of fifty people moving, sent to five thousand twenty times a
/// second, would be half a gigabyte a second).
fn viewer_ticks(viewers: usize) -> u32 {
    match viewers {
        0..=100 => 1,
        101..=1000 => 2,
        _ => 4,
    }
}

#[derive(Default)]
pub struct Hub {
    channels: Mutex<HashMap<Uuid, Room>>,
    /// Subscriptions since rooms nobody hears were last cleared away.
    subscribed: AtomicUsize,
    /// The other server processes, when there are (bus.rs).
    bus: OnceLock<crate::bus::Bus>,
}

impl Hub {
    pub fn set_bus(&self, bus: crate::bus::Bus) {
        let _ = self.bus.set(bus);
    }

    /// The bus to the other server processes, if this one has others.
    pub fn bus(&self) -> Option<&crate::bus::Bus> {
        self.bus.get()
    }

    /// Tells every connection here to read what changed (see `Event::Resync`).
    pub fn resync_all(&self) {
        for room in self.channels.lock().unwrap().values() {
            let _ = room.events.send(Arc::new(Published::new(Event::Resync, vec![])));
        }
    }

    /// Publishes here what another process published (bus.rs).
    pub fn deliver(&self, key: Uuid, event: Event, lineage: Vec<Vec<Uuid>>) {
        let channels = self.channels.lock().unwrap();
        let Some(room) = channels.get(&key) else { return };
        match event {
            Event::Presences { board_id, presences } => {
                let mut batch = room.batch.lock().unwrap();
                let lineage = lineage.into_iter().next().unwrap_or_default();
                for p in presences {
                    batch.tables.put(board_id, lineage.clone(), p.connection, p.user_id, p.editor, p.state, true);
                }
                if !batch.ticking {
                    batch.ticking = true;
                    tokio::spawn(tick(key, self.bus.get().cloned(), room.batch.clone(), room.presence.clone(), room.viewer_presence.clone()));
                }
            }
            event => {
                if let Event::Left { connection } = &event {
                    room.batch.lock().unwrap().tables.left(*connection);
                }
                let _ = room.events.send(Arc::new(Published::new(event, lineage)));
            }
        }
    }

    /// Subscribes to the events of workspace `key`; `viewing`: as one who
    /// only watches (who hears presence less often in a crowd).
    pub fn subscribe(&self, key: Uuid, viewing: bool) -> Subscription {
        self.subscribe_with(key, EVENTS_BUFFER, PRESENCE_BUFFER, viewing)
    }

    /// Subscribes to the events of user `key`'s own account.
    pub fn subscribe_account(&self, key: Uuid) -> Subscription {
        self.subscribe_with(key, ACCOUNT_BUFFER, 1, false)
    }

    fn subscribe_with(&self, key: Uuid, events: usize, presence: usize, viewing: bool) -> Subscription {
        let mut channels = self.channels.lock().unwrap();
        // Rooms nobody listens to any more go, now and then (not on every
        // subscription: there is one room per connected user as well).
        if self.subscribed.fetch_add(1, Ordering::Relaxed) % 256 == 255 {
            channels.retain(|_, r| r.events.receiver_count() > 0);
        }
        let room = channels.entry(key).or_insert_with(|| Room {
            events: broadcast::channel(events).0,
            presence: broadcast::channel(presence).0,
            viewer_presence: broadcast::channel(presence).0,
            batch: Default::default(),
        });
        let presence = if viewing { room.viewer_presence.subscribe() } else { room.presence.subscribe() };
        Subscription { events: room.events.subscribe(), presence }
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
            Event::Presence { board_id, user_id, connection, state, editor } => {
                let mut batch = room.batch.lock().unwrap();
                batch.tables.put(board_id, lineage.into_iter().next().unwrap_or_default(), connection, user_id, editor, state, false);
                if !batch.ticking {
                    batch.ticking = true;
                    tokio::spawn(tick(key, self.bus.get().cloned(), room.batch.clone(), room.presence.clone(), room.viewer_presence.clone()));
                }
            }
            event => {
                if let Event::Left { connection } = &event {
                    room.batch.lock().unwrap().tables.left(*connection);
                }
                if let Some(bus) = self.bus.get() {
                    bus.send(key, &event, &lineage);
                }
                let _ = room.events.send(Arc::new(Published::new(event, lineage)));
            }
        }
    }
}

/// Sends a room's presence every tick (to those who only watch, every
/// `viewer_ticks`), until it has had none for a while. What changed here goes
/// to the other processes too (`bus`).
async fn tick(key: Uuid, bus: Option<crate::bus::Bus>, batch: Arc<Mutex<Batch>>, tx: broadcast::Sender<Arc<Published>>, viewers: broadcast::Sender<Arc<Published>>) {
    let mut interval = tokio::time::interval(PRESENCE_TICK);
    interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    let mut idle = 0;
    let mut n: u32 = 0;
    loop {
        interval.tick().await;
        n = n.wrapping_add(1);
        let every = viewer_ticks(viewers.receiver_count());
        let (frames, out, for_viewers) = {
            let mut b = batch.lock().unwrap();
            let (frames, out) = b.tables.tick(0, bus.is_some());
            let for_viewers = if n % every == 0 { b.tables.tick(1, false).0 } else { vec![] };
            if frames.is_empty() && for_viewers.is_empty() {
                idle += 1;
                if (idle >= IDLE_TICKS && b.tables.is_empty()) || tx.receiver_count() + viewers.receiver_count() == 0 {
                    b.ticking = false;
                    return;
                }
            } else {
                idle = 0;
            }
            (frames, out, for_viewers)
        };
        if let Some(bus) = &bus {
            for (board_id, lineage, states) in out {
                let presences = states.into_iter().map(|(connection, user_id, editor, state)| PresenceState { user_id, connection, state, editor }).collect();
                bus.send(key, &Event::Presences { board_id, presences }, &[lineage]);
            }
        }
        for (frame, lineage) in frames {
            let _ = tx.send(Arc::new(Published::frame(frame, lineage)));
        }
        for (frame, lineage) in for_viewers {
            let _ = viewers.send(Arc::new(Published::frame(frame, lineage)));
        }
    }
}

impl Hub {
    /// Everyone on `board` in room `key`, as last shown (`viewing`: to those
    /// who only watch), for a socket that has just come or moved its view.
    pub fn presence_on(&self, key: Uuid, board: Uuid, viewing: bool) -> (Vec<Arc<crate::presence::Shown>>, usize) {
        let channels = self.channels.lock().unwrap();
        let Some(room) = channels.get(&key) else { return (vec![], 0) };
        let b = room.batch.lock().unwrap();
        b.tables.shown(board, if viewing { 1 } else { 0 })
    }
}

#[cfg(test)]
mod tests {
    use super::Event;
    use uuid::Uuid;

    #[test]
    fn events_use_the_documented_keys() {
        let id = Uuid::nil();
        let presence = serde_json::to_value(Event::Presence { board_id: id, user_id: id, connection: id, state: serde_json::json!({}), editor: true }).unwrap();
        assert_eq!(presence["type"], "presence");
        assert!(presence.get("board-id").is_some() && presence.get("user-id").is_some());
        let left = serde_json::to_value(Event::Left { connection: id }).unwrap();
        assert_eq!(left["type"], "left");
    }

    fn entries(p: &super::Published) -> Vec<(Uuid, serde_json::Value)> {
        let frame = p.frame.as_ref().expect("a frame");
        frame.entries.iter().map(|e| {
            let v: serde_json::Value = serde_json::from_str(&e.full).unwrap();
            (e.connection, v["state"].clone())
        }).collect()
    }

    /// A tick's presence: a frame per board, with the latest of each
    /// connection that changed; one that left, or moved to another board, isn't in it.
    #[tokio::test]
    async fn presence_is_gathered_per_tick() {
        let hub = super::Hub::default();
        let (w, board, other) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let (a, b, c) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut sub = hub.subscribe(w, false);
        let presence = |connection, board_id, n| Event::Presence { board_id, user_id: connection, connection, state: serde_json::json!({ "n": n }), editor: true };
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
            let board_id = p.frame.as_ref().unwrap().board;
            got.push((board_id, entries(&p).into_iter().map(|(c, s)| (c, s["n"].as_i64().unwrap())).collect::<Vec<_>>()));
        }
        got.sort_by_key(|(b, _)| *b != board);
        assert_eq!(got, vec![(board, vec![(a, 4)]), (other, vec![(b, 1)])]);
        assert!(matches!(sub.events.recv().await.unwrap().event, Event::Left { .. }));
        // What everyone on the board is, for a socket that comes now.
        assert_eq!(hub.presence_on(w, board, false).0.len(), 1);
    }

    /// Those who only watch hear presence too.
    #[tokio::test]
    async fn viewers_hear_presence_too() {
        assert_eq!((super::viewer_ticks(10), super::viewer_ticks(500), super::viewer_ticks(5000)), (1, 2, 4));
        let hub = super::Hub::default();
        let (w, board, a) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut viewer = hub.subscribe(w, true);
        let mut editor = hub.subscribe(w, false);
        hub.publish_with(w, Event::Presence { board_id: board, user_id: a, connection: a, state: serde_json::json!({"n": 1}), editor: true }, vec![vec![board, w]]);
        for sub in [&mut viewer, &mut editor] {
            let p = tokio::time::timeout(std::time::Duration::from_secs(2), sub.presence.recv()).await.unwrap().unwrap();
            assert_eq!(entries(&p)[0].1["n"], 1);
        }
    }
}

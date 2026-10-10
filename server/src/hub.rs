//! Live updates: each workspace has a broadcast channel that carries
//! committed item changes to every connected client, and one for presence
//! (pointers, selections), which a connection that falls behind may miss.
//! An event is published once, with what it takes to decide who may hear it,
//! and encoded once: the connections only filter and send.
//!
//! Rooms per board: a connection that says which boards it has open (ws.rs,
//! `rooms=1`) hears the workspace's `light` channel (everything but the
//! objects on boards) and, for each board it has open, the board's room (its
//! objects as they change, the presence on it). Of a board it doesn't have
//! open it hears that it changed (`Changed`, at most once until it opens
//! boards again), and catches up when it opens it. A connection that
//! doesn't say hears everything, as before.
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
    /// `board_id`: in a board's room, the board. `moved`: the items the write
    /// moved to another parent (heard by everyone, not in a board's room).
    Items {
        stag: i64,
        items: Vec<Item>,
        origin: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        board_id: Option<Uuid>,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        moved: Vec<Uuid>,
    },
    /// Objects on `board_ids` changed, from `stag` on (for those who don't
    /// have the boards open: in their room, the objects themselves go).
    Changed { stag: i64, board_ids: Vec<Uuid> },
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
    /// A room with few listeners (`SMALL_ROOM`, as of the last tick): presence
    /// goes out as it comes (`wake`), not on the next tick.
    small: bool,
    wake: Arc<tokio::sync::Notify>,
}

struct Room {
    /// Everything, for the connections that hear the whole workspace.
    events: broadcast::Sender<Arc<Published>>,
    /// For the connections with board rooms: all but the objects on boards,
    /// and `Changed`.
    light: broadcast::Sender<Arc<Published>>,
    presence: broadcast::Sender<Arc<Published>>,
    /// Presence for those who only watch (see `viewer_ticks`).
    viewer_presence: broadcast::Sender<Arc<Published>>,
    batch: Arc<Mutex<Batch>>,
    boards: Boards,
    /// That boards' objects changed, as told on `light`.
    notices: Notices,
    /// The highest stag published here.
    last_stag: i64,
}

/// A board's room: its objects as they are committed, and the presence on
/// it, for the connections that have it open.
struct BoardRoom {
    events: broadcast::Sender<Arc<Published>>,
    presence: broadcast::Sender<Arc<Published>>,
    viewer_presence: broadcast::Sender<Arc<Published>>,
}

impl BoardRoom {
    fn listened(&self) -> bool {
        self.events.receiver_count() > 0
    }
}

type Boards = Arc<Mutex<HashMap<Uuid, BoardRoom>>>;

/// At most how often a board's change is told (`Changed`): a busy board
/// would otherwise wake every connection in the workspace at every write,
/// the ones that have it open too.
const NOTICE_EVERY: Duration = Duration::from_millis(250);

/// The `Changed` told on a room's light channel: for each board, when last,
/// and what changed since (from which stag, where it lies), told when
/// `NOTICE_EVERY` has passed.
#[derive(Clone, Default)]
struct Notices(Arc<Mutex<NoticeState>>);

#[derive(Default)]
struct NoticeState {
    boards: HashMap<Uuid, Notice>,
    /// Whether a task tells what waits.
    flushing: bool,
}

struct Notice {
    last: std::time::Instant,
    waiting: Option<(i64, Vec<Uuid>)>,
}

impl Notices {
    /// `told`: boards whose objects changed (from a stag, with where they lie).
    fn tell(&self, told: Vec<(Uuid, i64, Vec<Uuid>)>, light: &broadcast::Sender<Arc<Published>>) {
        let now = std::time::Instant::now();
        let mut out: Vec<(Uuid, i64, Vec<Uuid>)> = vec![];
        let mut start = false;
        {
            let mut n = self.0.lock().unwrap();
            if n.boards.len() > 4096 {
                n.boards.retain(|_, b| b.waiting.is_some() || now.duration_since(b.last) < NOTICE_EVERY);
            }
            for (b, from, lineage) in told {
                let e = n.boards.entry(b).or_insert(Notice { last: now.checked_sub(NOTICE_EVERY).unwrap_or(now), waiting: None });
                if e.waiting.is_none() && now.duration_since(e.last) >= NOTICE_EVERY {
                    e.last = now;
                    out.push((b, from, lineage));
                } else {
                    e.waiting = Some(match e.waiting.take() {
                        Some((f, l)) => (f.min(from), l),
                        None => (from, lineage),
                    });
                    if !n.flushing {
                        n.flushing = true;
                        start = true;
                    }
                }
            }
        }
        send_changed(out, light);
        if start {
            let (notices, light) = (self.clone(), light.clone());
            tokio::spawn(async move {
                loop {
                    tokio::time::sleep(NOTICE_EVERY / 2).await;
                    let now = std::time::Instant::now();
                    let (out, done) = {
                        let mut n = notices.0.lock().unwrap();
                        let mut out = vec![];
                        for (b, e) in n.boards.iter_mut() {
                            if e.waiting.is_some() && now.duration_since(e.last) >= NOTICE_EVERY {
                                let (from, lineage) = e.waiting.take().unwrap();
                                e.last = now;
                                out.push((*b, from, lineage));
                            }
                        }
                        let done = n.boards.values().all(|e| e.waiting.is_none());
                        if done {
                            n.flushing = false;
                        }
                        (out, done)
                    };
                    send_changed(out, &light);
                    if done {
                        return;
                    }
                }
            });
        }
    }
}

/// One `Changed` for these boards, from the lowest of their stags.
fn send_changed(told: Vec<(Uuid, i64, Vec<Uuid>)>, light: &broadcast::Sender<Arc<Published>>) {
    let Some(from) = told.iter().map(|(_, f, _)| *f).min() else { return };
    let (ids, lineages) = told.into_iter().map(|(b, _, l)| (b, l)).unzip();
    let _ = light.send(Arc::new(Published::new(Event::Changed { stag: from, board_ids: ids }, lineages)));
}

/// The board whose room hears of `item`'s change: a board's objects, unless
/// the write moved it (then everyone hears of it, where it was too).
fn board_of(item: &Item, moved: &[Uuid]) -> Option<Uuid> {
    if item.item_type == "object" && !moved.contains(&item.item_id) {
        item.parent_id
    } else {
        None
    }
}

impl Room {
    fn new(events: usize, presence: usize) -> Room {
        Room {
            events: broadcast::channel(events).0,
            light: broadcast::channel(events).0,
            presence: broadcast::channel(presence).0,
            viewer_presence: broadcast::channel(presence).0,
            batch: Default::default(),
            boards: Default::default(),
            notices: Default::default(),
            last_stag: 0,
        }
    }

    fn listened(&self) -> bool {
        self.events.receiver_count() + self.light.receiver_count() > 0
    }

    /// Sends `event` to whoever hears it here: everything to `events`; to
    /// the connections with board rooms, a board's objects to its room (and
    /// that they changed to `light`), the rest to `light`.
    fn send(&mut self, event: Event, lineage: Vec<Vec<Uuid>>) {
        let Event::Items { stag, items, origin, moved, .. } = &event else {
            let p = Arc::new(Published::new(event, lineage));
            let _ = self.light.send(p.clone());
            let _ = self.events.send(p);
            return;
        };
        self.last_stag = self.last_stag.max(*stag);
        if self.light.receiver_count() > 0 {
            let mut rest: (Vec<Item>, Vec<Vec<Uuid>>) = Default::default();
            let mut on: Vec<(Uuid, Vec<Item>, Vec<Vec<Uuid>>)> = vec![];
            for (i, item) in items.iter().enumerate() {
                let l = lineage.get(i).cloned().unwrap_or_default();
                match board_of(item, moved) {
                    Some(b) => match on.iter_mut().find(|(x, _, _)| *x == b) {
                        Some((_, is, ls)) => {
                            is.push(item.clone());
                            ls.push(l);
                        }
                        None => on.push((b, vec![item.clone()], vec![l])),
                    },
                    None => {
                        rest.0.push(item.clone());
                        rest.1.push(l);
                    }
                }
            }
            if !on.is_empty() {
                let boards = self.boards.lock().unwrap();
                // That they changed: from which stag, and where each board lies (its
                // objects' lineage, but for the object).
                let told: Vec<(Uuid, i64, Vec<Uuid>)> = on
                    .iter()
                    .map(|(b, is, ls)| {
                        let from = is.iter().map(|i| i.stag).min().unwrap_or(*stag);
                        (*b, from, ls.first().filter(|l| l.len() > 1).map(|l| l[1..].to_vec()).unwrap_or_default())
                    })
                    .collect();
                self.notices.tell(told, &self.light);
                for (b, is, ls) in on {
                    if let Some(room) = boards.get(&b).filter(|r| r.listened()) {
                        let stag = is.iter().map(|i| i.stag).max().unwrap_or(*stag);
                        let e = Event::Items { stag, items: is, origin: *origin, board_id: Some(b), moved: vec![] };
                        let _ = room.events.send(Arc::new(Published::new(e, ls)));
                    }
                }
            }
            if !rest.0.is_empty() {
                let stag = rest.0.iter().map(|i| i.stag).max().unwrap_or(*stag);
                let e = Event::Items { stag, items: rest.0, origin: *origin, board_id: None, moved: moved.clone() };
                let _ = self.light.send(Arc::new(Published::new(e, rest.1)));
            }
        }
        let _ = self.events.send(Arc::new(Published::new(event, lineage)));
    }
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
/// In a room with at most this many listening, presence goes out as it comes
/// rather than every tick. The trade-off:
/// - latency and smoothness: a tick holds each pointer move back by up to
///   50 ms (25 on average) and makes the time between moves heard uneven; the
///   clients play presence back a little in the past (board.multiplayer.smooth)
///   by at least the time between messages plus how late they come, so as it
///   comes they draw others 50–100 ms sooner. Clients send up to 60 a second
///   with 5 others or fewer, 30 with 15 (items.realtime.state/interval-ms).
/// - cost: frames go out per message instead of per tick: with n listening, each
///   sending m a second, n·m frames a second to each (16 people moving at 30 a
///   second: ~480 small frames a second each, ~25 KB/s), against at most 20
///   gathered ones. That is fine for a handful of people and not for a crowd,
///   where the tick (and fewer messages from each client) keeps the fan-out
///   bounded: the load test's rooms (50 editors, thousands watching) tick.
const SMALL_ROOM: usize = 16;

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
    /// Writes committed together (commit.rs), unless `GROUP_COMMIT=off`.
    committer: OnceLock<crate::commit::Committer>,
}

impl Hub {
    pub fn set_committer(&self, committer: crate::commit::Committer) {
        let _ = self.committer.set(committer);
    }

    /// Where a workspace's writes go to be committed together, if they are.
    pub fn committer(&self) -> Option<&crate::commit::Committer> {
        self.committer.get()
    }

    pub fn set_bus(&self, bus: crate::bus::Bus) {
        let _ = self.bus.set(bus);
    }

    /// The bus to the other server processes, if this one has others.
    pub fn bus(&self) -> Option<&crate::bus::Bus> {
        self.bus.get()
    }

    /// Tells every connection here to read what changed (see `Event::Resync`).
    pub fn resync_all(&self) {
        for room in self.channels.lock().unwrap().values_mut() {
            room.send(Event::Resync, vec![]);
        }
    }

    /// Publishes here what another process published (bus.rs).
    pub fn deliver(&self, key: Uuid, event: Event, lineage: Vec<Vec<Uuid>>) {
        let mut channels = self.channels.lock().unwrap();
        let Some(room) = channels.get_mut(&key) else { return };
        match event {
            Event::Presences { board_id, presences } => {
                let mut batch = room.batch.lock().unwrap();
                let lineage = lineage.into_iter().next().unwrap_or_default();
                for p in presences {
                    batch.tables.put(board_id, lineage.clone(), p.connection, p.user_id, p.editor, p.state, true);
                }
                if !batch.ticking {
                    batch.ticking = true;
                    tokio::spawn(tick(key, self.bus.get().cloned(), room.batch.clone(), room.presence.clone(), room.viewer_presence.clone(), room.boards.clone()));
                }
            }
            event => {
                if let Event::Left { connection } = &event {
                    room.batch.lock().unwrap().tables.left(*connection);
                }
                room.send(event, lineage);
            }
        }
    }

    /// Subscribes to workspace `key`'s `light` channel, for a connection with
    /// board rooms (`join_board`); its presence is the board rooms'.
    pub fn subscribe_light(&self, key: Uuid) -> broadcast::Receiver<Arc<Published>> {
        let mut channels = self.channels.lock().unwrap();
        self.clear_away(&mut channels);
        channels.entry(key).or_insert_with(|| Room::new(EVENTS_BUFFER, PRESENCE_BUFFER)).light.subscribe()
    }

    /// Opens `board`'s room in workspace `key`, with the highest stag
    /// published there so far (what was published before the room was open
    /// came as `Changed`, if anything).
    pub fn join_board(&self, key: Uuid, board: Uuid, viewing: bool) -> (Subscription, i64) {
        let mut channels = self.channels.lock().unwrap();
        let room = channels.entry(key).or_insert_with(|| Room::new(EVENTS_BUFFER, PRESENCE_BUFFER));
        let mut boards = room.boards.lock().unwrap();
        boards.retain(|_, b| b.listened());
        let b = boards.entry(board).or_insert_with(|| BoardRoom {
            events: broadcast::channel(EVENTS_BUFFER).0,
            presence: broadcast::channel(PRESENCE_BUFFER).0,
            viewer_presence: broadcast::channel(PRESENCE_BUFFER).0,
        });
        let presence = if viewing { b.viewer_presence.subscribe() } else { b.presence.subscribe() };
        (Subscription { events: b.events.subscribe(), presence }, room.last_stag)
    }

    /// Leaves a board's room: the events already sent to it (and whether
    /// some were missed), taken while nothing is published, so that each
    /// event of the board is either here or, after, a `Changed`.
    pub fn leave_board(&self, mut sub: Subscription) -> (Vec<Arc<Published>>, bool) {
        let _publishing = self.channels.lock().unwrap();
        let (mut out, mut lagged) = (vec![], false);
        loop {
            match sub.events.try_recv() {
                Ok(p) => out.push(p),
                Err(broadcast::error::TryRecvError::Lagged(_)) => lagged = true,
                Err(_) => break,
            }
        }
        (out, lagged)
    }

    /// Rooms nobody listens to any more go, now and then (not on every
    /// subscription: there is one room per connected user as well).
    fn clear_away(&self, channels: &mut HashMap<Uuid, Room>) {
        if self.subscribed.fetch_add(1, Ordering::Relaxed) % 256 == 255 {
            channels.retain(|_, r| r.listened());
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
        self.clear_away(&mut channels);
        let room = channels.entry(key).or_insert_with(|| Room::new(events, presence));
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
        let mut channels = self.channels.lock().unwrap();
        let Some(room) = channels.get_mut(&key) else { return };
        match event {
            Event::Presence { board_id, user_id, connection, state, editor } => {
                let mut batch = room.batch.lock().unwrap();
                batch.tables.put(board_id, lineage.into_iter().next().unwrap_or_default(), connection, user_id, editor, state, false);
                if batch.small {
                    batch.wake.notify_one();
                }
                if !batch.ticking {
                    batch.ticking = true;
                    tokio::spawn(tick(key, self.bus.get().cloned(), room.batch.clone(), room.presence.clone(), room.viewer_presence.clone(), room.boards.clone()));
                }
            }
            event => {
                if let Event::Left { connection } = &event {
                    room.batch.lock().unwrap().tables.left(*connection);
                }
                if let Some(bus) = self.bus.get() {
                    bus.send(key, &event, &lineage);
                }
                room.send(event, lineage);
            }
        }
    }
}

/// Sends a room's presence every tick (to those who only watch, every
/// `viewer_ticks`), until it has had none for a while. What changed here goes
/// to the other processes too (`bus`).
async fn tick(key: Uuid, bus: Option<crate::bus::Bus>, batch: Arc<Mutex<Batch>>, tx: broadcast::Sender<Arc<Published>>, viewers: broadcast::Sender<Arc<Published>>, boards: Boards) {
    let mut interval = tokio::time::interval(PRESENCE_TICK);
    interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    let mut idle = 0;
    let mut n: u32 = 0;
    let wake = batch.lock().unwrap().wake.clone();
    loop {
        tokio::select! {
            _ = interval.tick() => {}
            _ = wake.notified() => {}
        }
        n = n.wrapping_add(1);
        // Those listening: here, and in the board rooms.
        let (in_rooms, watching_in_rooms) = {
            let boards = boards.lock().unwrap();
            boards.values().fold((0, 0), |(n, v), b| (n + b.presence.receiver_count() + b.viewer_presence.receiver_count(), v + b.viewer_presence.receiver_count()))
        };
        let every = viewer_ticks(viewers.receiver_count() + watching_in_rooms);
        let (frames, out, for_viewers) = {
            let mut b = batch.lock().unwrap();
            b.small = tx.receiver_count() + viewers.receiver_count() + in_rooms <= SMALL_ROOM;
            let (frames, out) = b.tables.tick(0, bus.is_some());
            let for_viewers = if n % every == 0 { b.tables.tick(1, false).0 } else { vec![] };
            if frames.is_empty() && for_viewers.is_empty() {
                idle += 1;
                if (idle >= IDLE_TICKS && b.tables.is_empty()) || tx.receiver_count() + viewers.receiver_count() + in_rooms == 0 {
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
        let rooms = (in_rooms > 0).then(|| boards.lock().unwrap());
        for (frame, lineage) in frames {
            let board = frame.board;
            let p = Arc::new(Published::frame(frame, lineage));
            if let Some(room) = rooms.as_ref().and_then(|r| r.get(&board)) {
                let _ = room.presence.send(p.clone());
            }
            let _ = tx.send(p);
        }
        for (frame, lineage) in for_viewers {
            let board = frame.board;
            let p = Arc::new(Published::frame(frame, lineage));
            if let Some(room) = rooms.as_ref().and_then(|r| r.get(&board)) {
                let _ = room.viewer_presence.send(p.clone());
            }
            let _ = viewers.send(p);
        }
        drop(rooms);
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

    fn item(id: Uuid, parent: Uuid, item_type: &str, stag: i64) -> crate::items::Item {
        let now = chrono::Utc::now();
        crate::items::Item { item_id: id, workspace_id: Uuid::nil(), parent_id: Some(parent), item_type: item_type.into(), data: "{}".into(), title: String::new(), stag, created: now, updated: now, deleted: None, merged: false, updated_by: None }
    }

    /// Rooms per board: a board's objects go to its room, and that they
    /// changed to the light channel; the rest (and moved objects) to the
    /// light channel; everything still to those who hear the whole workspace.
    #[tokio::test]
    async fn a_boards_objects_go_to_its_room() {
        let hub = super::Hub::default();
        let (w, a, b, section) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut whole = hub.subscribe(w, false);
        let mut light = hub.subscribe_light(w);
        let (mut on_a, joined) = hub.join_board(w, a, false);
        assert_eq!(joined, 0);
        let (o1, o2, moved, board) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let items = vec![item(o1, a, "object", 5), item(o2, b, "object", 6), item(moved, a, "object", 7), item(board, section, "file", 8)];
        let lineage = vec![vec![o1, a, section, w], vec![o2, b, section, w], vec![moved, a, section, w], vec![board, section, w]];
        hub.publish_with(w, Event::Items { stag: 8, items, origin: None, board_id: None, moved: vec![moved] }, lineage);
        let next = |r: &mut tokio::sync::broadcast::Receiver<std::sync::Arc<super::Published>>| r.try_recv().unwrap();
        // The whole workspace: as it was.
        assert!(matches!(&next(&mut whole.events).event, Event::Items { items, .. } if items.len() == 4));
        // Board a's room: its object (not the one moved there).
        match &next(&mut on_a.events).event {
            Event::Items { items, board_id, stag, .. } => {
                assert_eq!((items.iter().map(|i| i.item_id).collect::<Vec<_>>(), *board_id, *stag), (vec![o1], Some(a), 5));
            }
            e => panic!("{e:?}"),
        }
        assert!(on_a.events.try_recv().is_err());
        // The light channel: that a and b changed (from 5 on, with where they lie), then the rest.
        let changed = next(&mut light);
        match &changed.event {
            Event::Changed { stag, board_ids } => assert_eq!((*stag, board_ids.clone()), (5, vec![a, b])),
            e => panic!("{e:?}"),
        }
        assert_eq!(changed.lineage, vec![vec![a, section, w], vec![b, section, w]]);
        match &next(&mut light).event {
            Event::Items { items, board_id, moved: m, .. } => {
                assert_eq!(items.iter().map(|i| i.item_id).collect::<Vec<_>>(), vec![moved, board]);
                assert_eq!((*board_id, m.clone()), (None, vec![moved]));
            }
            e => panic!("{e:?}"),
        }
        // Rejoining tells the stag published so far; leaving takes what was waiting.
        hub.publish_with(w, Event::Items { stag: 9, items: vec![item(o1, a, "object", 9)], origin: None, board_id: None, moved: vec![] }, vec![vec![o1, a, section, w]]);
        let (rest, lagged) = hub.leave_board(on_a);
        assert_eq!((rest.len(), lagged), (1, false));
        assert_eq!(hub.join_board(w, a, true).1, 9);
    }
}

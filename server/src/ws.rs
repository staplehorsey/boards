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
//! - With `rooms=1` (rooms per board, hub.rs): `{"type": "rooms", "board-ids":
//!   […]}`, the boards it has open, whose objects (and presence) it then
//!   hears; the server answers `{"type": "opened", "board-ids": [those it may
//!   open], "at": {board: stag}}`. Of the objects on other boards it hears
//!   `{"type": "changed", "stag", "board-ids"}` (once a board until it sends
//!   `rooms` again), and reads them (`items.sync` from before `stag`) when it
//!   opens one. Items heard in a board's room carry `board-id`. A `resync`
//!   says from which stag on (`since`) something may have been missed.

use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

use axum::extract::ws::{Message, Utf8Bytes, WebSocket, WebSocketUpgrade};
use axum::extract::{Query, State};
use axum::response::Response;
use futures::stream::SplitSink;
use futures::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};
use tokio::sync::broadcast::error::{RecvError, TryRecvError};
use uuid::Uuid;

use crate::auth::CurrentUser;
use crate::error::ApiResult;
use crate::hub::{Event, Published};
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
    /// `1`: rooms per board (see above).
    rooms: Option<String>,
}

#[derive(Deserialize)]
#[serde(tag = "type", rename_all = "kebab-case")]
enum ClientMsg {
    Write { items: Vec<ItemWrite> },
    /// The whole state on a board, or (`delta`) the fields that changed since
    /// the last presence of this socket (a field null: gone), on the same board
    /// unless it names another.
    Presence {
        #[serde(rename = "board-id")]
        board_id: Option<Uuid>,
        state: Option<Value>,
        delta: Option<Value>,
    },
    Rooms {
        #[serde(rename = "board-ids")]
        board_ids: Vec<Uuid>,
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
    // Small buffers: a connection mostly waits, and thousands of them may
    // (the defaults, 128 KiB each way, came to 300 KiB a connection). They
    // grow for a large message; the write buffer is flushed as it fills.
    // A client that signs in with a token (`Sec-WebSocket-Protocol: boards,
    // bearer.<token>`, auth.rs) gets the `boards` protocol back.
    Ok(upgrade
        .read_buffer_size(8 * 1024)
        .write_buffer_size(16 * 1024)
        .max_write_buffer_size(64 * 1024 * 1024)
        .protocols(["boards"])
        .on_upgrade(move |socket| run(st, socket, workspace, user, role, root, matches!(q.rooms.as_deref(), Some("1" | "true")))))
}

/// Whether `item` (or, for a new item, its parent) lies inside `root`: what a
/// guest hears of (an item moved out of it, too). Writes are `scoped`.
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

/// Whether `writes` stay inside `root` (what is shared with a guest, or open
/// to a visitor), by what is stored, not by what the writes claim: an item
/// that exists is inside it now, and its parent after the write is too (a new
/// item of the same write counts once its parent does). The root itself
/// keeps its place.
async fn scoped(st: &AppState, root: Uuid, writes: &[crate::items::ItemWrite]) -> ApiResult<()> {
    let outside = || crate::error::ApiError::Forbidden("outside what's shared with you".into());
    let mut ids: Vec<Uuid> = writes.iter().flat_map(|w| std::iter::once(w.item_id).chain(w.parent_id)).collect();
    ids.sort();
    ids.dedup();
    let mut inside: std::collections::HashSet<Uuid> =
        crate::teams::within_roots(&st.db, &ids, &[root]).await?.into_iter().map(|(id, _)| id).collect();
    let item_ids: Vec<Uuid> = writes.iter().map(|w| w.item_id).collect();
    let stored: std::collections::HashMap<Uuid, Option<Uuid>> =
        sqlx::query_as::<_, (Uuid, Option<Uuid>)>("SELECT item_id, parent_id FROM items WHERE item_id = ANY($1)")
            .bind(&item_ids)
            .fetch_all(&st.db)
            .await?
            .into_iter()
            .collect();
    // New items under new items of the same write: inside once their parent is.
    loop {
        let more: Vec<Uuid> = writes
            .iter()
            .filter(|w| !stored.contains_key(&w.item_id) && !inside.contains(&w.item_id) && w.parent_id.is_some_and(|p| inside.contains(&p)))
            .map(|w| w.item_id)
            .collect();
        if more.is_empty() {
            break;
        }
        inside.extend(more);
    }
    for w in writes {
        if w.item_id == root {
            if stored.get(&root) != Some(&w.parent_id) {
                return Err(outside());
            }
            continue;
        }
        let item_ok = !stored.contains_key(&w.item_id) || inside.contains(&w.item_id);
        let parent_ok = w.parent_id.is_some_and(|p| inside.contains(&p));
        if !item_ok || !parent_ok {
            return Err(outside());
        }
    }
    Ok(())
}


/// Who a connection may hear of: a guest only what is inside the item shared
/// with them; a member all but what lies in a section hidden from them (a
/// private team's they aren't in, another member's private section).
///
/// A member's sections are classified as events show them (the section is
/// the item of the lineage just under the workspace), each once, and
/// forgotten when teams or memberships change: a section made since (a new
/// member's private section) is asked about when it is first seen.
struct Audience {
    root: Option<Uuid>,
    workspace: Uuid,
    user: Uuid,
    /// Section -> whether this member sees it.
    sections: HashMap<Uuid, bool>,
    /// The workspace's per-item settings for this member (member_access.rs),
    /// read once and again when they change; None: not read yet.
    settings: Option<crate::member_access::Ctx>,
}

impl Audience {
    /// Forgets what was read of sections and settings (they changed).
    fn forget(&mut self) {
        self.sections.clear();
        self.settings = None;
    }
}

impl Audience {
    /// Whether what has `lineage` (it and its ancestors, nearest first) may be heard of.
    async fn sees(&mut self, st: &AppState, lineage: &[Uuid]) -> bool {
        match self.root {
            Some(r) => lineage.contains(&r),
            None => {
                if self.settings.is_none() {
                    // (When the database can't say, as without settings.)
                    self.settings = Some(crate::member_access::Ctx::load(&st.db, self.workspace, self.user).await.unwrap_or_default());
                }
                if let Some(ctx) = self.settings.as_ref().filter(|c| c.has_rows() && c.role.is_some()) {
                    return ctx.access(lineage).is_some();
                }
                // Not under a section (the workspace's own items): seen.
                let Some(at) = lineage.iter().position(|a| *a == self.workspace) else { return true };
                if at == 0 {
                    return true;
                }
                let section = lineage[at - 1];
                if let Some(seen) = self.sections.get(&section) {
                    return *seen;
                }
                // (When the database can't say, hidden.)
                let seen = !crate::teams::section_hidden(&st.db, self.workspace, self.user, section).await.unwrap_or(true);
                if self.sections.len() > 4096 {
                    self.sections.clear();
                }
                self.sections.insert(section, seen);
                seen
            }
        }
    }

    /// `sees`, asking the database for the lineage (when the event didn't
    /// carry it).
    async fn sees_in_db(&mut self, st: &AppState, item: Uuid, parent: Option<Uuid>) -> bool {
        match self.root {
            Some(r) => inside(st, r, item, parent).await,
            None => {
                let lineage = crate::sharing::lineage(&st.db, item).await.unwrap_or_default();
                lineage.is_empty() || self.sees(st, &lineage).await
            }
        }
    }
}

/// What connection `me` with `audience` sends for `p`, if anything: the
/// event as encoded once for everyone, or (when only some of its items may
/// be heard of) those items, encoded for this connection. Presence of the
/// connections `gone` (that left, as this connection has heard) is left out.
/// (A connection hears its own presence in a batch, and skips it.)
async fn outgoing(st: &AppState, audience: &mut Audience, seen: &mut crate::presence::Seen, gone: &HashSet<Uuid>, p: &Published) -> Option<Utf8Bytes> {
    match &p.event {
        Event::Items { stag, items, origin, board_id, moved } => {
            let mut keep = Vec::with_capacity(items.len());
            for (i, item) in items.iter().enumerate() {
                keep.push(match p.lineage.get(i).filter(|l| !l.is_empty()) {
                    Some(l) => audience.sees(st, l).await,
                    None => audience.sees_in_db(st, item.item_id, item.parent_id).await,
                });
            }
            if keep.iter().all(|k| *k) {
                Some(p.json())
            } else if !keep.iter().any(|k| *k) {
                None
            } else {
                let kept = items.iter().zip(&keep).filter(|(_, k)| **k).map(|(i, _)| i.clone()).collect();
                serde_json::to_string(&Event::Items { stag: *stag, items: kept, origin: *origin, board_id: *board_id, moved: moved.clone() }).ok().map(Into::into)
            }
        }
        // A tick's presence on a board: what is near this socket (presence.rs).
        Event::Presences { board_id, .. } => {
            let frame = p.frame.as_ref()?;
            if seen.board != Some(*board_id) {
                return None;
            }
            let sees = match p.lineage.first().filter(|l| !l.is_empty()) {
                Some(l) => audience.sees(st, l).await,
                None => audience.sees_in_db(st, *board_id, None).await,
            };
            if !sees {
                return None;
            }
            seen.of_frame(frame, gone).map(Into::into)
        }
        // (Handled by the connection: `Conn::changed`.)
        Event::Changed { .. } => None,
        Event::Voting { board_id, .. } => {
            let sees = match p.lineage.first().filter(|l| !l.is_empty()) {
                Some(l) => audience.sees(st, l).await,
                None => audience.sees_in_db(st, *board_id, None).await,
            };
            sees.then(|| p.json())
        }
        // (Presence is heard in batches.)
        Event::Presence { .. } => None,
        // Share changes are for the socket itself (guests), not the client.
        Event::Account { event, .. } if event.starts_with("shares") => None,
        Event::Account { .. } if audience.root.is_some() => None,
        Event::Closed => None,
        Event::Account { .. } | Event::Left { .. } | Event::Resync => Some(p.json()),
    }
}

/// The whole presence state of a socket after a presence message: `state`
/// replaces it, `delta` changes it (a null field: removed), on the board the
/// message names or the last one. None when it says nothing usable (a delta
/// with no board known).
fn merge_presence(last: &mut Option<(Uuid, serde_json::Map<String, Value>)>, board: Option<Uuid>, state: Option<Value>, delta: Option<Value>) -> Option<(Uuid, Value)> {
    let board = board.or(last.as_ref().map(|(b, _)| *b))?;
    let mut now = match (state, delta) {
        (Some(Value::Object(s)), _) => s,
        (_, Some(Value::Object(d))) => {
            let mut base = match last.take() {
                Some((b, s)) if b == board => s,
                _ => serde_json::Map::new(),
            };
            for (k, v) in d {
                if v.is_null() {
                    base.remove(&k);
                } else {
                    base.insert(k, v);
                }
            }
            base
        }
        _ => return None,
    };
    now.retain(|_, v| !v.is_null());
    *last = Some((board, now.clone()));
    Some((board, Value::Object(now)))
}

/// How long a connection may take to accept what is sent to it before it is
/// let go (it reconnects and catches up).
const SEND_TIMEOUT: Duration = Duration::from_secs(10);
/// How long a connection may go without saying anything (clients ping every
/// 30 seconds) before it is taken for gone: a socket that died without closing
/// (a laptop asleep, a network dropped) would otherwise stay on its board, and
/// its user would see their own old cursor as someone else's.
const IDLE_TIMEOUT: Duration = Duration::from_secs(100);
/// At most this many events are taken at once, to be sent together.
const BATCH: usize = 256;
/// How often at most a socket looks again at everyone on its board (when its view moves).
const SCAN_EVERY: Duration = Duration::from_millis(200);
/// How long a board's lineage is reused for the presence on it.
const BOARD_LINEAGE_TTL: Duration = Duration::from_secs(2);

/// Sends `out` (one flush for all of it). False when the connection is gone
/// or too slow.
async fn send_all(tx: &mut SplitSink<WebSocket, Message>, out: &mut Vec<Utf8Bytes>) -> bool {
    if out.is_empty() {
        return true;
    }
    let sending = async {
        for text in out.drain(..) {
            tx.feed(Message::Text(text)).await?;
        }
        tx.flush().await
    };
    matches!(tokio::time::timeout(SEND_TIMEOUT, sending).await, Ok(Ok(())))
}

/// How many boards a connection may have open at once (rooms per board).
const MAX_ROOMS: usize = 8;

/// A board a connection has open (rooms per board): its room, the stag
/// published when it was opened, and the highest stag heard in it.
struct Open {
    board: Uuid,
    sub: crate::hub::Subscription,
    joined: i64,
    through: i64,
}

enum FromRoom {
    Event(usize, Result<std::sync::Arc<Published>, RecvError>),
    Presence(usize, Result<std::sync::Arc<Published>, RecvError>),
}

/// The next thing heard in one of the rooms of the boards open.
async fn next_in(open: &mut [Open]) -> FromRoom {
    match open {
        [] => return std::future::pending().await,
        // (One board open, the usual: no futures to box.)
        [o] => {
            return tokio::select! {
                ev = o.sub.events.recv() => FromRoom::Event(0, ev),
                pv = o.sub.presence.recv() => FromRoom::Presence(0, pv),
            };
        }
        _ => {}
    }
    type Next<'a> = std::pin::Pin<Box<dyn std::future::Future<Output = FromRoom> + Send + 'a>>;
    let mut futures: Vec<Next> = Vec::with_capacity(open.len() * 2);
    for (i, o) in open.iter_mut().enumerate() {
        let crate::hub::Subscription { events, presence } = &mut o.sub;
        futures.push(Box::pin(async move { FromRoom::Event(i, events.recv().await) }));
        futures.push(Box::pin(async move { FromRoom::Presence(i, presence.recv().await) }));
    }
    futures::future::select_all(futures).await.0
}

/// A connection's state: who it is, what it may hear, what it has sent.
struct Conn {
    st: AppState,
    workspace: Uuid,
    who: CurrentUser,
    role: Role,
    root: Option<Uuid>,
    root_lineage: Vec<Uuid>,
    audience: Audience,
    /// Connections that left, whose presence still on its way is dropped.
    gone: HashSet<Uuid>,
    /// What this socket's client has of the presence on its board (presence.rs).
    seen: crate::presence::Seen,
    viewing: bool,
    out: Vec<Utf8Bytes>,
    /// The highest stag heard (of the workspace, or its light channel).
    through: i64,
    /// Rooms per board: the boards whose change was told since the client
    /// last opened boards.
    told: HashSet<Uuid>,
}

impl Conn {
    /// Takes in what was published: true when the connection is to end.
    async fn take(&mut self, p: &Published) -> bool {
        match &p.event {
            Event::Closed => return true,
            Event::Left { connection: c } => {
                if self.gone.len() > 4096 {
                    self.gone.clear();
                }
                self.gone.insert(*c);
            }
            // Teams or members changed: what is hidden from this member may have.
            Event::Account { event, .. } if self.root.is_none() && (event == "teams" || event == "members" || event == "member-access") => {
                self.audience.forget();
            }
            // The shares of the guest's item (or what it is in) changed
            // (sharing.rs): a guest whose access went (a link removed, a new
            // password) is let go; a changed access applies to what they may write.
            Event::Account { event, .. } if event.starts_with("shares") => {
                if let Some(r) = self.root {
                    let concerned = match event.strip_prefix("shares") {
                        Some("") => true,
                        Some(id) => id.strip_prefix(':').and_then(|i| i.parse::<Uuid>().ok()).is_some_and(|i| self.root_lineage.contains(&i)),
                        None => false,
                    };
                    if concerned {
                        let access = match items::get(&self.st.db, r).await {
                            Ok(item) => crate::sharing::require_item(&self.st, &item, &self.who, Role::Viewer).await.ok(),
                            Err(_) => None,
                        };
                        match access {
                            Some(a) => self.role = a,
                            None => return true,
                        }
                    }
                }
            }
            Event::Changed { .. } => {
                self.changed(p, &[]).await;
                return false;
            }
            _ => {}
        }
        if let Some(text) = outgoing(&self.st, &mut self.audience, &mut self.seen, &self.gone, p).await {
            self.out.push(text);
        }
        false
    }

    /// Rooms per board: that objects on boards changed, for the boards the
    /// client doesn't have open (or had open only after): once a board until
    /// it opens boards again, and if it may see them.
    async fn changed(&mut self, p: &Published, open: &[Open]) {
        let Event::Changed { stag, board_ids } = &p.event else { return };
        let mut tell = vec![];
        for (k, b) in board_ids.iter().enumerate() {
            if self.told.contains(b) || open.iter().any(|o| o.board == *b && *stag > o.joined) {
                continue;
            }
            let sees = match p.lineage.get(k).filter(|l| !l.is_empty()) {
                Some(l) => self.audience.sees(&self.st, l).await,
                None => self.audience.sees_in_db(&self.st, *b, None).await,
            };
            if sees {
                self.told.insert(*b);
                tell.push(*b);
            }
        }
        if !tell.is_empty() {
            self.out.push(json!({"type": "changed", "stag": stag, "board-ids": tell}).to_string().into());
        }
    }

    /// What was missed from stag `since` on: the client reads it again.
    fn resync(&mut self, since: i64) {
        self.out.push(json!({"type": "resync", "since": since}).to_string().into());
    }

    /// Presence a connection fell behind on is just missed; what it had may
    /// be wrong, so it is sent all that is near again.
    fn presence_lagged(&mut self) {
        self.seen.forget();
        if let Some(board) = self.seen.board {
            if let Some(text) = self.seen.of_all(&self.st.hub.presence_on(self.workspace, board, self.viewing)) {
                self.out.push(text.into());
            }
        }
    }
}

fn stag_of(p: &Published) -> Option<i64> {
    match &p.event {
        Event::Items { stag, .. } | Event::Changed { stag, .. } => Some(*stag),
        _ => None,
    }
}

async fn run(st: AppState, socket: WebSocket, workspace: Uuid, who: CurrentUser, role: Role, root: Option<Uuid>, rooms: bool) {
    let user = who.user_id;
    // A guest's shared item and what it is inside, once: a change to the shares
    // of one of them is what may change the guest's access (sharing.rs).
    let root_lineage: Vec<Uuid> = match root {
        Some(r) => crate::sharing::lineage(&st.db, r).await.unwrap_or_default(),
        None => vec![],
    };
    let connection = Uuid::new_v4();
    // Who can't edit only watches: in a crowd they hear presence less often.
    let viewing = role < Role::Member;
    // The whole workspace; or (rooms per board) its light channel, and the
    // rooms of the boards open (`open`), with their presence.
    let (mut sub, _no_presence) = if rooms {
        let (keep, presence) = tokio::sync::broadcast::channel(1);
        (crate::hub::Subscription { events: st.hub.subscribe_light(workspace), presence }, Some(keep))
    } else {
        (st.hub.subscribe(workspace, viewing), None)
    };
    let mut open: Vec<Open> = vec![];
    // Editor-hours and sockets open, for the workspace's usage (usage.rs).
    let _usage = crate::usage::socket(workspace, role >= Role::Member && root.is_none());
    // The account's own events (profile, settings, the list of workspaces).
    let mut account = st.hub.subscribe_account(user);
    let mut c = Conn {
        st: st.clone(),
        workspace,
        who,
        role,
        root,
        root_lineage,
        audience: Audience { root, workspace, user, sections: HashMap::new(), settings: None },
        gone: HashSet::new(),
        seen: crate::presence::Seen::new(connection),
        viewing,
        out: Vec::new(),
        through: 0,
        told: HashSet::new(),
    };
    let mut board_lineage: Option<(Uuid, Vec<Uuid>, Instant)> = None;
    // This socket's presence as last told (board, whole state): what a delta changes.
    let mut presence: Option<(Uuid, serde_json::Map<String, Value>)> = None;
    let mut last_scan: Option<Instant> = None;
    let (mut tx, mut rx) = socket.split();
    let hello = json!({ "type": "hello", "connection": connection });
    if tx.send(Message::Text(hello.to_string().into())).await.is_err() {
        return;
    }
    let idle = tokio::time::sleep(IDLE_TIMEOUT);
    tokio::pin!(idle);
    loop {
        tokio::select! {
            () = &mut idle => break,
            ev = sub.events.recv() => {
                let mut ev = ev;
                let mut closed = false;
                let mut taken = 1;
                loop {
                    match ev {
                        Ok(p) => {
                            if let Some(s) = stag_of(&p) { c.through = c.through.max(s); }
                            let ends = match &p.event {
                                Event::Changed { .. } => { c.changed(&p, &open).await; false }
                                _ => c.take(&p).await,
                            };
                            if ends { closed = true; break; }
                        }
                        // Fell behind: tell the client to resync from its stag.
                        Err(RecvError::Lagged(_)) => { let since = c.through; c.resync(since); }
                        Err(RecvError::Closed) => { closed = true; break; }
                    }
                    // More that is waiting goes in the same flush. (What is
                    // taken is always sent: past BATCH, the next waits its turn.)
                    if taken == BATCH { break; }
                    taken += 1;
                    ev = match sub.events.try_recv() {
                        Ok(p) => Ok(p),
                        Err(TryRecvError::Lagged(n)) => Err(RecvError::Lagged(n)),
                        Err(_) => break,
                    };
                }
                if closed || !send_all(&mut tx, &mut c.out).await { break; }
            }
            pv = sub.presence.recv(), if !rooms => {
                if matches!(pv, Err(RecvError::Lagged(_))) {
                    c.presence_lagged();
                }
                let mut pv = pv.ok();
                let mut taken = 1;
                while let Some(p) = pv.take() {
                    if let Some(text) = outgoing(&c.st, &mut c.audience, &mut c.seen, &c.gone, &p).await { c.out.push(text); }
                    if taken == BATCH { break; }
                    taken += 1;
                    pv = sub.presence.try_recv().ok();
                }
                if !send_all(&mut tx, &mut c.out).await { break; }
            }
            heard = next_in(&mut open) => {
                match heard {
                    FromRoom::Event(i, ev) => {
                        let mut ev = ev;
                        let mut taken = 1;
                        loop {
                            match ev {
                                Ok(p) => {
                                    if let Some(s) = stag_of(&p) { open[i].through = open[i].through.max(s); }
                                    if let Some(text) = outgoing(&c.st, &mut c.audience, &mut c.seen, &c.gone, &p).await { c.out.push(text); }
                                }
                                Err(RecvError::Lagged(_)) => { let since = open[i].through; c.resync(since); }
                                // (The room went: not while this connection is in it.)
                                Err(RecvError::Closed) => break,
                            }
                            if taken == BATCH { break; }
                            taken += 1;
                            ev = match open[i].sub.events.try_recv() {
                                Ok(p) => Ok(p),
                                Err(TryRecvError::Lagged(n)) => Err(RecvError::Lagged(n)),
                                Err(_) => break,
                            };
                        }
                    }
                    FromRoom::Presence(i, pv) => {
                        if matches!(pv, Err(RecvError::Lagged(_))) {
                            c.presence_lagged();
                        }
                        let mut pv = pv.ok();
                        let mut taken = 1;
                        while let Some(p) = pv.take() {
                            if let Some(text) = outgoing(&c.st, &mut c.audience, &mut c.seen, &c.gone, &p).await { c.out.push(text); }
                            if taken == BATCH { break; }
                            taken += 1;
                            pv = open[i].sub.presence.try_recv().ok();
                        }
                    }
                }
                if !send_all(&mut tx, &mut c.out).await { break; }
            }
            ev = account.events.recv() => {
                let Ok(p) = ev else { continue };
                let Event::Account { workspace_id, event } = &p.event else { continue };
                c.out.push(p.json());
                if !send_all(&mut tx, &mut c.out).await { break; }
                if *workspace_id == Some(workspace) && root.is_none() {
                    // Membership of this workspace changed: a removed member is
                    // let go (after hearing of it), a changed role applies to
                    // what this socket may write.
                    match ws::role(&st.db, workspace, user).await {
                        Ok(Some(r)) => c.role = r,
                        Ok(None) | Err(_) => break,
                    }
                    // Joining or leaving a private team changes what is hidden.
                    c.audience.forget();
                    let _ = event;
                }
            }
            msg = rx.next() => {
                let Some(Ok(msg)) = msg else { break };
                idle.as_mut().reset(tokio::time::Instant::now() + IDLE_TIMEOUT);
                let Message::Text(text) = msg else { continue };
                // Half of a character (a lone UTF-16 surrogate escape, which no Rust string can
                // hold) would make the whole message unreadable and the client's write lost: it
                // is read as U+FFFD, and the writer is given back what was stored (`repaired`).
                let (parsed, repaired) = match serde_json::from_str::<ClientMsg>(&text) {
                    Err(e) => match crate::transit::repair_lone_surrogates(&text) {
                        Some(fixed) => (serde_json::from_str::<ClientMsg>(&fixed), true),
                        None => (Err(e), false),
                    },
                    ok => (ok, false),
                };
                let reply = match parsed {
                    Ok(ClientMsg::Write { items: mut writes }) => {
                        // (And in the transit text of an item's data or diff.)
                        let repaired = items::repair_writes(&mut writes) || repaired;
                        let role = c.role;
                        // What it writes as not deleted: if one stays deleted (someone deleted
                        // it meanwhile, and a write doesn't undelete: items.rs), the client is told.
                        let live: HashSet<Uuid> = writes.iter().filter(|w| !w.deleted).map(|w| w.item_id).collect();
                        // And if the server merged into one (others' reactions on a comment), it gets
                        // the merged item: its own write's broadcast is one it skips.
                        let sent: HashMap<Uuid, String> = writes.iter().map(|w| (w.item_id, w.data.clone())).collect();
                        let result = async {
                            items::check_writer(&st.db, role, user, &writes).await?;
                            // (items::write checks the private teams.)
                            if let Some(r) = root {
                                scoped(&st, r, &writes).await?;
                            }
                            billing::check_writable(&st, workspace).await?;
                            billing::check_object_limit(&st, workspace, &writes).await?;
                            items::write(&st.db, &st.hub, workspace, user, writes, Some(connection)).await
                        }.await;
                        match result {
                            Ok(written) => {
                                // The plan's limits, now (the objects used so far); none without billing.
                                let limits = if st.config.billing {
                                    let plan: String = sqlx::query_scalar("SELECT plan FROM workspaces WHERE workspace_id = $1")
                                        .bind(workspace)
                                        .fetch_one(&st.db)
                                        .await
                                        .unwrap_or_default();
                                    billing::limits(&st, workspace, &plan).await.unwrap_or_else(|_| json!({}))
                                } else {
                                    json!({})
                                };
                                // A diff write that landed over others' changes: the item as merged.
                                // (Or a whole comment that took in others' reactions: it differs from what was sent.)
                                let merged: Vec<&crate::items::Item> = written
                                    .iter()
                                    .filter(|i| {
                                        i.merged
                                            || (repaired && i.deleted.is_none())
                                            || (i.deleted.is_none() && i.item_type == "comment" && sent.get(&i.item_id).is_some_and(|d| !d.starts_with('\u{1}') && *d != i.data))
                                    })
                                    .collect();
                                let deleted: Vec<&crate::items::Item> = written.iter().filter(|i| i.deleted.is_some() && live.contains(&i.item_id)).collect();
                                let mut answer = json!({"type": "written", "stag": written.last().map(|i| i.stag), "limits": limits, "merged": merged});
                                if !deleted.is_empty() {
                                    answer["deleted"] = json!(deleted);
                                }
                                answer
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
                    Ok(ClientMsg::Presence { board_id, state, delta }) => {
                        let Some((board_id, state)) = merge_presence(&mut presence, board_id, state, delta) else { continue };
                        let fresh = matches!(&board_lineage, Some((b, _, at)) if *b == board_id && at.elapsed() < BOARD_LINEAGE_TTL);
                        if !fresh {
                            let l = crate::sharing::lineage(&st.db, board_id).await.unwrap_or_default();
                            board_lineage = Some((board_id, l, Instant::now()));
                        }
                        let lineage = board_lineage.as_ref().map(|(_, l, _)| l.clone()).unwrap_or_default();
                        // Its board, view and whom it follows decide what it hears of the others':
                        // when they change, everyone on the board as they are (at most 5 times a second).
                        let moved = c.seen.own(board_id, &state);
                        let editor = c.role >= Role::Member;
                        st.hub.publish_with(workspace, Event::Presence { board_id, user_id: user, connection, state, editor }, vec![lineage.clone()]);
                        if moved && last_scan.is_none_or(|t| t.elapsed() >= SCAN_EVERY) && c.audience.sees(&st, &lineage).await {
                            last_scan = Some(Instant::now());
                            if let Some(text) = c.seen.of_all(&st.hub.presence_on(workspace, board_id, viewing)) {
                                c.out.push(text.into());
                                if !send_all(&mut tx, &mut c.out).await { break; }
                            }
                        }
                        continue;
                    }
                    Ok(ClientMsg::Rooms { board_ids }) if rooms => {
                        let mut want: Vec<Uuid> = board_ids;
                        want.dedup();
                        want.truncate(MAX_ROOMS);
                        // Those it closed: what their rooms had for it still goes.
                        let mut k = 0;
                        while k < open.len() {
                            if want.contains(&open[k].board) {
                                k += 1;
                                continue;
                            }
                            let o = open.remove(k);
                            let (rest, lagged) = st.hub.leave_board(o.sub);
                            for p in rest {
                                if let Some(text) = outgoing(&st, &mut c.audience, &mut c.seen, &c.gone, &p).await { c.out.push(text); }
                            }
                            if lagged { c.resync(o.through); }
                        }
                        // Those it opens, if it may see them.
                        let mut at = serde_json::Map::new();
                        for b in want {
                            if let Some(o) = open.iter().find(|o| o.board == b) {
                                at.insert(b.to_string(), json!(o.joined));
                                continue;
                            }
                            let lineage = crate::sharing::lineage(&st.db, b).await.unwrap_or_default();
                            if lineage.is_empty() || !c.audience.sees(&st, &lineage).await {
                                continue;
                            }
                            let (sub, joined) = st.hub.join_board(workspace, b, viewing);
                            open.push(Open { board: b, sub, joined, through: joined });
                            at.insert(b.to_string(), json!(joined));
                        }
                        // It reads what changed on the boards it opens: from now on it is told again.
                        c.told.clear();
                        let opened: Vec<String> = at.keys().cloned().collect();
                        json!({"type": "opened", "board-ids": opened, "at": at})
                    }
                    Ok(ClientMsg::Rooms { .. }) => json!({"type": "error", "message": "rooms: connect with rooms=1"}),
                    Ok(ClientMsg::Ping) => json!({"type": "pong"}),
                    Err(e) => json!({"type": "error", "message": e.to_string()}),
                };
                c.out.push(reply.to_string().into());
                if !send_all(&mut tx, &mut c.out).await { break; }
            }
        }
    }
    st.hub.publish(workspace, Event::Left { connection });
}

#[cfg(test)]
mod tests {
    use super::merge_presence;
    use serde_json::json;
    use uuid::Uuid;

    /// A presence delta changes the socket's whole state (a null field goes);
    /// on its board unless it names another; nothing without a board.
    #[test]
    fn presence_deltas_merge_into_the_whole_state() {
        let (a, b) = (Uuid::new_v4(), Uuid::new_v4());
        let mut last = None;
        assert!(merge_presence(&mut last, None, None, Some(json!({"pos": {"x": 1}}))).is_none(), "no board yet");
        let (board, s) = merge_presence(&mut last, Some(a), Some(json!({"pos": {"x": 1, "y": 2}, "name": "A", "moving": {"ids": ["x"]}})), None).unwrap();
        assert_eq!((board, s["name"].clone()), (a, json!("A")));
        let (board, s) = merge_presence(&mut last, None, None, Some(json!({"pos": {"x": 5, "y": 2}, "moving": null, "t": 9}))).unwrap();
        assert_eq!(board, a);
        assert_eq!(s, json!({"pos": {"x": 5, "y": 2}, "name": "A", "t": 9}));
        // Another board: what it says, alone.
        let (board, s) = merge_presence(&mut last, Some(b), None, Some(json!({"name": "B"}))).unwrap();
        assert_eq!((board, s), (b, json!({"name": "B"})));
    }
}


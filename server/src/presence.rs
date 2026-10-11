//! Presence: each connection's pointer, view, selection… on a board.
//!
//! A client sends its whole state, then what changed (ws.rs keeps the whole
//! state of each socket), up to 20 times a second. The hub keeps the latest
//! per connection and board (`Tables`), and every tick (hub.rs)
//! makes, for each connection that changed, its entry in three forms,
//! encoded once: `full` (the whole state), `light` (who it is: the name, no
//! pointer) and `delta` (only the fields that changed since the last tick,
//! a removed one as null).
//!
//! Each socket then sends its client (`Seen`) only what is near: the full
//! state once, then deltas, for the connections whose pointer or view is
//! near its own view (with a margin of half the view each way), and for the
//! one it follows; the light entry for everyone else, so that the list of
//! people on the board stays whole. A connection that goes out of reach
//! gets its light entry again (its cursor goes). A frame is the encoded
//! entries put together, not encoded per socket.
//!
//! In a crowd, those who can't edit stay to themselves: on a board with more
//! than `CROWD` of them, they aren't listed one by one (as many as there are
//! watchers, to as many: it doesn't scale), only how many they are
//! (`watching`), when it changes.
//!
//! On the wire: `{"type":"presences","board-id":…,"presences":[{"connection",
//! "user-id","state":{…},"full":true}|{"connection","state":{changed
//! fields}}|{"connection","state":null}],"watching"?:n}`; `state: null`: gone
//! from the board (or from the list, into the crowd).

use std::collections::HashMap;
use std::sync::Arc;

use serde_json::{json, Map, Value};
use uuid::Uuid;

/// Those who can't edit on a board beyond which their pointers stay to themselves.
pub const CROWD: usize = 25;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Rect {
    x: f64,
    y: f64,
    w: f64,
    h: f64,
}

impl Rect {
    fn of(v: &Value) -> Option<Rect> {
        let n = |k: &str| v.get(k).and_then(Value::as_f64);
        let r = Rect { x: n("x")?, y: n("y")?, w: n("width")?, h: n("height")? };
        (r.w > 0.0 && r.h > 0.0).then_some(r)
    }

    /// Grown by `f` of its size on each side.
    fn grown(&self, f: f64) -> Rect {
        Rect { x: self.x - self.w * f, y: self.y - self.h * f, w: self.w * (1.0 + 2.0 * f), h: self.h * (1.0 + 2.0 * f) }
    }

    fn contains(&self, (x, y): (f64, f64)) -> bool {
        x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h
    }

    fn meets(&self, o: &Rect) -> bool {
        self.x <= o.x + o.w && o.x <= self.x + self.w && self.y <= o.y + o.h && o.y <= self.y + self.h
    }
}

fn point(v: &Value) -> Option<(f64, f64)> {
    Some((v.get("x")?.as_f64()?, v.get("y")?.as_f64()?))
}

/// A connection's entry on a board, as a tick made it.
#[derive(Debug)]
pub struct Shown {
    pub connection: Uuid,
    pub pos: Option<(f64, f64)>,
    pub view: Option<Rect>,
    /// What it does concerns objects wherever they are, not only where its
    /// pointer is (it moves objects, or has some selected): it goes out whole
    /// to everyone on the board, near or not.
    pub pinned: bool,
    /// Not listed (a watcher in a crowd, see `CROWD`): out of the list of
    /// those who had it.
    pub hidden: bool,
    pub full: Arc<str>,
    pub light: Arc<str>,
    /// What changed since the entry before (none when only made for a table).
    pub delta: Option<Arc<str>>,
}

/// What a tick sends for a board: the entries that changed, and who left it.
#[derive(Debug, Default)]
pub struct Frame {
    pub board: Uuid,
    pub entries: Vec<Arc<Shown>>,
    pub gone: Vec<Uuid>,
    /// How many watch in the crowd, when it changed.
    pub watching: Option<usize>,
}

/// One connection on a board.
struct Conn {
    user_id: Uuid,
    editor: bool,
    state: Map<String, Value>,
    /// Changed since its last entry, on each channel (everyone's, viewers').
    dirty: [bool; 2],
    /// Its entry on each channel, and the state it was made from.
    shown: [Option<(Arc<Shown>, Map<String, Value>)>; 2],
    /// Heard from another process (not sent on to the others).
    remote: bool,
}

#[derive(Default)]
struct Board {
    lineage: Vec<Uuid>,
    conns: HashMap<Uuid, Conn>,
    gone: [Vec<Uuid>; 2],
    /// How many watch in the crowd, as last sent on each channel.
    watching: [usize; 2],
}

/// The presence of one room, by board.
#[derive(Default)]
pub struct Tables {
    boards: HashMap<Uuid, Board>,
}

/// What a connection's state shows when it is hidden: who it is.
fn light_state(state: &Map<String, Value>) -> Map<String, Value> {
    let mut m = Map::new();
    if let Some(name) = state.get("name") {
        m.insert("name".into(), name.clone());
    }
    m
}

/// Whether a state moves or resizes objects, draws a stroke, or has some
/// selected: those are drawn on the board (the objects follow the move, are
/// outlined), wherever the pointer is.
fn pinned(state: &Map<String, Value>) -> bool {
    ["moving", "resizing", "stroke"].iter().any(|k| state.get(*k).is_some_and(|m| !m.is_null()))
        || state.get("selection").and_then(Value::as_array).is_some_and(|s| !s.is_empty())
}

/// An entry: whole (`full`, with who it is) or what changed (the client knows
/// whose it is from the whole one it had first).
fn entry(connection: Uuid, user_id: Uuid, state: &Map<String, Value>, full: bool) -> Arc<str> {
    let mut e = json!({ "connection": connection, "state": state });
    if full {
        e["user-id"] = json!(user_id);
        e["full"] = Value::Bool(true);
    }
    e.to_string().into()
}

/// The fields of `now` that differ from `before`, and those gone (null).
fn diff(before: &Map<String, Value>, now: &Map<String, Value>) -> Map<String, Value> {
    let mut d = Map::new();
    for (k, v) in now {
        if before.get(k) != Some(v) {
            d.insert(k.clone(), v.clone());
        }
    }
    for k in before.keys() {
        if !now.contains_key(k) {
            d.insert(k.clone(), Value::Null);
        }
    }
    d
}

impl Tables {
    /// `connection` (of `user_id`; `editor`: may edit) is on `board` with
    /// `state`; it is off any other board.
    pub fn put(&mut self, board: Uuid, lineage: Vec<Uuid>, connection: Uuid, user_id: Uuid, editor: bool, state: Value, remote: bool) {
        let Value::Object(state) = state else { return };
        for (b, other) in self.boards.iter_mut() {
            if *b != board && other.conns.remove(&connection).is_some() {
                other.gone[0].push(connection);
                other.gone[1].push(connection);
            }
        }
        let b = self.boards.entry(board).or_default();
        if !lineage.is_empty() {
            b.lineage = lineage;
        }
        let c = b.conns.entry(connection).or_insert_with(|| Conn {
            user_id,
            editor,
            state: Map::new(),
            dirty: [true; 2],
            shown: [None, None],
            remote,
        });
        c.editor = editor;
        c.remote = remote;
        c.state = state;
        c.dirty = [true; 2];
    }

    /// `connection` left (the socket closed): it is off every board. (Its
    /// clients hear `left`.)
    pub fn left(&mut self, connection: Uuid) {
        for b in self.boards.values_mut() {
            b.conns.remove(&connection);
        }
    }

    pub fn is_empty(&self) -> bool {
        self.boards.values().all(|b| b.conns.is_empty())
    }

    /// The frames of what changed on channel `ch` (0: everyone's, 1:
    /// viewers'), with each board's lineage; and the states made here that
    /// changed (for the other processes), when `local` is asked for.
    pub fn tick(&mut self, ch: usize, local: bool) -> (Vec<(Frame, Vec<Uuid>)>, Vec<(Uuid, Vec<Uuid>, Vec<(Uuid, Uuid, bool, Value)>)>) {
        let mut frames = vec![];
        let mut out = vec![];
        self.boards.retain(|_, b| !b.conns.is_empty() || !b.gone[0].is_empty() || !b.gone[1].is_empty());
        for (board, b) in self.boards.iter_mut() {
            let watchers = b.conns.values().filter(|c| !c.editor).count();
            let crowd = watchers > CROWD;
            let in_crowd = if crowd { watchers } else { 0 };
            // A crowd now, or no more: the watchers leave the list, or come back to it.
            if (in_crowd == 0) != (b.watching[ch] == 0) {
                for c in b.conns.values_mut().filter(|c| !c.editor) {
                    c.dirty[ch] = true;
                }
            }
            let watching = (in_crowd != b.watching[ch]).then_some(in_crowd);
            b.watching[ch] = in_crowd;
            let mut frame = Frame { board: *board, entries: vec![], gone: std::mem::take(&mut b.gone[ch]), watching };
            let mut changed = vec![];
            for (id, c) in b.conns.iter_mut() {
                if !c.dirty[ch] {
                    continue;
                }
                c.dirty[ch] = false;
                if local && ch == 0 && !c.remote {
                    changed.push((*id, c.user_id, c.editor, Value::Object(c.state.clone())));
                }
                let hidden = crowd && !c.editor;
                if hidden {
                    // In the crowd: once, out of the list (of those who had it).
                    if c.shown[ch].as_ref().is_some_and(|(s, _)| s.hidden) {
                        continue;
                    }
                    let was_listed = c.shown[ch].is_some();
                    let marker = Arc::new(Shown {
                        connection: *id,
                        pos: None,
                        view: None,
                        pinned: false,
                        hidden: true,
                        full: "".into(),
                        light: "".into(),
                        delta: None,
                    });
                    c.shown[ch] = Some((marker.clone(), Map::new()));
                    if was_listed {
                        frame.entries.push(marker);
                    }
                    continue;
                }
                let shows = c.state.clone();
                let before = c.shown[ch].as_ref().map(|(_, s)| s.clone()).unwrap_or_default();
                let delta = diff(&before, &shows);
                if delta.is_empty() && c.shown[ch].is_some() {
                    continue;
                }
                let light = light_state(&c.state);
                let shown = Arc::new(Shown {
                    connection: *id,
                    pos: (!hidden).then(|| c.state.get("pos").and_then(point)).flatten(),
                    view: (!hidden).then(|| c.state.get("view").and_then(Rect::of)).flatten(),
                    pinned: !hidden && pinned(&c.state),
                    hidden,
                    full: entry(*id, c.user_id, &shows, true),
                    light: entry(*id, c.user_id, &light, true),
                    delta: Some(entry(*id, c.user_id, &delta, false)),
                });
                c.shown[ch] = Some((shown.clone(), shows));
                frame.entries.push(shown);
            }
            if !frame.entries.is_empty() || !frame.gone.is_empty() || frame.watching.is_some() {
                frames.push((frame, b.lineage.clone()));
            }
            if !changed.is_empty() {
                out.push((*board, b.lineage.clone(), changed));
            }
        }
        (frames, out)
    }

    /// Everyone listed on `board` as last shown on channel `ch`, and how
    /// many watch in the crowd (for a socket that has just come, or moved
    /// its view).
    pub fn shown(&self, board: Uuid, ch: usize) -> (Vec<Arc<Shown>>, usize) {
        let Some(b) = self.boards.get(&board) else { return (vec![], 0) };
        let listed = b
            .conns
            .values()
            .filter_map(|c| c.shown[ch].as_ref().or(c.shown[0].as_ref()).map(|(s, _)| s.clone()))
            .filter(|s| !s.hidden)
            .collect();
        (listed, b.watching[ch])
    }
}

#[derive(Clone, Copy, PartialEq)]
enum Known {
    Light,
    Full,
}

/// What one socket's client has been sent of the presence on its board.
pub struct Seen {
    me: Uuid,
    pub board: Option<Uuid>,
    view: Option<Rect>,
    following: Option<Uuid>,
    known: HashMap<Uuid, Known>,
    /// How many watch in the crowd, as sent.
    watching: usize,
}

impl Seen {
    pub fn new(me: Uuid) -> Seen {
        Seen { me, board: None, view: None, following: None, known: HashMap::new(), watching: 0 }
    }

    /// This socket's own presence: its board, view and whom it follows.
    /// True when what is near may have changed (the board or the view).
    pub fn own(&mut self, board: Uuid, state: &Value) -> bool {
        let view = state.get("view").and_then(Rect::of);
        let following = state.get("following").and_then(Value::as_str).and_then(|s| s.parse().ok());
        let moved = self.board != Some(board) || self.view != view || self.following != following;
        if self.board != Some(board) {
            self.known.clear();
            self.watching = 0;
        }
        self.board = Some(board);
        self.view = view;
        self.following = following;
        moved
    }

    /// Whatever was sent may be lost (the socket fell behind): all again.
    pub fn forget(&mut self) {
        self.known.clear();
        self.watching = 0;
    }

    fn near(&self, e: &Shown) -> bool {
        if Some(e.connection) == self.following || e.pinned {
            return true;
        }
        if e.hidden {
            return false;
        }
        let Some(v) = self.view else { return true };
        let reach = v.grown(0.5);
        e.pos.is_some_and(|p| reach.contains(p)) || e.view.is_some_and(|ev| reach.meets(&ev))
    }

    fn one(&mut self, e: &Shown, delta: bool, out: &mut Vec<Arc<str>>) {
        if e.connection == self.me {
            return;
        }
        if e.hidden {
            if self.known.remove(&e.connection).is_some() {
                out.push(format!("{{\"connection\":\"{}\",\"state\":null}}", e.connection).into());
            }
            return;
        }
        let near = self.near(e);
        match (near, self.known.get(&e.connection).copied()) {
            (true, Some(Known::Full)) => {
                if let Some(d) = e.delta.as_ref().filter(|_| delta) {
                    out.push(d.clone());
                }
            }
            (true, _) => {
                out.push(e.full.clone());
                self.known.insert(e.connection, Known::Full);
            }
            (false, Some(Known::Light)) => {}
            (false, _) => {
                out.push(e.light.clone());
                self.known.insert(e.connection, Known::Light);
            }
        }
    }

    fn frame(board: Uuid, parts: Vec<Arc<str>>, watching: Option<usize>) -> Option<String> {
        if parts.is_empty() && watching.is_none() {
            return None;
        }
        let mut s = String::with_capacity(64 + parts.iter().map(|p| p.len() + 1).sum::<usize>());
        s.push_str("{\"type\":\"presences\",\"board-id\":\"");
        s.push_str(&board.to_string());
        s.push_str("\",\"presences\":[");
        for (i, p) in parts.iter().enumerate() {
            if i > 0 {
                s.push(',');
            }
            s.push_str(p);
        }
        s.push(']');
        if let Some(n) = watching {
            s.push_str(&format!(",\"watching\":{n}"));
        }
        s.push('}');
        Some(s)
    }

    /// The crowd's count, if it changed from what was sent.
    fn watching(&mut self, n: usize) -> Option<usize> {
        (n != self.watching).then(|| {
            self.watching = n;
            n
        })
    }

    /// What this socket sends of a tick's `frame` (none when it isn't on that board).
    /// (Those `gone` — that left, as this socket has heard — are left out.)
    pub fn of_frame(&mut self, frame: &Frame, gone: &std::collections::HashSet<Uuid>) -> Option<String> {
        if self.board != Some(frame.board) {
            return None;
        }
        let mut parts = vec![];
        for c in &frame.gone {
            if self.known.remove(c).is_some() {
                parts.push(format!("{{\"connection\":\"{c}\",\"state\":null}}").into());
            }
        }
        for e in frame.entries.iter().filter(|e| !gone.contains(&e.connection)) {
            self.one(e, true, &mut parts);
        }
        let watching = frame.watching.and_then(|n| self.watching(n));
        Self::frame(frame.board, parts, watching)
    }

    /// What this socket sends of everyone on its board as they are (`shown`):
    /// those newly near in full, those newly out of reach light.
    pub fn of_all(&mut self, (shown, watching): &(Vec<Arc<Shown>>, usize)) -> Option<String> {
        let board = self.board?;
        let mut parts = vec![];
        for e in shown {
            self.one(e, false, &mut parts);
        }
        let watching = self.watching(*watching);
        Self::frame(board, parts, watching)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn st(x: f64, y: f64, name: &str) -> Value {
        json!({ "pos": {"x": x, "y": y}, "name": name, "view": {"x": x - 500.0, "y": y - 300.0, "width": 1000, "height": 600}, "selection": [] })
    }

    fn parsed(frame: Option<String>) -> Vec<Value> {
        frame.map(|f| serde_json::from_str::<Value>(&f).unwrap()["presences"].as_array().unwrap().clone()).unwrap_or_default()
    }

    /// Near: the full state, then only what changed; far: who it is, no
    /// pointer; coming near: the full state; leaving: light again; gone: null.
    #[test]
    fn a_socket_hears_what_is_near_and_what_changed() {
        let (board, me, near, far) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut t = Tables::default();
        let mut seen = Seen::new(me);
        seen.own(board, &st(0.0, 0.0, "Me"));
        t.put(board, vec![], near, near, true, st(100.0, 100.0, "Near"), false);
        t.put(board, vec![], far, far, true, st(9000.0, 9000.0, "Far"), false);
        let (frames, _) = t.tick(0, false);
        let got = parsed(seen.of_frame(&frames[0].0, &Default::default()));
        let by = |c: Uuid| got.iter().find(|e| e["connection"] == c.to_string()).cloned().unwrap();
        assert_eq!(by(near)["full"], true);
        assert_eq!(by(near)["state"]["pos"]["x"], 100.0);
        assert_eq!(by(far)["state"], json!({"name": "Far"}), "far away: only who it is");
        // The near one moves a little: just its pointer (and its view).
        t.put(board, vec![], near, near, true, st(120.0, 100.0, "Near"), false);
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        assert_eq!(got.len(), 1);
        assert!(got[0].get("full").is_none());
        assert_eq!(got[0]["state"]["pos"]["x"], 120.0);
        assert!(got[0]["state"].get("name").is_none(), "unchanged fields stay out");
        // The far one comes near: in full. The near one goes far: light.
        t.put(board, vec![], far, far, true, st(50.0, 50.0, "Far"), false);
        t.put(board, vec![], near, near, true, st(8000.0, 8000.0, "Near"), false);
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        let by = |c: Uuid| got.iter().find(|e| e["connection"] == c.to_string()).cloned().unwrap();
        assert_eq!(by(far)["full"], true);
        assert_eq!(by(near)["state"], json!({"name": "Near"}));
        // Moving to another board: gone from this one.
        t.put(Uuid::new_v4(), vec![], far, far, true, st(0.0, 0.0, "Far"), false);
        let frames = t.tick(0, false).0;
        let here = frames.iter().find(|(f, _)| f.board == board).unwrap();
        assert_eq!(parsed(seen.of_frame(&here.0, &Default::default())), vec![json!({"connection": far.to_string(), "state": null})]);
    }

    /// Someone moving objects, or with some selected, is sent whole wherever
    /// their pointer is: what they do is drawn on the objects.
    #[test]
    fn a_move_or_a_selection_goes_out_whole_far_away_too() {
        let (board, me, mover) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut t = Tables::default();
        let mut seen = Seen::new(me);
        seen.own(board, &st(0.0, 0.0, "Me"));
        let mut far = st(9000.0, 9000.0, "Mover");
        far["moving"] = json!({"ids": ["x"], "delta": {"x": 10, "y": 0}});
        t.put(board, vec![], mover, mover, true, far, false);
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        assert_eq!(got[0]["full"], true);
        assert!(got[0]["state"].get("moving").is_some());
        let mut selecting = st(9000.0, 9000.0, "Mover");
        selecting["selection"] = json!(["x"]);
        t.put(board, vec![], mover, mover, true, selecting, false);
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        assert_eq!(got[0]["state"]["selection"], json!(["x"]), "still whole: only what changed");
    }

    /// In a crowd a watcher with a selection is still not listed: the pin is
    /// for those who are, never a way out of the crowd.
    #[test]
    fn a_selecting_watcher_in_a_crowd_stays_unlisted() {
        let (board, me) = (Uuid::new_v4(), Uuid::new_v4());
        let mut t = Tables::default();
        let mut seen = Seen::new(me);
        seen.own(board, &st(0.0, 0.0, "Me"));
        let watchers: Vec<Uuid> = (0..=CROWD).map(|_| Uuid::new_v4()).collect();
        for w in &watchers {
            let mut s = st(9000.0, 9000.0, "Watcher");
            s["selection"] = json!(["x"]);
            t.put(board, vec![], *w, *w, false, s, false);
        }
        let frame = t.tick(0, false).0.remove(0).0;
        let v: Value = serde_json::from_str(&seen.of_frame(&frame, &Default::default()).unwrap()).unwrap();
        assert_eq!(v["presences"].as_array().unwrap().len(), 0, "no watcher listed");
        assert_eq!(v["watching"], CROWD + 1);
    }

    /// Following someone: their state, wherever they are.
    #[test]
    fn whom_a_socket_follows_is_always_near() {
        let (board, me, other) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut t = Tables::default();
        let mut seen = Seen::new(me);
        let mut mine = st(0.0, 0.0, "Me");
        mine["following"] = json!(other.to_string());
        seen.own(board, &mine);
        t.put(board, vec![], other, other, true, st(9000.0, 9000.0, "Other"), false);
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        assert_eq!(got[0]["full"], true);
    }

    /// In a crowd of watchers, they stay to themselves (only how many they
    /// are goes out, and those listed before leave the list); editors don't.
    #[test]
    fn a_crowd_of_watchers_keeps_to_itself() {
        let (board, me, editor) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
        let mut t = Tables::default();
        let mut seen = Seen::new(me);
        seen.own(board, &st(0.0, 0.0, "Me"));
        t.put(board, vec![], editor, editor, true, st(10.0, 10.0, "Editor"), false);
        let watchers: Vec<Uuid> = (0..=CROWD).map(|_| Uuid::new_v4()).collect();
        // A few first: listed.
        for w in &watchers[..3] {
            t.put(board, vec![], *w, *w, false, st(10.0, 10.0, "Watcher"), false);
        }
        let got = parsed(seen.of_frame(&t.tick(0, false).0[0].0, &Default::default()));
        assert_eq!(got.len(), 4);
        // Then a crowd: the editor stays, the watchers listed leave the list, the count comes.
        for w in &watchers[3..] {
            t.put(board, vec![], *w, *w, false, st(10.0, 10.0, "Watcher"), false);
        }
        t.put(board, vec![], editor, editor, true, st(20.0, 10.0, "Editor"), false);
        let frame = t.tick(0, false).0.remove(0).0;
        let text = seen.of_frame(&frame, &Default::default()).unwrap();
        let v: Value = serde_json::from_str(&text).unwrap();
        assert_eq!(v["watching"], CROWD + 1);
        let got = v["presences"].as_array().unwrap();
        let by = |c: Uuid| got.iter().find(|e| e["connection"] == c.to_string()).cloned();
        assert_eq!(by(editor).unwrap()["state"]["pos"]["x"], 20.0);
        assert_eq!(by(watchers[0]).unwrap()["state"], Value::Null, "out of the list");
        assert!(by(watchers[CROWD]).is_none(), "never listed");
        assert_eq!(got.len(), 4);
        // Watchers moving: nothing goes out.
        t.put(board, vec![], watchers[5], watchers[5], false, st(99.0, 10.0, "Watcher"), false);
        assert!(t.tick(0, false).0.is_empty());
        // A socket that comes: the editor, and the count.
        let mut late = Seen::new(Uuid::new_v4());
        late.own(board, &st(0.0, 0.0, "Late"));
        let v: Value = serde_json::from_str(&late.of_all(&t.shown(board, 0)).unwrap()).unwrap();
        assert_eq!((v["presences"].as_array().unwrap().len(), v["watching"].as_u64()), (1, Some(CROWD as u64 + 1)));
    }
}

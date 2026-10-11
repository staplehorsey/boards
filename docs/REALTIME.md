# Other people, in real time

How other people's activity looks and feels on a board: their cursors, the
objects they move, what they select, the view of someone followed (or
presenting), and how a change made elsewhere lands here. For every role: a
member, a guest a board is shared with, an anonymous visitor through a public
link.

- [What is established](#what-is-established): the techniques, with sources.
- [The original](#the-original): what the bundle (`dist/s/app/main.*.js`) does.
- [Ours, before](#ours-before): what we did, measured.
- [Ours, now](#ours-now): the design, and where it lives.
- [Measured](#measured): `parity/perf/realtime.mjs`, before and after, per role
  and link; the load test.

## What is established

**Render a little in the past, between samples (a jitter buffer).** Updates
arrive unevenly: the sender throttles, servers batch, networks jitter. Drawing
each update as it arrives makes a remote cursor jump at the update rate and
freeze between updates. Games solved this decades ago by drawing remote
entities slightly in the past and interpolating between the two samples around
that time: Source's default interpolation delay is 100 ms at 20 snapshots a
second, enough to survive a lost snapshot
([Valve, *Source Multiplayer Networking*](https://developer.valvesoftware.com/wiki/Source_Multiplayer_Networking));
Glenn Fiedler sizes the buffer so that two packets in a row can be lost, plus
a frame or two for jitter
([*Snapshot Interpolation*](https://gafferongames.com/post/snapshot_interpolation/));
see also [Gambetta, *Entity Interpolation*](https://gabrielgambetta.com/entity-interpolation.html).
The buffer trades latency for smoothness; it should follow the measured jitter
rather than be fixed
([Unity Netcode, interpolation](https://docs.unity3d.com/Packages/com.unity.netcode@1.5/manual/interpolation.html)).

**Splines, not straight lines or CSS transitions.** tldraw's
[perfect-cursors](https://github.com/steveruizok/perfect-cursors) animates a
cursor updated every 50–80 ms along a spline through the received points; its
README shows why the alternatives fail: drawn directly the cursor jumps; with
a CSS transition, updates that don't come on an exact interval leave some
animations unfinished and others pausing between points. We use a cubic
Hermite spline with Catmull-Rom tangents over the samples' own timestamps.

**Dead reckoning when a sample is late, and correcting without a snap.** When
the buffer runs dry, carry the last velocity on for a short while (Source:
`cl_extrapolate`, linear, up to 250 ms), then stop. When the real sample
arrives, the error between the prediction and the truth should be blended
out over a few frames rather than drawn at once (the "error offset" or
"visual smoothing" of game networking: keep the simulated position exact and
fade an offset added only to what is drawn).

**Send rates.** Liveblocks throttles a client's messages to one every 100 ms
by default, settable down to 16 ms, and its cursor tutorial sets 16 for smooth
cursors ([Liveblocks client](https://liveblocks.io/docs/api-reference/liveblocks-client),
[live cursors](https://liveblocks.io/docs/tutorial/react/getting-started/live-cursors)).
Excalidraw sends cursors every 33 ms (`CURSOR_SYNC_TIMEOUT = 33 // ~30fps`,
[excalidraw-app/app_constants.ts](https://github.com/excalidraw/excalidraw/blob/master/excalidraw-app/app_constants.ts)).
tldraw's sync client pushes at 30 fps in a collaborative session and 1 fps
alone (`COLLABORATIVE_MODE_FPS`, `SOLO_MODE_FPS`, and presence as a diff of
the last pushed record, `getPresenceOp`, in
[TLSyncClient.ts](https://github.com/tldraw/tldraw/blob/main/packages/sync-core/src/lib/TLSyncClient.ts)).
Figma keeps cursors and selections as ephemeral state relayed by its
multiplayer servers over WebSockets, apart from the document
([*How Figma's multiplayer technology works*](https://www.figma.com/blog/how-figmas-multiplayer-technology-works/)).
The original here adapts: 60, 30, 20, 10 or 5 a second by how many are on the
file (below). Whatever the rate, a throttle should be leading and trailing
(send the first change at once, the rest when the interval is up, from when
the last one went), and coalesce what changed in between into one message.

**Deltas.** Send what changed, not the whole state each time (tldraw's
presence diffs; our server already sent deltas to clients; the client now
sends them too).

**Local-first, optimistic, reconciled.** The local edit is applied at once;
the server orders writes and returns its merge; where it differs (a
conflict, a re-keyed order), the client takes the server's version. Figma's
document sync is a server-ordered, last-writer-wins per property model
inspired by CRDTs, with fractional indices for order
([*Realtime editing of ordered sequences*](https://www.figma.com/blog/realtime-editing-of-ordered-sequences/)).
Ours is the same shape: per-key diffs of an item's data merged on the server
(`items.sync.diff`, `server/src/diff.rs`), vector order keys
(`uni.core.vindex`) and fractional node keys in docs (`uni.core.str-index`,
docs/EDITOR-MODEL.md); a collision is resolved on arrival and written back
(docs/COLLAB-AUDIT.md). Visually, an object the merge puts somewhere else
should travel there, not jump.

**Batching on the server; binary or JSON.** A relay that forwards every
pointer move to every listener costs N² messages; servers batch per room per
tick (ours: 50 ms, docs/SERVER.md and perf/README.md fix D) and drop
intermediate states. A tick adds latency (half a tick on average) and
unevenness, so small rooms can afford to forward at once. The original's
messages are binary (a 1-byte type and two 4-byte numbers for a pointer: 9
bytes); ours are JSON (~60 bytes for a pointer delta). Binary would save
bytes, not smoothness; at our rates (below) JSON presence is ~1–2 KB/s per
watcher, so it stays JSON.

## The original

From `dist/s/app/main.46CA542C4A9D85BA00107A1EBC1590C7.js`:

- **Sending** (`QG` → `Qjc`, main.js:207271): each realtime message has a
  numeric type and a binary layout (`cMb`, main.js:434121): 1 pointer
  (`update-pointer-pos`: type, x, y as 4-byte numbers), 2 pointer gone, 17/18/19
  a move's start (ids), update (dx, dy) and end, 20/21 a selection rect, 15
  the viewport (x, y, width, height), 26 the edited object, 23/24 a clock
  sync (`time-syn`, `time-ack`). Types 18, 22, 15, 7, 1, 5 (`Ujc`) are
  throttled per type, leading and trailing (`ujc` schedules the trailing send
  at last-sent + interval), at a rate by how many are on the file (`jjc`):
  more than 100: 5/s, 50+: 10/s, 20+: 20/s, more than 5: 30/s, else 60/s.
  Nothing goes out when alone (`1 < jjc`). The messages from the move's
  events (`MWc`, `OWc`, `PWc`) and the pointer (`TWc`, from `Ibh` on every
  render of the board).
- **Drawing** (`Mbh`, main.js:318735): a cursor is an SVG at the last
  position heard, with no interpolation; its only transition is the opacity
  (`.us-00b17610{transition:opacity .2s}`, fading when the pointer leaves).
  Others' moves are registered among the moves (`i5c`, `j5c`) and drawn by
  delta per message. So the original was as jumpy as its message rate: smooth
  enough at 60/s on a small file over a fast link, and visibly stepping at
  20/s or under jitter.

## Ours, before

Measured with `parity/perf/realtime.mjs` (below); code as of 2f8ef14.

- **Sending** (`items.realtime.state/send-presence!`): the whole state (pos,
  selection, name, view, :moving…, ~230 bytes of JSON) on every change, with a
  trailing-only throttle: a timer of 50 ms (250 for those who can't edit)
  armed by the change *after* a send. Measured: 13–15 sends a second while the
  pointer moved at 60 events a second (the editor's out: 8.4 frames/s
  overall, ~2 KB/s).
- **Server**: per room, every 50 ms (`PRESENCE_TICK`), each changed
  connection's latest state, made into whole/light/delta entries once and sent
  to each socket by what is near its view (`presence.rs`); viewers every 1st,
  2nd or 4th tick by how many they are (`viewer_ticks`). Members, guests and
  visitors go through the same path (`ws.rs`; the role only picks the channel
  and the crowd rule): they got the same quality, i.e. the same jumps.
- **Drawing cursors** (`board.multiplayer.views/cursor`): the SVG's `x`/`y`
  set per message with a CSS transition of 50 ms (`x .05s linear`): with
  updates every 70–130 ms, the cursor moved for 50 ms, then stood still.
  Measured: the drawn position changed on 9–12 frames a second, and stood
  still on 73–81% of the frames in which the true pointer moved.
- **Others' moves** (`board.multiplayer.moves`): the objects put at each
  message's delta (5–8 changes a second, 80–86% frozen frames). When the move
  ended, the objects went back to where they were saved, then jumped to where
  they were dropped when the items came: a visible snap back of ~120 px
  (267 px at 300 ms), 2–5 jumps after each drop.
- **Following**: the view jumped to each view heard.

## Ours, now

### Sending (`items.realtime.state`)

- A leading and trailing throttle, as the original's: the first change goes
  at once, later ones at last-sent + interval; what changed in between goes as
  one message. The rate by how many are on the board, as the original's:
  60 a second with up to 5 others, 30 up to 15 (in such a small room the
  server forwards each message as it comes, below), 20 beyond (the server's
  tick), 10 with 50+, 5 with 100+; 4 for someone who can't edit in a crowd of
  watchers (nobody sees their pointer; their view decides what they hear).
  The others' buffer is at least the time between messages, so the rate is
  what most of the delay in a small room comes from.
  Nothing goes out while nothing changes. Guests and visitors who can see
  others now send at the same rate as members (they sent 4 a second).
- What changed only: `{"type":"presence","delta":{"pos":{…},"t":…}}` (~60
  bytes) after the whole state once per board and socket; `t` is the send
  time on the sender's clock.

### Server (`ws.rs`, `hub.rs`, `presence.rs`)

- `ws.rs` keeps each socket's whole presence and merges deltas into it
  (`merge_presence`); the rest is unchanged: the hub still gets whole states.
- `hub.rs`: in a room with at most 16 listening (`SMALL_ROOM`), presence goes
  out as it comes (the tick task is woken) rather than on the next tick. Larger
  rooms tick as before, so the load test's rooms behave as before. The
  constant's comment gives the trade-off: per message, n listening each
  sending m a second cost n·m frames a second to each.
- `presence.rs`: someone moving, resizing or drawing a stroke is sent to
  everyone on the board, wherever their pointer is.
- `presence.rs`: a delta entry leaves out the user id (the client has it from
  the whole entry first sent).

### Playback (`board.multiplayer.smooth`)

Per connection, a clock: `off` = the least of (arrival − `t`) over the last 60
samples (the clock difference plus the quickest trip), the median time between
samples while moving (`gap`), and `delay` = gap + the 90th percentile of how
late samples came beyond `off` + a frame, within 30–400 ms.

The arrival is the network's, not this client's: a message waits for the main
thread, and a watcher busy drawing (most often the very motion it plays back)
handles it late. Taken at handling, that wait looked like network jitter, the
buffer grew to cover it and everything was drawn later (in round 1, remote
drags were 195–355 ms behind on a fast link). JavaScript has no receipt time
for a WebSocket message (`MessageEvent.timeStamp` is when it is dispatched,
measured equal to the handling time), so: while frames run, a message handled
more than a frame after the main thread was last free (a frame began, a
message was handled) came while it was busy, and its arrival is taken as then
(or its quickest trip, if later). Sizing the buffer from that, and not from
the wait, costs nothing: the next frame, as late as the message, is drawn
after it is handled anyway.

Presence is also applied off the render path: a message's motion goes into
its tracks as it comes; who is there, what they select and so on is queued
and applied once a frame by the frame loop (one event for all the messages of
a frame), not as an event per message. A sample is
due at `t + off + delay` local time. Tracks per connection: `:pos` (the pointer),
`:move` (the delta of the objects it drags), `:view` (for following).

What is drawn is each track's path at the connection's **playhead**, a sender
time with physics of its own rather than a formula of the clock:

- it runs at the local clock's pace, steered towards its due time: pace = 1 +
  (how far behind) / 200 ms, within 0.25–1.75. A change of `off` or `delay`
  bends the pace for a moment; it never moves what is drawn;
- it never runs past the newest sample. When the next is late it slows into
  the last one (exponentially, 12 ms) and waits there, then catches up once
  it comes. Nothing is guessed: nothing is drawn where the sender never was;
- a wait that ends in a sample after a silence (the sender was still: no
  sample for 60 ms or three sample-times) is not owed: the playhead moves on
  to where the new motion starts instead of playing the pause back. Further
  than 250 ms behind (a hidden tab), it jumps to its time.

Between samples, the path is a monotone cubic Hermite spline (Fritsch–Butland
tangents; zero at a turn, one-sided at the ends): curves stay curves, and
between two samples each coordinate stays between theirs, so a stop or a
corner is never rounded outward. A sample that changes the curve under the
playhead (its tangent there) is kept as an offset that fades over 40 ms; only
a jump over 1,200 board units, or a pointer that left the board coming back,
is drawn as one. Frames run (`requestAnimationFrame`) only while something
still moves; an idle board draws nothing.

Until round 3, past the last sample the last velocity was carried on (dead
reckoning, 60 ms) and eased back once the next was overdue, and the spline
had Catmull-Rom tangents. A hand moves in strokes that stop, and a sender
sends nothing once still, so every stop was drawn past where it stopped and
then pulled back, and a corner overshot outward. People saw a rubber band
(round 3, below).

### Drawing (`board.multiplayer.views`, `board.multiplayer.moves`)

- Cursors and selection rects are placed every frame on their elements (no
  render per frame). The cursor keeps the original's fade.
- Others' moves: every frame the objects are drawn at the move's played-back
  delta (the move outlines follow the drawn objects).
- **The drop.** When a move ends the objects stay where they are drawn while
  the end plays out, then wait for the move's result; when the items come (they
  may come before the end of the move or after it), they ease into where the
  result has them (180 ms, ease-out); without a result within 4 s, back to where
  they are saved, eased the same way. A click (a move of nothing) is over at once.
- **Remote changes and conflicts.** An object only moved by an incoming change
  (someone else's move whose presence wasn't seen, an undo elsewhere, or our
  own write the server merged differently) eases from where it was drawn into
  place (`settle-changes`), unless something here is moving it, it is being
  edited, or the jump is too far to be a move.
- **Following** (and anyone presenting while others follow): the view goes
  where the followed view is drawn, every frame; following stops when this
  view is moved by hand (compared with the view as it is now, not as last
  rendered).

### Beyond the original: resizes and strokes as they go

The original shares only moves live. Here:

- **Resizes.** The resizer's presence has `:resizing` (the selection's rect as
  the resize began and as it is, the handle's sides, whether the aspect is
  locked) as it goes (`board.resize.state/resize-to`). The others play the
  rect back like a move (a `:resize` track) and every frame draw each resized
  object into their render copy as a resize here would resize it, from where it
  was when the resize began (`board.resize.state/resized`, the pure part of
  `resize-object`: the type's `on-resize`, the content minimum, the render).
  The resize also writes as it goes; until it ends, plays out and its result is
  saved, the writes are drawn over. Measured (remote-moves): 86–99 sizes drawn
  over a 1 s resize, against 15 before (each write).
- **Freehand strokes.** The drawer's presence has `:stroke` (its id, kind,
  color, deco, and its last 16 points with the index of the first; the
  messages overlap, so one merged with the next loses no point, and each
  stays ~200 bytes). The others keep each stroke whole, time every point
  between the messages that brought it, and draw it in the cursor layer as the
  drawer's own preview (`board.freehand.model/preview-object-data`) up to
  where the drawer's pointer is drawn, so the line grows with the cursor; once
  the stroke is saved (an object with its id), the preview goes
  (`board.multiplayer.strokes`).
- **Rotations** are quarter turns (`board.object.state.rotate`), not a
  gesture: they arrive with the items.
- **Typing** is not shared through presence: the text is written every 100 ms
  while typing (`flush!`) and drawn as it comes; presence would bring it at most
  ~50 ms sooner (one 60/s message instead of the next write) for a second copy
  of the text in every message, to every listener. Not worth it.

## Measured

`node parity/perf/realtime.mjs --profiles lan,50,150,300` against a server
(BOARDS_URL): an editor (Alice) moves its pointer along a Lissajous curve for
6 s, then drags a note for 4.5 s; a member (Bob), a guest the board is shared
with (Gus) and a visitor through the public link, each in its own Chrome, record
every frame where they draw Alice's cursor and the note. Each client's socket
goes through its own TCP proxy: `50` is 50 ms round trip ± 15 ms jitter;
`150`: 150 ± 40, and a 150 ms stall every 3 s; `300`: 300 ± 80, and a 300 ms
stall every 2 s (Chrome's CDP network emulation has a fixed latency but
neither jitter nor stalls). What each column means is in the script's header.
Development build, four Chromes with software rendering on a shared, busy
4-core machine: frame times are worse than on a real machine, for both the
editor and the watchers. With all three watchers at once the machine is
saturated (four Chromes drawing 60 frames a second in software), and the
watchers' own frames, not the network or the design, set how late they draw;
`--roles member` (one at a time) measures each role on a machine with room.

What the columns mean:

Lag: how far behind the true path the drawn one is (best fit). Error: mean and
95th percentile distance from the true path at that lag, in board px. Upd/s:
frames a second in which the drawn position changed. Frozen: frames in which
the true path moved and the drawing didn't. Jumps: frames in which the drawing
moved more than 3× the fastest the true path went then (and over 24 px). Jerk:
RMS of the second difference per frame, px/frame² (the true path's own, as the
editor samples it, is ~6–35). Drop: jumps after the mouse-up, and how far from
where the note lands it was drawn once the playback reached the drop (the
original and our old client put it back where it started first).

### Now, one watcher at a time: the original's client (2f8ef14) → this one

`--roles member`, `--roles guest`, `--roles visitor` in turn, each over the four
links, against the old server and client and then this one.

| link | role | cursor lag ms | cursor err p95 px | cursor frozen | cursor jumps | cursor jerk | drag lag ms | drag err p95 px | drag upd/s | drag frozen | drag jumps | drag jerk | drop: jumps, off by px |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| lan | member | 65 → 30 | 32.4 → 10.9 | 75.2% → 0% | 50 → 0 | 29 → 3.2 | 65 → 75 | 29 → 22.8 | 14.2 → 47.2 | 76.1% → 0.5% | 25 → 0 | 28.5 → 9.6 | 2, 0 → 0, 0.8 |
| lan | guest | 75 → 40 | 31 → 14.2 | 74.8% → 0% | 14 → 0 | 29.1 → 5.6 | 55 → 55 | 29.9 → 19.4 | 14.4 → 54.5 | 76% → 0.9% | 23 → 0 | 30.8 → 8.1 | 3, 0 → 0, 17 |
| lan | visitor | 60 → 40 | 31 → 17 | 75.2% → 0% | 53 → 0 | 29.1 → 7.8 | 55 → 50 | 36 → 18.1 | 14.2 → 53.4 | 75.5% → 0.5% | 20 → 0 | 29 → 9.1 | 2, 0 → 0, 0.2 |
| 50 | member | 130 → 105 | 32.6 → 13.8 | 75% → 0% | 53 → 0 | 29.1 → 5.1 | 130 → 130 | 33.4 → 18.1 | 14.2 → 47.9 | 74.8% → 1% | 19 → 0 | 27.6 → 8.5 | 3, 0 → 0, 0.2 |
| 50 | guest | 130 → 115 | 31.2 → 11.7 | 75% → 0% | 52 → 0 | 29.1 → 6.3 | 125 → 135 | 32.2 → 21.9 | 14.2 → 47 | 76.4% → 0.5% | 26 → 1 | 26.3 → 12.6 | 2, 122 → 0, 0.1 |
| 50 | visitor | 130 → 105 | 31.9 → 15.2 | 74.9% → 0% | 47 → 0 | 29 → 6.4 | 130 → 135 | 41.7 → 25.8 | 13.2 → 47.4 | 75.8% → 0.6% | 19 → 0 | 27.3 → 9.1 | 2, 0 → 0, 0 |
| 150 | member | 265 → 250 | 45 → 13.6 | 77.1% → 0% | 44 → 0 | 30.9 → 8.2 | 260 → 285 | 36.5 → 17.6 | 11.9 → 40.2 | 78% → 1.2% | 22 → 0 | 27.9 → 9.6 | 5, 0 → 0, 0 |
| 150 | guest | 260 → 250 | 42.9 → 12.6 | 76.5% → 0% | 51 → 0 | 30.5 → 8.7 | 265 → 260 | 37.9 → 20 | 12.7 → 49 | 77.5% → 0.5% | 24 → 0 | 25.7 → 8.5 | 3, 0 → 0, 17 |
| 150 | visitor | 250 → 245 | 38.3 → 15.9 | 77.2% → 0% | 29 → 0 | 30.3 → 7 | 255 → 255 | 36 → 20 | 13.2 → 50.9 | 76.6% → 1% | 17 → 0 | 24.5 → 9 | 4, 0 → 0, 16.9 |
| 300 | member | 450 → 475 | 57.4 → 20.6 | 80.8% → 0% | 53 → 0 | 34.1 → 6.9 | 460 → 495 | 51.2 → 29.4 | 10.6 → 43.3 | 81.2% → 1.1% | 27 → 1 | 26.9 → 8.3 | 4, 0 → 0, 0.3 |
| 300 | guest | 450 → 470 | 58.3 → 28.3 | 80.3% → 0% | 48 → 0 | 33.1 → 7.3 | 460 → 475 | 48.9 → 23.6 | 10.6 → 50.6 | 79.5% → 0.9% | 23 → 0 | 25.4 → 6.6 | 3, 0 → 0, 0 |
| 300 | visitor | 450 → 460 | 59.6 → 23.5 | 79.6% → 0% | 51 → 0 | 32.3 → 6.2 | 455 → 510 | 53.9 → 44.6 | 10.4 → 46 | 81.1% → 0% | 17 → 0 | 27.8 → 8.2 | 3, 122 → 0, 0 |

The cursor: 30–40 ms behind on a LAN (was 60–75), as far behind as the link on
the others, never frozen, never jumping (was 75–81% of frames frozen, 14–53
jumps in 6 s), 3–8× smoother. A dragged object: as far behind as before (50–75 ms
on a LAN, 130–135 at 50 ms: the link and one message interval), but drawn on
40–55 frames a second instead of 10–14 (frozen on about 1% of frames, was
75–81%), with no jump and no snap back at the drop.
The buffer the watchers came to while the drag went on: 49–73 ms on a LAN (the
time between messages, 18–19 ms, plus their lateness), 60–88 at 50 ms, 78–95 at
150, 115–123 at 300. Bytes: the editor sends 3.3–3.6 KB/s while moving (37
messages a second; was 2.6–2.7 KB/s at 10–11), a watcher hears 5.6–8.2 KB/s
from one person moving (was ~2.2).

Frame strips (what a watcher drew each frame against the true path, before and
after) are in the lane's scratchpad: `polish/u11/strip-b1s-r2s-50-Bob.png`,
`strip-b1s-r2s-lan-Visitor.png`.

### Round 1, three watchers at once: the original's client → round 1

| link | role | cursor lag ms | cursor err px (p95) | cursor upd/s | cursor frozen | cursor jumps | cursor jerk | drag lag | drag upd/s | drag frozen | drag jumps | drag jerk | drop: jumps, off by px |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| lan | member | 80 → 95 | 12.5/37.8 → 7.3/19.8 | 11.5 → 48 | 75.2 → 0% | 22 → 0 | 31.6 → 7.6 | 135 → 275 | 7.5 → 32.7 | 81.6 → 0% | 12 → 5 | 42.2 → 16.6 | 3, 122 → 0, 0.2 |
| lan | guest | 80 → 95 | 13.3/40.8 → 6.3/21.5 | 11.4 → 47.8 | 73.4 → 0% | 16 → 1 | 32.8 → 8.6 | 150 → 195 | 6.5 → 23.5 | 82.5 → 0% | 11 → 2 | 51.3 → 33.3 | 2, 122 → 0, 46.9 |
| lan | visitor | 80 → 110 | 12.4/39.7 → 10/31.4 | 11.6 → 44.9 | 74.6 → 0% | 14 → 0 | 32.2 → 10.2 | 130 → 210 | 7.6 → 30 | 78.5 → 0% | 12 → 2 | 44.5 → 24.5 | 2, 122 → 0, 0.3 |
| 50 | member | 165 → 160 | 17.1/53.9 → 6.2/21.2 | 10.7 → 51.1 | 74.5 → 0% | 19 → 0 | 34.4 → 6.6 | 250 → 255 | 6.4 → 38.9 | 83.2 → 0% | 13 → 0 | 43.3 → 17.9 | 3, 118 → 0, 26.8 |
| 50 | guest | 160 → 170 | 15.8/56.7 → 7/23.2 | 10.7 → 47.3 | 74.7 → 0% | 17 → 1 | 35.2 → 11.1 | 235 → 355 | 6.8 → 35.6 | 82.3 → 0% | 10 → 1 | 40.7 → 17.9 | 2, 118 → 0, 26.8 |
| 50 | visitor | 155 → 165 | 16/59.8 → 7/22.2 | 10.8 → 47 | 73 → 0% | 12 → 0 | 35.2 → 9.5 | 260 → 290 | 5.4 → 35.5 | 81.1 → 0% | 9 → 2 | 48.4 → 22.3 | 3, 118 → 0, 26.8 |
| 150 | member | 300 → 305 | 26.7/112.5 → 6.8/20.5 | 8.6 → 50.3 | 76.8 → 0% | 15 → 0 | 43.1 → 7.6 | 325 → 450 | 7 → 32.7 | 84.8 → 0% | 15 → 0 | 40.2 → 18.5 | 3, 122 → 0, 0 |
| 150 | guest | 295 → 310 | 24.7/98.8 → 9/25.8 | 8.9 → 43.4 | 75.6 → 0% | 13 → 0 | 41.3 → 10.5 | 325 → 430 | 7.4 → 28.6 | 82.1 → 0% | 11 → 0 | 38.2 → 22.3 | 3, 122 → 0, 0 |
| 150 | visitor | 295 → 310 | 22.6/78.3 → 7.8/23.5 | 8.8 → 45.5 | 78.3 → 0% | 11 → 0 | 43.1 → 10.1 | 325 → 470 | 7.7 → 29.5 | 81.3 → 0% | 13 → 2 | 37.9 → 23.6 | 4, 122 → 0, 0 |
| 300 | member | 500 → 500 | 25.5/85.6 → 11.7/34.5 | 8.3 → 52.7 | 80.6 → 0% | 24 → 1 | 43.4 → 4.6 | 570 → 560 | 5.5 → 34.2 | 80.2 → 1.4% | 10 → 0 | 42.9 → 8.6 | 4, 118 → 0, 16.6 |
| 300 | guest | 495 → 495 | 26.8/90.8 → 11.7/31.9 | 8 → 51.5 | 80.4 → 0% | 19 → 0 | 44.3 → 5.9 | 560 → 590 | 6.1 → 34.2 | 85.9 → 0% | 13 → 0 | 39 → 10.5 | 2, 118 → 0, 17 |
| 300 | visitor | 490 → 505 | 25.6/94 → 7.3/19.8 | 8.2 → 52.1 | 81.5 → 0% | 21 → 0 | 40.6 → 4 | 540 → 590 | 6.5 → 36.1 | 81.7 → 0% | 15 → 0 | 41.3 → 10.1 | 3, 118 → 0, 16.6 |

Bytes (the editor's socket out, a watcher's in, averaged over both phases with
the pauses): before 1.9–2.1 KB/s out at 8–9 messages a second (whole states,
and a trailing throttle that came to 13–15 a second while moving), 1.9–2.3 KB/s
in at 7–8 frames a second; after 1.3–1.5 KB/s out at 12–13 messages a second
(deltas, 20 a second while moving), 2.6–2.8 KB/s in at 11–12 frames a second
(the server's frames are per message now, not per tick, in a room this small;
each is smaller: 230 bytes, was 270). The editor's own frames: p95 25–32 ms
after, 32–53 ms before (noise of the machine; nothing on the editor's side
draws more).

Round 1 drew dragged objects later than the original's client on a fast link
(195–355 ms behind on lan and 50 ms, was 130–260): the buffer grew with how
late messages were *handled* by a watcher busy drawing, and messages came only
20 a second. Round 2 sizes the buffer from the network (above) and sends up to
60 a second in a small room; three watchers at once, now: cursor 75–115 ms
behind on lan, 140–155 at 50 ms, drag 180–240 on both (the saturated machine's
frames: watchers drew 20–37 frames a second of the drag); one at a time, the
table above.

The frames of a watcher, as dots against the true path (line), before and after,
are in the lane's scratchpad (`polish/u11/strip-150-Bob.png`,
`strip-lan-Visitor.png`, `strip-300-Gus.png`).

### The load test

`perf/load.mjs --editors 50 --viewers 2000 --rooms 1 --mode link --duration 30`
against release builds of 2f8ef14 and of this change (with `--presence-delta 1`,
presence as the client now sends it), interleaved, two runs each, load average
8.8–10 (results in `perf/results/u11-*.json`):

| | before | after |
|---|---|---|
| server CPU (100 = a core) | 114–120 | 102–111 |
| bytes to the clients | 352–354 MB/s | 336–338 MB/s |
| presence up from the editors | 274–281 KB/s | 215 KB/s |
| items → editors p50 / p99 | 127–151 / 370–455 ms | 142–167 / 404–508 ms |
| items → viewers p50 / p99 | 110–131 / 303–385 ms | 124–145 / 341–421 ms |
| presence → editors p50 / p99 | 65–77 / 243–335 ms | 67–71 / 280–341 ms |
| writes acknowledged, diverged, lost | all, 0, 0 | all, 0, 0 |

The latencies move within the runs' own spread on this machine; the room is
far over `SMALL_ROOM`, so it ticks as before.

## Round 3: no rubber band

People watching a drag said it looked elastic: it overshot nearly every time,
as if moved on a rubber band. The measurements so far drove smooth loops that
never stop, so they could not see it. `parity/perf/realtime.mjs --motion
strokes` (now its default) moves the mouse as a hand does, in strokes:
reaches with the minimum-jerk profile of human pointing (Flash & Hogan), pauses
of 120–500 ms, and flicks that stop dead. Two measures were added: **off**,
how far the drawn position strays off the path the true one took (within
±400 ms; p95/max), and **back**, frames that move back against the path's
direction. Unit tests in `smooth_test.cljs` (stop, slow stop, pause, stall,
corner, resume after a pause) failed before and pass now.

Strokes, a watcher through the board's public link and a member, before → after
(`parity/perf/realtime.mjs --profiles lan,50,150 --roles member,visitor`):

| link | role | cursor off p95/max px | cursor err mean/p95 | cursor back | drag off p95/max px | drag err p95 | drag back | drop settle ms |
|---|---|---|---|---|---|---|---|---|
| lan | member | 11.2/96.4 → 0.7/3.7 | 4.5/17.3 → 2.2/8.1 | 2 → 0 | 29.8/71.5 → 2/8.4 | 47.6 → 20.7 | 6 → 3 | 234 → 0 |
| lan | visitor | 13.1/96.3 → 0.8/3.7 | 5.3/18.5 → 2.3/8.8 | 2 → 0 | 28.2/71.2 → 3/8.1 | 42.6 → 14.6 | 7 → 0 | 309 → 0 |
| 50 | member | 14.7/41.4 → 0.7/3.5 | 4/16.6 → 2.2/9.2 | 2 → 0 | 44.5/71.5 → 2.4/10.5 | 45.8 → 18.6 | 5 → 3 | 265 → 0 |
| 50 | visitor | 14.7/41.3 → 0.8/3.2 | 4.3/17.5 → 2.2/8.7 | 1 → 0 | 42.3/81.6 → 2.6/11.8 | 48.8 → 12.6 | 9 → 3 | 280 → 0 |
| 150 | member | 12.6/47.6 → 0.8/3 | 4.5/17.9 → 2.8/9.8 | 2 → 0 | 28.8/50 → 1.6/9.3 | 36.9 → 20 | 6 → 2 | 300 → 41 |
| 150 | visitor | 12.3/45.1 → 0.8/1.2 | 5.1/20.9 → 2.7/9.3 | 1 → 1 | 22.4/31.6 → 2.6/8 | 115.8 → 18.1 | 5 → 2 | 447 → 154 |

The lag is the same (the buffer is). On the smooth loops (`--motion sine`) it is
as good or better on a LAN (cursor off max 26.6 → 0.8, err p95 13.2 → 6.2); on
the 150 ms link with its bursts, a burst is now drawn as a brief wait and a
catch-up (cursor jerk 6.2 → 8–9) where it was a guess and a spring back. The
drag's "stall" share reads higher with strokes (4–9%, was 1–2%), but that
count compares with the editor's own record of the note, which moves in steps
(12 px in a frame, then none); before, the drawn note never stood still
because it was overshooting and coming back.

## Round 4: recorded human motion

A trackpad user still saw the cursor overshoot "in the direction of the motion" whenever
they jumped it to a new object. To measure against how people really move, not against
motion we made up, there is now a replay benchmark on open recorded data:

- [SapiMouse](https://www.ms.sapientia.ro/~manyi/sapimouse/sapimouse.html): 120 people in
  a browser (millisecond timestamps, mostly mice, some touchpads), 245 sessions, 486,215 moves;
- the [Balabit Mouse Dynamics Challenge](https://github.com/balabit/Mouse-Dynamics-Challenge):
  10 people over remote desktop.

Neither is in the repository: download them, then

```sh
npx shadow-cljs compile motion-bench
node target/bench/motion.cjs path/to/sapimouse [--links lan,50,150] [--limit N] [--verbose 1]
```

`src/test/bench/motion.cljs` sends each recorded trace as the app does (the throttle,
stamped when sent), over each link of `parity/perf/realtime.mjs`, plays it back through
`board.multiplayer.smooth` a frame at a time, and scores it. **Overshoot** is how far the
drawn pointer goes past a stop (still for 100 ms after a move of 40 px or more), along the
way it came, while the hand rests there, beyond the furthest the hand itself went in the
100 ms before (people overshoot and correct too; that is not the playback's).
`parity/perf/realtime.mjs --trace file` replays a recorded trace through the whole app
instead: the editor's mouse follows it, and watchers record what they draw.

| playback | data | stops | overshot > 2 px | overshoot p95 / max (median trace) |
|---|---|---|---|---|
| round 2 (dead reckoning) | SapiMouse, 40 sessions, LAN | 1,161 | 64.2% | 45.2 / 114.2 px |
| round 2 | same, 150 ms link | 1,161 | 53.3% | 42.8 / 86.3 px |
| round 3 (now) | SapiMouse, all 245, LAN / 50 / 150 | 7,286 | 0% | 0 / 0 px |
| round 3 | Balabit, 40 sessions, LAN / 150 | 2,271 | 0.4% / 0.2% | 0 / 0.3 px |

End to end, replaying a SapiMouse session through the app, the watchers' cursors did
not overshoot either. What was seen is the round 2 playback; round 3 (e410ee1) no longer
does it.

Tried and not kept: stamping the pointer with when it was sampled rather than when its
message is sent. Offline it cut the error at the drawn time five-fold (p95 9.5 → 1.6 px),
but in the app it made remote drags worse (A/B on the same trace: mean error 2.2–2.8 →
4.7–7.7 px, three to ten times as many frames going back). The pointer and the move it
drives share one clock, and their samples come from different handlers at different
moments, so stamping one of them differently puts them out of step.

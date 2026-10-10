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
  one message. 20 a second (the server's tick) with up to 50 people on the
  board, 10 with 50+, 5 with 100+; 4 for someone who can't edit in a crowd of
  watchers (nobody sees their pointer; their view decides what they hear).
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
  rooms tick as before, so the load test's rooms behave as before.
- `presence.rs`: a delta entry leaves out the user id (the client has it from
  the whole entry first sent).

### Playback (`board.multiplayer.smooth`)

Per connection, a clock: `off` = the least of (arrival − `t`) over the last 40
samples (the clock difference plus the quickest trip), the median time between
samples while moving (`gap`), and `delay` = gap + the 90th percentile of how
late samples came beyond `off` + a frame, within 30–400 ms. A sample is drawn
at `t + off + delay` local time. Tracks per connection: `:pos` (the pointer),
`:move` (the delta of the objects it drags), `:view` (for following). A
track's value at a time is the Hermite spline through its samples; past the
last one, the last velocity carried on and damped (60 ms), easing back to the
last sample once the next is long overdue (the sender sends only changes: it
has stopped). When a sample arrives, the jump it would cause is kept as an
offset that fades out over 60 ms; only a jump over 1,200 board units, or a
pointer that left the board coming back, is drawn as one; after a silence
(the sender was still), the motion starts from where it rested. Frames run
(`requestAnimationFrame`) only while something still moves; an idle board
draws nothing.

### Drawing (`board.multiplayer.views`, `board.multiplayer.moves`)

- Cursors and selection rects are placed every frame on their elements (no
  render per frame). The cursor keeps the original's fade.
- Others' moves: every frame the objects are drawn at the move's played-back
  delta (the move outlines follow the drawn objects).
- **The drop.** When a move ends the objects stay where they are drawn while
  the end plays out, then wait for the move's result; when the items come (they
  may come before the end of the move or after it), they ease into where the
  result has them (180 ms, ease-out); without a result within 2 s, back to where
  they are saved, eased the same way.
- **Remote changes and conflicts.** An object only moved by an incoming change
  (someone else's move whose presence wasn't seen, an undo elsewhere, or our
  own write the server merged differently) eases from where it was drawn into
  place (`settle-changes`), unless something here is moving it, it is being
  edited, or the jump is too far to be a move.
- **Following** (and anyone presenting while others follow): the view goes
  where the followed view is drawn, every frame; following stops when this
  view is moved by hand (compared with the view as it is now, not as last
  rendered).

Not shared live, as in the original: resizes, rotations, drawing and typing
arrive with the items (every 100 ms while they last, `flush!`) and are drawn as
they come; an object only moved eases.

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
editor and the watchers.

### Before → after, per link and role

Lag: how far behind the true path the drawn one is (best fit). Error: mean and
95th percentile distance from the true path at that lag, in board px. Upd/s:
frames a second in which the drawn position changed. Frozen: frames in which
the true path moved and the drawing didn't. Jumps: frames in which the drawing
moved more than 3× the fastest the true path went then (and over 24 px). Jerk:
RMS of the second difference per frame, px/frame² (the true path's own, as the
editor samples it, is ~6–35). Drop: jumps after the mouse-up, and how far from
where the note lands it was drawn once the playback reached the drop (the
original and our old client put it back where it started first).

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

What got worse: dragged objects are drawn later than before on a fast link
(lan and 50 ms: 195–355 ms behind, was 130–260). The jitter buffer grows with
how late messages are *handled*, and a watcher busy drawing the moved object
every frame handles them late (in this software-rendered, development build,
the watchers' frames during a remote drag were 20–33 ms at the median and
42–190 ms at the 90th percentile). On a real machine the buffer stays near its
floor (one message interval plus the network's jitter, ~60–100 ms on a LAN; the
cursor phase shows it: 95–110 ms behind, was 80, for no stepping at all).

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

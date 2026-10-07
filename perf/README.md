# Load tests: one board, many editors and viewers

The target: one board with dozens of concurrent editors (50) and thousands
of concurrent viewers (5,000), with good latency and no lost or diverging
edits. This directory has the load generator, the scripts around it, every
run's results (`results/`), and what was found and fixed.

## Running

```sh
perf/server.sh &                 # release build, :8190, database lane_q, built-in accounts, DEV_AUTH=1
node perf/load.mjs --editors 50 --viewers 2000 --label mine
node perf/summarize.mjs          # one line per run in results/runs.jsonl (a regex filters labels)
```

- `perf/load.mjs` options: `--editors N`, `--viewers M`, `--mode link|member`
  (viewers come in through a link share, as guests, or as workspace members
  with the viewer role), `--objects K` (the board's objects at the start,
  2,000), `--duration S` (30), `--edit-interval MS` (mean pause between an
  editor's actions, 1,000), `--presence-hz H` (an editor's pointer updates,
  10/s), `--viewer-presence-hz` (0), `--workers W` (3 processes),
  `--track T` (clients of each kind keeping full state, 20), `--sample S`
  (viewers that measure latency, 200), `--connect-rate R` (300/s).
- `perf/ramp.sh <prefix> "E V" …` runs several scenarios;
  `perf/compare.sh "<name>=<binary> …" "E V" …` runs them against several
  server binaries, interleaved, `REPS` times (2), restarting the server for
  each (`perf/restart.sh`; `BIN=` picks the binary).
- `perf/test-server.sh` and `perf/gates.sh`: the realtime browser suites
  (collab, remote-moves, remote-edit-in-editor, viewers-ui, history-flows,
  sharing, access) against this checkout on :8191 (database lane_q_t).

Users are signed in once through `/auth/dev-login` and their session cookies
cached in `perf/.cache/` (sessions last 30 days). Each run makes a fresh
workspace and board.

## What a run does

Every client speaks the app's protocol as `items.realtime.state` does:

1. **Load**: `items.sync` from 0 (a member: the whole workspace) or
   `items.sync-shared` (a link guest: the board and what is in it), gzip
   accepted as a browser does.
2. **Socket** `/api/events.sub?workspace-id=` (or `?item-id=` for a guest);
   on open, the catch-up sync since its stag; on every `resync`, the same.
3. **Editors** (members) act every ~1 s (exponential pauses): half the time
   they drag an object (`:moving` in their presence for 600 ms, then the
   write), 30% they type into a sticky (4 writes 150 ms apart, as the client
   writes about every 100 ms while typing), 20% they add a sticky. That is
   ~2 writes a second each. Their pointer presence goes out 10 times a second
   (pos, view, selection, name: ~200 bytes).
4. **Viewers** only watch.

Measured:

- **items → editors / viewers**: from an editor's `ws.send` of a write to
  another client's receiving the `items` frame (every write carries a mark,
  an extra `:perf` key at the end of the sticky's transit, with its send
  time). It leaves out the client's own 100 ms write batching.
- **presence → viewers**: from an editor's presence send to its arrival.
- **ack**: write to `written`.
- **setup**: from the first request to the socket's `hello`, with the first
  load (the board has 2,000 stickies: 4.3 MB of JSON).
- server CPU (100 = one core) and RSS from `/proc`, file descriptors; the
  database's transactions and rows per second (`pg_stat_database`);
  messages and bytes per second at the clients.
- **correctness**: tracking clients keep every item by stag; after the run
  each must have, for every item of the board, exactly the server's version
  (`items.sync-shared`): checked 3 s after the end and then every 5 s for up
  to a minute. Lost edits: writes never acknowledged.
- the load generator's own CPU and event-loop delay per worker: when a
  worker is starved, its latencies include its own delay.

**The machine.** All of it runs on one shared 4-core box with four other
lanes building and running browsers: the load average was 5 at best and
often 15–35. Runs are noisy. Comparisons that matter were run interleaved
(`compare.sh`) and repeated; tables give medians of the repeats. At the
largest scales the load generator, not the server, is what saturates first
(its loop delay is in each result); latencies there are upper bounds.

The test board is 2,000 copies of one real sticky note (1.6 KB of transit
each, `fixtures/sticky.transit`) with different text and places: it
compresses better than a real board does (4.3 MB gzips to 98 KB here).

## How an edit travels (before the fixes)

- **Client** (`items.realtime.state`): a watch on the app-db diffs the item
  store against what the server has, and every 100 ms writes the changed
  items over the socket (`{"type":"write"}`). Presence (pointer, view,
  selection, `:moving` while dragging) goes out at most every 50 ms.
- **Server, write** (`ws.rs` → `items::write`): the role and private-team
  checks, then one transaction: `UPDATE workspaces SET last_stag` (a row
  lock: one workspace's writes go one at a time), and per item a SELECT of
  what it was, the upsert, and a row in `item_log` (history). Then the
  notifications (which decoded every item's transit), and the socket asked
  the plan and the limits before answering `written`.
- **Fan-out** (`hub.rs`): one tokio broadcast channel per workspace
  (1,024 events) for items, presence, account events. Each connection's task
  took each event and, **for each connection**:
  - a member: `teams::hidden_items`, a database query (and a recursive one
    when there are private teams), for every items, presence and voting
    event;
  - a guest: `sharing::is_within`, a recursive lineage query **per item**
    and per presence event;
  - serialized the event to JSON for itself, and sent it with its own flush.

  A connection that fell 1,024 events behind was told to `resync`, and a
  guest's resync fetched the whole board again (`items.sync-shared` had no
  `since`).
- **Presence**: each pointer move a frame to every connection in the
  workspace (50 editors at 10/s: 500 frames a second to each viewer, and two
  re-frame dispatches per frame in each browser).
- **Loads**: every first load built from the database and serialized for
  each caller; a guest loaded the whole board twice (the first load, and the
  catch-up when the socket opened).
- **Memory**: each socket subscribed to its user's own account room too, and
  every room preallocated its broadcast buffer; tungstenite's 128 KiB read
  and write buffers: ~250 KiB a connection.

## What was fixed

Each is its own commit, with its numbers in the message.

| # | Commit | What | Effect |
|---|---|---|---|
| A | Live sync fan-out: no database queries per recipient, each event encoded once | Each item's lineage is found once, in the write's transaction, and published with the event; a connection decides in memory (guest: is its shared item in the lineage; member: is a hidden private section). Events are `Arc`s encoded to JSON once. Presence has its own channel (falling behind on it doesn't force a resync). One flush per batch of frames; a connection that doesn't take its frames in 10 s is let go. | 50 editors: items → editors p50 3,016 → 35 ms, resyncs 8,534 → 0, DB transactions 1,712 → 286/s, diverged 30/30 → 0. 500 viewers: p50 6.2 s → 98 ms. |
| B | First loads built once and gzipped; guests catch up with what changed | `loads.rs`: the workspace load and the shared-board load built once per key, gzipped once, given to everyone asking within 2 s (single flight); `items.sync-shared` takes `since`; the client sends it (client change). | 500 viewers joining: 40 s → 5 s; setup p50 11 s → 168 ms. |
| C | A connection costs 16 KiB of memory, not 250 | Small buffers for a user's own room and for the socket. | RSS per idle connection 246 → 16 KiB; 2,000 viewers: 693 → 79 MB. |
| D | Presence gathered per board and sent every 50 ms, in one frame | The hub batches presence per room and board: each connection's latest state, one `presences` frame per tick per board, encoded once (client change: applies a batch in one event, skips its own). | 50 editors + 2,000 viewers: items → viewers p50 258 → 101 ms; presence frames per viewer 500/s → 20/s; editors' writes no longer starved (41 → 59/s). |
| E | Writes: half the database round trips | No second private-team check, no plan query without billing, previous data read and decoded only for comments and tasks. | DB transactions per write ~4.5 → ~2.5. |
| F | Viewers hear presence less often in a crowd (dde64b9, numbers in d913f90) | Those who can't edit subscribe to a viewer presence channel: every tick up to 100 of them, every 2nd up to 1,000, every 4th beyond (5/s). Editors keep 20/s. | 50 editors + 2,000 viewers: items → viewers p50 614 → 82 ms, ack 658 → 74 ms (one pair at load ~15). |
| – | Live sync: a burst of more than 256 events no longer loses one | A bug in fix A: the socket loop's last turn of a batch took one more event off the channel and dropped it. Found by the convergence check at 100 editors (one client kept an old version, no resync). | No divergence since. |
| G | Writes: the workspace's stag lock held for two round trips | What the items were and the parents' lineage read before the lock; stag, upserts and log in one statement. | 100 editors at load 13–20: items → editors p50 377–508 → 67–99 ms. |

RESULTS_TABLE

## What correctness looks like

In every run since fix A, every tracking client (20 editors and 20 viewers
in each run) had exactly the server's version of every item 3 s after the
end, no writes were lost or refused, and no connection was dropped. (The
baseline: at 50 editors all 30 tracked clients were behind at the end; with
500 viewers, 20 of 30.)

Gates after each change: `cargo test`, the realtime browser suites
(`perf/gates.sh`), and for the client changes (B, D) `npm run lint:requires`,
`shadow-cljs compile app` (0 warnings), `npm run next:test` and parity
01-boot. Two suites fail on this machine regardless of these changes:
`sharing`'s steps that type into a sticky or click a sidebar link fail
sometimes under load (the keystrokes never reach the editor: the sticky is
there, empty, on both clients and the server), and they fail the same way
against the baseline server; `comments` fails on main's own server and
client.

## Limits that remain

These are what the runs show, or what the code says will come next.

1. **Presence volume at 50 editors × thousands of viewers.** Batched and
   thinned for viewers (fixes D, F), presence is still most of the bytes:
   50 cursors × ~200 bytes × 5 a second × 5,000 viewers ≈ 250 MB/s. One
   server's NIC and the kernel's copies can carry it, but it is the first
   thing to give. Next steps, in order of payoff: send only what changed in
   a presence state (pointer moves are ~40 bytes; the view, selection and
   name repeat every time: a client change, merging deltas, with a full
   state every second for those who join); show viewers only the cursors
   near their view; and let viewers not send presence at all unless they
   are pointing (today a moving viewer's pointer goes to everyone).
2. **One workspace's writes are serial.** Stags are taken under a row lock
   (`workspaces.last_stag`); fix G shrinks it to two round trips. On a
   dedicated database (~0.5 ms a round trip) that is roughly 500–1,000
   writes a second per workspace; 100 editors make ~120. Past that, stags
   would have to come from somewhere else (a sequence per workspace with
   the publish ordered by stag in the hub).
3. **Each write is its own transaction.** 100 editors are ~300 commits a
   second (each a WAL flush). Batching writes from several connections into
   one transaction (group commit) would cut that, at a few ms of latency.
4. **A workspace is one broadcast channel.** Every connection hears every
   board's changes in its workspace and drops what isn't for it. With many
   boards busy at once, or the local editions' sockets (lane D: one per
   synced board set, token-authenticated, mostly idle), the fan-out grows
   with the workspace, not the board. Rooms per board (with the tree events
   per workspace) would fix it. Idle sockets themselves are cheap now
   (~16 KiB each).
5. **First loads** are cached for 2 s per board and role, gzipped once.
   A real board compresses less than the test board; a viewer storm on a
   board with large images or docs would still be bounded by the database
   read every 2 s and the bytes.
6. **Loads of the whole workspace** (members, `items.sync` from 0) are
   cached too, per workspace and hidden sections, but a member's first load
   is still every item of the workspace, of every board.
7. **The mail worker** (main's 0030) polls the database every 15 s when
   mail is set up: negligible next to these numbers (it was off in these
   runs).

## Beyond one server

What one process can't do, and what it would take (none of it is built):

- **Several server processes behind a load balancer.** The hub is in
  memory: a write on one process must reach the sockets on the others.
  Postgres `LISTEN/NOTIFY` (payload: workspace and stag; each process reads
  the items once and fans out) needs nothing new to run; Redis or NATS
  pub/sub carries the events themselves and scales further. Presence can
  stay per process with a cross-process relay at the tick (it is lossy by
  design). Sticky routing by board would keep most traffic local.
- **Viewers at the edge.** First loads are the same bytes for every guest
  of a board for 2 s: a CDN (or any HTTP cache) in front of a versioned
  snapshot URL (`/snapshot/<board>/<stag>`) would take them off the server.
  Live updates for read-only viewers could go through a separate fan-out
  tier (the processes above, or a managed pub/sub with WebSocket edges).
- **The database.** Reads for first loads could go to a replica; writes stay
  on the primary, one workspace serial (see 2).

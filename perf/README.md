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
  (viewers come in through the board's public link (public access "view"), as guests, or as workspace members
  with the viewer role), `--objects K` (the board's objects at the start,
  2,000), `--duration S` (30), `--edit-interval MS` (mean pause between an
  editor's actions, 1,000), `--presence-hz H` (an editor's pointer updates,
  10/s), `--viewer-presence-hz` (0), `--workers W` (3 processes),
  `--track T` (clients of each kind keeping full state, 20), `--sample S`
  (viewers that measure latency, 200), `--connect-rate R` (300/s),
  `--boards B` (B boards in the workspace, each with K objects, the clients
  spread over them, 1), `--rooms 1` (clients say which board they have
  open, as the web client does: rooms per board; off by default, since a
  server from before them refuses it).
- `perf/ramp.sh <prefix> "E V" …` runs several scenarios;
  `perf/compare.sh "<name>=<binary>[:<database>] …" "E V" …` runs them
  against several server binaries, interleaved, `REPS` times (2), restarting
  the server for each (`perf/restart.sh`; `BIN=` picks the binary; `OPTS`
  are load.mjs options for all, `OPTS_<name>` for one);
  `perf/campaign.sh` is the set behind the tables below, and
  `node perf/table.mjs <since> <label prefix> …` makes the table.
- `perf/loads-bench.mjs`: first loads of a workspace while one of its
  boards is busy (`perf/campaign-loads.sh "<name>=<binary> …"` compares
  binaries).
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
| B | First loads built once and gzipped; guests catch up with what changed | `loads.rs`: the workspace load and the shared-board load built once per key, gzipped once, given to everyone asking until the workspace is written to (a request is never given a load older than the stag it arrived at; single flight); `items.sync-shared` takes `since`; the client sends it (client change). | 500 viewers joining: 40 s → 5 s; setup p50 11 s → 168 ms. |
| C | A connection costs 16 KiB of memory, not 250 | Small buffers for a user's own room and for the socket. | RSS per idle connection 246 → 16 KiB; 2,000 viewers: 693 → 79 MB. |
| D | Presence gathered per board and sent every 50 ms, in one frame | The hub batches presence per room and board: each connection's latest state, one `presences` frame per tick per board, encoded once (client change: applies a batch in one event, skips its own). | 50 editors + 2,000 viewers: items → viewers p50 258 → 101 ms; presence frames per viewer 500/s → 20/s; editors' writes no longer starved (41 → 59/s). |
| E | Writes: half the database round trips | No second private-team check, no plan query without billing, previous data read and decoded only for comments and tasks. | DB transactions per write ~4.5 → ~2.5. |
| F | Viewers hear presence less often in a crowd (dde64b9, numbers in d913f90) | Those who can't edit subscribe to a viewer presence channel: every tick up to 100 of them, every 2nd up to 1,000, every 4th beyond (5/s). Editors keep 20/s. | 50 editors + 2,000 viewers: items → viewers p50 614 → 82 ms, ack 658 → 74 ms (one pair at load ~15). |
| – | Live sync: a burst of more than 256 events no longer loses one | A bug in fix A: the socket loop's last turn of a batch took one more event off the channel and dropped it. Found by the convergence check at 100 editors (one client kept an old version, no resync). | No divergence since. |
| G | Writes: the workspace's stag lock held for two round trips | What the items were and the parents' lineage read before the lock; stag, upserts and log in one statement. | 100 editors at load 13–20: items → editors p50 377–508 → 67–99 ms. |

## Results

### Capacity, in short

|  | baseline | now |
|---|---|---|
| editors (10 viewers) | breaks at 50: items → editors p50 1.8–3.7 s, every tracked client behind at the end, 8,500 resyncs in 30 s | 100 editors at 127 writes/s: p50 ~20 ms, p99 ~100 ms on a quiet machine; no divergence |
| viewers (10 editors) | breaks at 500: joining takes 30 s each, items → viewers p50 6–12 s | 5,000 viewers: setup p50 133 ms, items → viewers p50 195 ms, p99 650 ms, server RSS 200 MB (machine load 12) |
| 50 editors + 2,000 viewers | p50 19 s, nobody converged | p50 ~80–100 ms, p99 ~600 ms (quiet machine) |
| 50 editors + 5,000 viewers | not attempted (the baseline already fails at 500) | the limit on this machine: seconds of latency. Presence is ~250 MB/s to the viewers, and the server, the load generator and four other lanes share 4 cores (see "Limits that remain") |
| memory per idle connection | 246 KiB | 16 KiB |
| DB transactions per write (10–50 editors) | ~95 | 2.4–2.9 |

### The baseline and now, interleaved

`perf/campaign.sh`: each scenario against the baseline server
(`base2`, `base2m` for member viewers) and the final one (`final`,
`finalm`), one after the other, 2 repeats for most (medians), 1 for the
2,000-viewer ones. The machine's load average was **17–41** throughout
(other lanes' builds and browsers): the server got a third of a core to a
core. Absolute numbers here are worse than the machine can do; the
comparison is the point. The 5,000-viewer rows are the final server only.

| editors | viewers | viewers come in as | server | runs | connect: setup p50 / p95 | writes/s | items → editors p50 / p99 | items → viewers p50 / p99 | presence → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | DB transactions/s | diverged at the end (after 60 s) | machine load |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 10 | link guests | base2 | 2 | 1.3 s / 1.9 s | 1 | – / – | 17 ms / 56 ms | 1 ms / 17 ms | 1 | 79 | 18 | 0/11 (0), 0/11 (0) | 19, 28 |
| 1 | 10 | link guests | final | 2 | 707 ms / 898 ms | 1 | – / – | 17 ms / 99 ms | 27 ms / 74 ms | 1 | 39 | 11 | 0/11 (0), 0/11 (0) | 17, 25 |
| 10 | 10 | link guests | base2 | 2 | 1.8 s / 2.4 s | 12 | 40 ms / 325 ms | 28 ms / 239 ms | 2 ms / 102 ms | 15 | 84 | 1142 | 0/20 (0), 0/20 (0) | 19, 27 |
| 10 | 10 | link guests | final | 2 | 820 ms / 968 ms | 12 | 33 ms / 172 ms | 19 ms / 149 ms | 29 ms / 86 ms | 3 | 42 | 35 | 0/20 (0), 0/20 (0) | 19, 26 |
| 50 | 10 | link guests | base2 | 2 | 4.8 s / 5.4 s | 28 | 1.8 s / 22.5 s | 590 ms / 21.6 s | 309 ms / 21.6 s | 24 | 215 | 337 | 30/30 (0), 30/30 (0) | 27, 31 |
| 50 | 10 | link guests | final | 2 | 468 ms / 1.6 s | 63 | 35 ms / 388 ms | 24 ms / 366 ms | 34 ms / 112 ms | 10 | 43 | 152 | 0/30 (0), 0/30 (0) | 29, 29 |
| 100 | 10 | link guests | base2 | 2 | 11.0 s / 11.5 s | 63 | 3.8 s / 24.9 s | 1.9 s / 24.4 s | 338 ms / 22.7 s | 26 | 382 | 319 | 30/30 (13), 30/30 (30) | 36, 41 |
| 100 | 10 | link guests | final | 2 | 848 ms / 2.6 s | 90 | 1.8 s / 7.5 s | 1.4 s / 7.1 s | 64 ms / 5.5 s | 11 | 53 | 216 | 0/30 (0), 0/30 (0) | 40, 31 |
| 10 | 500 | link guests | base2 | 2 | 29.6 s / 42.5 s | 7 | 22.7 s / 23.9 s | 12.0 s / 20.6 s | 11.3 s / 20.4 s | 41 | 231 | 2249 | 30/30 (0), 30/30 (0) | 39, 36 |
| 10 | 500 | link guests | final | 2 | 1.7 s / 3.2 s | 12 | 35 ms / 168 ms | 27 ms / 138 ms | 64 ms / 139 ms | 14 | 55 | 29 | 0/30 (0), 0/30 (0) | 33, 28 |
| 50 | 500 | link guests | base2 | 2 | 22.0 s / 31.0 s | 31 | 15.3 s / 22.7 s | 11.4 s / 25.4 s | 6.7 s / 23.2 s | 25 | 304 | 445 | 40/40 (39), 40/40 (16) | 36, 33 |
| 50 | 500 | link guests | final | 2 | 2.1 s / 3.9 s | 32 | 990 ms / 6.1 s | 1.5 s / 6.1 s | 896 ms / 4.5 s | 17 | 66 | 88 | 0/40 (0), 0/40 (0) | 36, 37 |
| 10 | 2000 | link guests | base2 | 1 | 24.2 s / 31.6 s | 7 | – / – | 14.7 s / 27.7 s | 10.5 s / 28.3 s | 44 | 606 | 2089 | 30/30 (21) | 25 |
| 10 | 2000 | link guests | final | 1 | 2.4 s / 4.2 s | 10 | 177 ms / 852 ms | 165 ms / 720 ms | 165 ms / 573 ms | 32 | 105 | 35 | 0/30 (0) | 24 |
| 50 | 2000 | link guests | base2 | 1 | 27.3 s / 33.5 s | 37 | 25.9 s / 28.3 s | 19.2 s / 28.9 s | 10.3 s / 27.5 s | 49 | 622 | 1234 | 40/40 (40) | 39 |
| 50 | 2000 | link guests | final | 1 | 2.8 s / 5.2 s | 28 | 8.3 s / 19.6 s | 6.4 s / 18.8 s | 513 ms / 17.7 s | 27 | 133 | 63 | 40/40 (0) | 30 |
| 10 | 5000 | link guests | final | 2 | 2.4 s / 4.4 s | 8 | 685 ms / 2.3 s | 692 ms / 2.3 s | 483 ms / 1.7 s | 27 | 207 | 32 | 0/30 (0), 0/30 (0) | 29, 32 |
| 50 | 5000 | link guests | final | 2 | 1.7 s / 2.9 s | 27 | 7.1 s / 18.8 s | 6.0 s / 18.4 s | 1.5 s / 17.4 s | 31 | 277 | 47 | 40/40 (0), 40/40 (0) | 27, 25 |
| 10 | 500 | members | base2m | 1 | 14.9 s / 17.9 s | 8 | 13.6 s / 19.6 s | 11.3 s / 19.6 s | 9.5 s / 18.1 s | 44 | 301 | 4098 | 7/30 (1) | 32 |
| 10 | 500 | members | finalm | 1 | 280 ms / 1.0 s | 11 | 33 ms / 335 ms | 25 ms / 263 ms | 65 ms / 170 ms | 14 | 56 | 44 | 0/30 (0) | 25 |
| 10 | 2000 | members | base2m | 1 | 10.4 s / 14.7 s | 7 | – / – | – / – | 15.9 s / 29.5 s | 49 | 655 | 4893 | 30/30 (0) | 28 |
| 10 | 2000 | members | finalm | 1 | 182 ms / 564 ms | 12 | 82 ms / 325 ms | 79 ms / 312 ms | 113 ms / 331 ms | 38 | 85 | 39 | 0/30 (0) | 20 |

"diverged at the end": tracked clients without the server's version of
every item 3 s after the run, and in brackets those still without it after
60 s. The final server's "40/40 (0)" at 50 editors with 2,000–5,000
viewers is writes still queued when the run ended (the server had a third
of a core); all converged within the minute.

### On a quieter machine (load 4–15)

The runs taken when the machine was quietest, at the stage of the work
they were taken at (`results/runs.jsonl`, by label). Those are the numbers
closest to what this code does with the CPU it needs.

| run | stage | editors | viewers | writes/s | items → editors p50 / p95 / p99 | items → viewers p50 / p95 / p99 | presence → viewers p50 / p99 | server RSS | load |
|---|---|---|---|---|---|---|---|---|---|
| cmpE-e50-v10 | A–E | 50 | 10 | 64 | 9 / 47 / 108 ms | 6 / 41 / 94 ms | 29 / 78 ms | 39 MB | 4 |
| cmpE-e100-v10 | A–E | 100 | 10 | 127 | 18 / 55 / 88 ms | 12 / 51 / 85 ms | 35 / 86 ms | 45 MB | 6 |
| cmpD-e50-v500 | A–D | 50 | 500 | 62 | 24 / 67 / 96 ms | 17 / 57 / 87 ms | 37 / 90 ms | 58 MB | 9 |
| cmpD-e50-v2000 | A–D | 50 | 2,000 | 59 | 109 / 392 / 665 ms | 99 / 335 / 590 ms | 79 / 266 ms | 103 MB | 10 |
| cmpF-e50-v2000 | A–F | 50 | 2,000 | 57 | 92 / 1040 / 2283 ms | 82 / 803 / 1909 ms | 115 / 632 ms | 114 MB | 14 |
| now-e10-v5000 | A–E | 10 | 5,000 | 10 | 195 / 508 / 692 ms | 195 / 493 / 652 ms | 170 / 590 ms | 202 MB | 12 |
| now-e50-v5000 | A–E | 50 | 5,000 | 26 | 2.1 / 5.8 / 7.3 s | 1.6 / 5.1 / 7.0 s | 0.4 / 5.0 s | 252 MB | 15 |

At 50 editors and 5,000 viewers the load generator itself was saturated
(its event loop 1.8–3.4 s late at p99) and editors could only write 26 of
the ~65 writes/s they meant to; the viewers' presence then (before fix F)
was ~450 MB/s. This is the scale that needs what "Beyond one server" says.

### Several server processes

`HUB_BUS=postgres` (server/src/bus.rs, docs/PLATFORM.md "Scaling"): each
process's hub hears the others' through Postgres `LISTEN/NOTIFY`. Item
changes are notified in the write's transaction (delivered at the commit,
in commit order, to every process, the writer's too); presence crosses once
a tick; events over the 7.8 KB a notification carries go through
`hub_events`. `perf/cluster.sh 3` runs three behind `perf/proxy.mjs`
(round robin); `perf/campaign-cluster.sh` compares one process with three,
clients spread over the three as a load balancer would. Uploads were in
MinIO (`STORAGE=s3`); each process had a pool of 10 connections
(`DATABASE_POOL_SIZE`: three at the default 20, with the other lanes'
servers, went past Postgres's 100 and some requests timed out waiting).

One process (`single`) against three (`cluster3`), 2 interleaved runs each,
machine load 5–23:

| editors | viewers | viewers come in as | server | runs | connect: setup p50 / p95 | writes/s | items → editors p50 / p99 | items → viewers p50 / p99 | presence → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | DB transactions/s | diverged at the end (after 60 s) | machine load |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 10 | 500 | link guests | single | 2 | 134 ms / 378 ms | 13 | 12 ms / 93 ms | 10 ms / 92 ms | 52 ms / 105 ms | 17 | 51 | 81 | 0/30 (0), 0/30 (0) | 7, 9 |
| 10 | 500 | link guests | cluster3 | 2 | 1.0 s / 1.9 s | 13 | 21 ms / 74 ms | 16 ms / 60 ms | 73 ms / 142 ms | 20 | 165 | 128 | 0/30 (0), 0/30 (0) | 8, 8 |
| 50 | 2000 | link guests | single | 2 | 178 ms / 794 ms | 64 | 44 ms / 135 ms | 37 ms / 114 ms | 78 ms / 172 ms | 110 | 128 | 310 | 0/40 (0), 0/40 (0) | 9, 9 |
| 50 | 2000 | link guests | cluster3 | 2 | 870 ms / 1.4 s | 58 | 74 ms / 446 ms | 66 ms / 404 ms | 115 ms / 385 ms | 106 | 229 | 351 | 0/40 (0), 0/40 (0) | 15, 12 |
| 50 | 5000 | link guests | single | 2 | 308 ms / 1.2 s | 37 | 266 ms / 2.6 s | 253 ms / 2.4 s | 167 ms / 1.5 s | 77 | 304 | 183 | 1/40 (1), 0/40 (0) | 5, 17 |
| 50 | 5000 | link guests | cluster3 | 2 | 1.3 s / 1.9 s | 26 | 194 ms / 1.5 s | 181 ms / 1.2 s | 229 ms / 878 ms | 112 | 390 | 186 | 0/40 (0), 0/40 (0) | 15, 23 |

Every tracked client converged in every cluster run (writes made on one
process, heard on the others in order). On this one 4-core machine three
processes are not faster than one: they share the same cores, and each
change takes a round trip through Postgres before anyone hears it (+10–30
ms at p50). What the cluster buys is room beyond one machine: each process
holds a third of the connections and does a third of the fan-out, and adding
machines adds both. The single-process run at 50 editors + 5,000 viewers
that shows a diverged client lost one editor's socket (the load generator
did not reconnect then; it does now, as the client does) during a minute
when the shared database refused new connections; it didn't happen again.

### First loads as snapshot URLs

A first load can come as a signed URL (`snapshot?`, docs/SERVER.md "Sync"):
`/snapshots/<w|s>/<id>/<stag>/<expiry>-<sig>.json`, good until the end of
the hour and kept until then (`max-age` = the time left): by anyone in
between (`public`, a CDN) for a board open to anyone, else by the browser
only (`private`); served by the server itself when there is no CDN. Every viewer joining a board while nothing
changes is handed the same URL: in these runs 2,050 clients joining named 2
snapshots (one for the members, one for the shared board), so a CDN in
front would fetch 2 bodies of 4.3 MB from the server, not 2,050. While
editors write, each write makes a new URL (a joiner is never given a load
older than what it could have seen), so joiners during heavy editing share
fewer.

Without a CDN it costs a second request (`inline` against `snapshot`, the
same server, 2 interleaved runs each, machine load 7-14):

| editors | viewers | viewers come in as | server | runs | connect: setup p50 / p95 | writes/s | items → editors p50 / p99 | items → viewers p50 / p99 | presence → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | DB transactions/s | diverged at the end (after 60 s) | machine load |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 10 | 500 | link guests | inline | 2 | 151 ms / 261 ms | 13 | 17 ms / 69 ms | 13 ms / 53 ms | 54 ms / 110 ms | 18 | 49 | 70 | 0/30 (0), 0/30 (0) | 9, 7 |
| 10 | 500 | link guests | snapshot | 2 | 350 ms / 913 ms | 12 | 19 ms / 104 ms | 14 ms / 81 ms | 59 ms / 115 ms | 17 | 74 | 66 | 0/30 (0), 0/30 (0) | 8, 10 |
| 50 | 2000 | link guests | inline | 2 | 200 ms / 629 ms | 51 | 205 ms / 1.0 s | 195 ms / 896 ms | 186 ms / 727 ms | 67 | 170 | 265 | 0/40 (0), 0/40 (0) | 11, 14 |
| 50 | 2000 | link guests | snapshot | 2 | 316 ms / 591 ms | 57 | 79 ms / 306 ms | 71 ms / 277 ms | 110 ms / 297 ms | 85 | 196 | 266 | 0/40 (0), 0/40 (0) | 10, 11 |

### A private section per member

With a private section for every member (lane R), every member hides a
different set of sections. A first load cached per hidden set was then one
per member (500 members: 500 builds of the whole workspace, 4 MB each), and
the hidden-items lookup on every write and sync walked everything inside
every other member's section. Now (`loads.rs`, `teams::within_roots`, the
socket's per-section classification):

- one first load per workspace leaves out every private section (and is
  keyed by that set, so making a team private or open rebuilds it); each
  member's own private sections are read per request and spliced onto the
  shared gzip stream;
- writes and catch-up syncs check the lineage of just the items involved;
- a socket classifies each top-level section the first time an event shows
  it (so a member's new private section is hidden from the others from its
  first item on), and forgets that when teams or members change.

Pure main (`mainR`) against this (`laneR`), members as viewers, every member
with a private section, 2 interleaved runs each, machine load 2–7:

| editors | viewers | viewers come in as | server | runs | connect: setup p50 / p95 | writes/s | items → editors p50 / p99 | items → viewers p50 / p99 | presence → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | DB transactions/s | diverged at the end (after 60 s) | machine load |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 50 | 10 | members | mainR | 2 | 925 ms / 1.2 s | 61 | 12 ms / 60 ms | 9 ms / 59 ms | 30 ms / 80 ms | 16 | 412 | 273 | 0/30 (0), 0/30 (0) | 4, 3 |
| 50 | 10 | members | laneR | 2 | 736 ms / 830 ms | 64 | 12 ms / 55 ms | 8 ms / 51 ms | 30 ms / 79 ms | 13 | 31 | 297 | 0/30 (0), 0/30 (0) | 6, 2 |
| 10 | 500 | members | mainR | 2 | 3.2 s / 4.6 s | 13 | 23 ms / 72 ms | 18 ms / 61 ms | 54 ms / 112 ms | 20 | 582 | 77 | 0/30 (0), 0/30 (0) | 7, 4 |
| 10 | 500 | members | laneR | 2 | 77 ms / 1.4 s | 11 | 14 ms / 58 ms | 12 ms / 33 ms | 54 ms / 108 ms | 17 | 52 | 87 | 0/30 (0), 0/30 (0) | 4, 5 |


## What correctness looks like

The baseline falls behind and stays behind: at 50 editors all 30 tracked
clients were still missing updates at the end, and at 100 editors 13 of
them a minute later; with 500 viewers, all of them at the end (they caught
up through resyncs).

After fix A the clients kept up, but a few long runs at 50–100 editors left
one client with one old version a minute after the end, with no resync and
no reconnect. The convergence check's detail (which version the client has,
which the server has) led to a bug in fix A's batching (an event taken off
the channel and dropped when a batch filled up), fixed in "a burst of more
than 256 events no longer loses one". Since that fix, in every run, every
tracked client (up to 20 editors and 20 viewers) converged to exactly the
server's version of every item, no write was refused, and no connection was
dropped; under heavy machine load some writes are still in flight when the
run ends, and the clients converge within seconds of them landing.

Gates after each change: `cargo test`, the realtime browser suites
(`perf/gates.sh`), and for the client changes (B, D) `npm run lint:requires`,
`shadow-cljs compile app` (0 warnings), `npm run next:test` and parity
01-boot. Two suites fail on this machine regardless of these changes:
`sharing`'s steps that type into a sticky or click a sidebar link fail
sometimes under load (the keystrokes never reach the editor: the sticky is
there, empty, on both clients and the server), and they fail the same way
against the baseline server; `comments` fails on main's own server and
client.
### Relevant cursors

Presence used to go out whole to everyone on the board: every connection's
full state (pointer, view, selection, name) each tick, and each viewer's
too once viewers send theirs (the client does on opening a board, and as
it pans). Now (server/src/presence.rs, items.realtime.state):

- each tick makes every changed state once in three encodings: whole,
  light (the name) and a delta (only the fields that changed, a removed
  one as null), and each socket sends its client, from those, the whole
  state once and then deltas for whoever is near its view (the view
  grown by half each way) or whom it follows, and the light entry for
  everyone else, so that the list of people on the board stays whole;
  someone coming near is sent whole again, someone going away light;
- a socket looks at everyone again only when its own view, board or
  whom it follows changes, at most 5 times a second;
- in a crowd (more than 25 who can't edit on a board), those who only
  watch aren't listed one by one (that is as many entries as watchers to
  as many watchers): their count goes out when it changes
  (`"watching": n`, shown as "+n" by the titlebar), editors stay listed.
  A watcher's moves go nowhere;
- a viewer's client sends its presence 4 times a second at most (editors
  20).

`p2` is the server before this, `p3` the first version (watchers in a crowd
still listed, light), `p3b` this. Every viewer sends its view about every 2
s (`--viewer-presence-hz 0.5`), viewers come in by the board's public link,
2 interleaved runs each, machine load 2–8:

| editors | viewers | server | MB/s to all clients | presence → editors p50 / p99 | presence → viewers p50 / p99 | items → editors p50 / p99 | items → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | diverged at the end |
|---|---|---|---|---|---|---|---|---|---|---|
| 10 | 500 | p2 | 66 | 31 ms / 83 ms | 60 ms / 115 ms | 14 ms / 55 ms | 11 ms / 41 ms | 24 | 61 | 0/30, 0/30 |
| 10 | 500 | p3 | 24 | 32 ms / 91 ms | 57 ms / 112 ms | 14 ms / 57 ms | 11 ms / 49 ms | 27 | 83 | 0/30, 0/30 |
| 10 | 500 | p3b | 23 | 30 ms / 83 ms | 51 ms / 108 ms | 13 ms / 56 ms | 10 ms / 41 ms | 24 | 65 | 0/30, 0/30 |
| 50 | 2000 | p2 | 963 | 125 ms / 602 ms | 210 ms / 534 ms | 175 ms / 896 ms | 168 ms / 692 ms | 114 | 338 | 0/40, 0/40 |
| 50 | 2000 | p3 | 404 | 72 ms / 550 ms | 108 ms / 483 ms | 156 ms / 1.0 s | 139 ms / 878 ms | 151 | 556 | 0/40, 0/40 |
| 50 | 2000 | p3b | 399 | 56 ms / 160 ms | 91 ms / 199 ms | 70 ms / 234 ms | 62 ms / 199 ms | 131 | 163 | 0/40, 0/40 |
| 50 | 5000 | p2 | 1,426–1,761 | 6.6 s / 16.5 s | 3.6 s / 15.6 s | 12.6 s / 26.4 s | 9.6 s / 26.9 s | 98–126 | 1,308 | 0/40, 0/40 |
| 50 | 5000 | p3 (1 run) | 556 | 1.9 s / 90 s | 2.4 s / 93 s | 15.1 s / 27.2 s | 13.7 s / 28.6 s | 192 | 2,721 | 0/40 |
| 50 | 5000 | p3b | 552–565 | 1.8 s / 22.7 s | 4.0 s / 23.2 s | 10.8 s / 25.1 s | 9.5 s / 23.9 s | 139 | 346 | 0/40, 0/40 |

What goes to the clients falls by 60–65% at every size. At 2,000 viewers
the p99s fall by 3–4× and memory by half. `p3` shows why the crowd needs
counting: listing 5,000 watchers to 5,000 sockets kept 25 million entries
of who-has-seen-whom (2.7 GB) and made each viewer's pan a scan of 5,000.
At 5,000 viewers this machine is still the limit (as before, "Capacity").
What remains to the viewers is mostly the items themselves: 50 editors'
~60 writes a second to 5,050 sockets.

With viewers that never send presence (`--viewer-presence-hz 0`, as in the
tables above this section), 50 editors and 2,000 viewers, one run each:
`p2` 512 MB/s, items → viewers p50 / p99 34 / 98 ms, `p3b` 344 MB/s, 30 /
81 ms, server CPU 120 and 124. A socket that has said nothing of its own
board hears no presence now: the client always says it when a board opens.

### Rooms per board

A workspace was one broadcast channel: every socket heard every board's
objects and dropped what wasn't for it (a guest), or kept it (a member's
client keeps the whole workspace). Now a socket says which boards it has
open (`rooms=1`, docs/SERVER.md "Live sync") and hears (server/src/hub.rs,
ws.rs, items.realtime.state):

- the objects of the boards it has open, in each board's room, and the
  presence on them;
- the rest of the workspace on a light channel: the tree (sections,
  folders, boards), docs' blocks, comments, tasks, an object moved between
  boards (also heard where it was), account events;
- of another board's objects, only that they changed (`changed`, at most
  every 250 ms a board, once until it opens boards again). The client reads
  them (`items.sync` from that stag) when it next opens a board. Every
  object change is either heard in a room or told: leaving a room takes
  what was waiting in it while nothing is published, and the stag at which
  a room was opened says which `changed` came before it.

50 editors and 2,000 viewers (members), viewers sending their view every
2 s, `p3b` before, `p4b` with rooms; 2 interleaved runs each, load 4–9:

| editors | viewers | boards | server | MB/s to all clients | presence → viewers p50 / p99 | items → editors p50 / p99 | items → viewers p50 / p99 | server CPU (100 = a core) | server RSS MB | diverged at the end |
|---|---|---|---|---|---|---|---|---|---|---|
| 50 | 500 | 10 | p3b | 91 | 59 ms / 130 ms | 17 ms / 62 ms | 13 ms / 57 ms | 53 | 75 | 0/40 (1 run) |
| 50 | 500 | 10 | p4b | 13 | 53 ms / 105 ms | 10 ms / 53 ms | 8 ms / 40 ms | 37 | 79 | 0/40, 0/40 |
| 50 | 2000 | 10 | p3b | 344 | 94 ms / 236 ms | 82 ms / 359 ms | 74 ms / 300 ms | 124 | 165 | 0/40, 0/40 |
| 50 | 2000 | 10 | p4b | 41 | 68 ms / 139 ms | 20 ms / 86 ms | 17 ms / 65 ms | 83 | 152 | 0/40, 0/40 |
| 50 | 2000 | 1 (public link) | p3b | 396 | 95 ms / 239 ms | 83 ms / 381 ms | 74 ms / 288 ms | 132 | 164 | 0/40, 0/40 |
| 50 | 2000 | 1 (public link) | p4b | 402 | 96 ms / 210 ms | 88 ms / 266 ms | 80 ms / 229 ms | 138 | 180 | 0/40, 0/40 |

With ten busy boards each socket now gets a tenth of the traffic (−88%),
items arrive 3–4× sooner and the server works a third less. One board is
as before. (A first version told every change on the light channel: every
socket was woken twice a write, and one board got 1.5–2× slower; telling a
board's change at most every 250 ms fixed it.)

First loads of a workspace are kept in parts: one per board's objects and
one for the rest. When the workspace has changed since, the server reads
only what changed (by stag) and the boards whose objects changed, and
puts the parts together (each deflated on its own, so the gzip is only put
together); a change to the tree reads everything again. A member's first
load of a workspace with 10 boards of 1,000 objects (500 KB gzipped)
while an editor writes ~16 times a second to one board, 4 at a time,
`perf/loads-bench.mjs`, 2 interleaved runs each:

| server | load p50 / p95 | loads a second | server CPU while loading | writes p50 / p95 |
|---|---|---|---|---|
| p3b (rebuilt at each write) | 318–332 ms / 388–402 ms | 12.2–12.8 | 90 | 13 ms / 42–44 ms |
| p4b (the busy board read again) | 159–180 ms / 271–296 ms | 21.2–22.6 | 56–57 | 13 ms / 24–26 ms |

That is 65% less server CPU a load (the rest is mostly the benchmark's own
gunzip).

### Group commit

The writes to a workspace that arrive while one of its writes is being
committed wait, and are then committed together (server/src/commit.rs): one
transaction, each write after the other in the order they came (each its
own stags), one commit. Nothing waits on purpose: a write that finds none
ahead of it is committed at once, alone. `GROUP_COMMIT=off` turns it off.

No write can be lost or half-written for it:

- a write is acknowledged (`written`) only after the commit of the
  transaction that holds it;
- a write that fails rolls the whole transaction back, and the others are
  then written one at a time, each in its own transaction (as without group
  commit); the failed one gets its own error (tests/server/group-commit.mjs:
  80 writes at once on 8 sockets, 5 of them bad);
- a commit whose outcome is unknown answers every write in it with an
  error: none is acknowledged, the clients write them again (writes are
  upserts);
- a process killed mid-batch has committed none of the batch and
  acknowledged none: `perf/crash-test.mjs` kills a server (SIGKILL) while 16
  sockets write 4 at a time each, 5 times. Each time every acknowledged
  write was there, whole, no write was there in part, and the writes not
  acknowledged (64 each time, a few of them committed before the kill),
  written again, were all there. 30–53 batches were committed together in
  each round before the kill.

The same server with it on (`gc`) and off (`gc-off`), rooms on, 2
interleaved runs each, machine load 5–10:

| editors | viewers | edit pause | writes/s | ack p50 / p99 | items → editors p50 / p99 | server CPU | DB transactions/s | unacknowledged after 20 s |
|---|---|---|---|---|---|---|---|---|
| 100 | 100 | 150 ms | 296 | 57 ms / 914 ms | 73 ms / 1.1 s | 67 | 1,236 | 0 |
| 100 | 100 | 150 ms (gc) | 300 | 47 ms / 208 ms | 55 ms / 256 ms | 52 | 1,013 | 0 |
| 200 | 100 | 150 ms | 346–355 | 6.6–6.7 s / 16 s | 7.0 s / 16.4 s | 64 | 1,361–1,401 | 1,515–1,574 |
| 200 | 100 | 150 ms (gc) | 339–366 | 4.7–5.0 s / 13.4–13.8 s | 5.0–5.3 s / 13.6–14.1 s | 46 | 1,136–1,217 | 0 |
| 50 | 2,000 | 1 s | 60–64 | 61–84 ms / 220–322 ms | 74–103 ms / 248–392 ms | 131–135 | ~945 | 0 |

At 300 writes a second to one workspace, the p99 of an acknowledgement is
a quarter of what it was, and the server works a fifth less. At 200 editors
both fall behind on this machine; with group commit the backlog is written
within the 20 s after the run, without it 1,500 writes are still waiting.
At the usual 60 writes a second it makes no difference (few writes arrive
together). Several processes (`HUB_BUS=postgres`) batch too: each notifies
its writes inside the batch's transaction, in order.

## Limits that remain

These are what the runs show, or what the code says will come next.

1. **Item volume at 50 editors × thousands of viewers.** Presence is now
   deltas of the cursors near each view, and a crowd of watchers is a count
   ("Relevant cursors"). What is left is the items: every write goes whole
   to every socket on the board, ~550 MB/s at 5,000 viewers on this
   machine. Thinning it for viewers (coalescing a viewer's items per tick,
   as presence is) would be next.
2. **One workspace's writes are serial.** Stags are taken under a row lock
   (`workspaces.last_stag`); fix G shrinks it to two round trips. On a
   dedicated database (~0.5 ms a round trip) that is roughly 500–1,000
   writes a second per workspace; 100 editors make ~120. Past that, stags
   would have to come from somewhere else (a sequence per workspace with
   the publish ordered by stag in the hub).
3. **(Done: group commit.)** Each write was its own transaction; the
   writes to a workspace that arrive together are now committed together
   ("Group commit"). Past ~350 writes a second to one workspace this
   machine still falls behind: each write is its own statements, one after
   the other, under the workspace's stag lock.
4. **(Done: rooms per board.)** A workspace was one broadcast channel. Every connection heard every
   board's changes in its workspace and drops what isn't for it. With many
   boards busy at once, or the local editions' sockets (lane D: one per
   synced board set, token-authenticated, mostly idle), the fan-out grows
   with the workspace, not the board. Rooms per board (with the tree events
   per workspace) would fix it. Idle sockets themselves are cheap now
   (~16 KiB each).
5. **First loads** (a workspace's now kept per board: see "Rooms per board") are built once per board and role, gzipped once, and
   reused until the workspace is written to (never older than the stag the
   request arrived at). While a board is busy, each build serves everyone
   who asked before it started: a viewer storm during heavy editing costs
   one database read and one gzip per build, back to back. Any write in the
   workspace invalidates them (the workspace stag is the key); a per-board
   stag would keep a quiet board's load cached while another board is busy.
   A real board compresses less than the test board.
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

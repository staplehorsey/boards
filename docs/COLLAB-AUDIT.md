# Collaboration audit: what two people at once do to each other's changes

This audit covers what happens when two or three people change the same things at the same time. For each case
it records three behaviours: what the original does (from the recovered bundle, `src/recovered/main.js`), what
main does today (8ea56a5), and what lane H's diff sync would change (branch worktree-agent-a6ba2ad43d2ad925a at
f6381bc, which is main plus lane H). Docs are lane H's own subject (docs/EDITOR-MODEL.md,
tests/server/doc-concurrent.mjs) and are left out here. This is a report only: nothing is fixed.

## How it was measured

`tests/server/collab-audit.mjs` (helpers in `collab-audit-lib.mjs`) is a characterization suite. It opens
real browsers for Alice, Bob and Carol, all on one board.
- **How edits are made.** Each edit calls the app's own state functions, the ones its commands call
  (`translate-objects`, `update-object`, `group-selected-objects`, `reorder-object`, `add-child-node`,
  `move-item`, `remove-item`, `undo`…). A dev build keeps the namespaces global, so this works, and what goes
  over the socket is what the app sends.
- **What "at once" means.** Both edits happen within the same 100 ms, before either side's write has reached the
  other; the client writes every 100 ms.
- **What is recorded.** After 3 s, the suite reads each client's store and the server's version
  (`items.sync`, decoded from transit). Carol opens the board afterwards and stands for a fresh load.
- **Pass or fail.** Scenarios don't pass or fail: each one records what happened and whether a change was lost.
  It prints a table and writes `target/server-tests/collab-audit-<label>.json`.

`BOARDS_URL=… node tests/server/collab-audit.mjs <label> [name filter]`; `WIRE=1` prints every write each client
sends.

It ran against:
- main as one process;
- main as two processes behind the proxy (`HUB_BUS=postgres`, group commit on);
- lane H's server and client.

All three databases and servers were removed afterwards.

## What the original does, in short

- **Sync is per item, and an update is a diff of its data.** `items.sync` sends each changed item as
  `created`, `updated`, `moved` or `deleted` (`Vsb`, 192143). An `updated` change carries `qw(old, new)`
  (192117): a recursive map diff, `{:nw {key nested} :ow {key value} :pw [removed]}`. Sets are diffed as added
  and removed members; vectors and strings are replaced whole.
- **A remote update is applied as `rw(local, diff)`** (`Zsb`, 192181). So two people changing different keys of
  one object (its `:rect` and its `:style`, or `:rect :x` and `:rect :width`) both keep their change. The same
  key goes to the later write.
- **A move is its own change.** `moved` carries the parent; an `updated` never carries it. Renaming an item
  doesn't put back a parent it had before.
- **An update leaves a deleted item deleted.** Applying `updated` keeps `:deleted` unless the change says it
  undeletes (`Yxb`).
- **Undo applies diffs.** A checkpoint holds the diff of each change, and undo applies the inverse with `rw` to
  the item as it is now (`nfd`, 220236). It reverts only the keys my change touched.
- **Order keys** (`uni.core.vindex`, vectors of integers) have no site suffix, so two people can make the same
  key. For tree children (folders), the original resolves a collision when an item arrives (`u9b`/`Nsc` with
  `uOb`, 204031 and 208317): the item whose id sorts later moves after the other, and the new key is written
  back. Doc text keys (`uni.core.str-index`) do carry a site suffix (`"12/FLwm/"`); our port has it too
  (`str-index/key-between`).
- **What the bundle doesn't show:** what the hosted server does with a diff. The diff format is what lets it
  merge by key, and the client merges that way too.

## What we do today

- **Main writes whole items, and the server stores them whole.** The server keeps `data = EXCLUDED.data`, so the
  last whole write wins every key.
- **The client's `keep-local` drops a remote version of any item with an unacknowledged local change.** The
  local write then overwrites the remote change on the server.
- **One whole write carries several things at once:** the parent, the `:parent-object-id` (group membership)
  and the `:order`.
- **Lane H** writes a doc block's or board object's change as a diff against the version the server last sent
  (`:base`). The server merges diffs by key (`server/src/diff.rs`), and a remote version is merged under the
  local changes. Every other item type is still written whole.

## Results

Lost means someone's change is missing on the server and on every client at the end. Every scenario converged:
the clients and the server agreed every time, so the losses are silent rather than divergent.

| # | Scenario | Original | Main (8ea56a5) | Lane H | Data lost on main | Severity | Suggested fix |
|---|---|---|---|---|---|---|---|
| 1 | Two people move the same sticky | Later move wins `:rect`; converges | Later move wins; converges | Same | One move (same field, by design) | none | — |
| 2 | One moves a sticky while the other edits its text | Both kept (`:rect` vs `:content`) | **Move lost** (text kept) | Both kept | **yes** | high | Lane H's object diffs |
| 3 | One moves while the other recolors | Both kept | **Move lost** | Both kept | **yes** | high | Lane H |
| 4 | One moves while the other resizes (both in `:rect`) | Both kept (the diff recurses into `:rect`) | **Move lost** | Both kept | **yes** | high | Lane H (`:nw` recursion) |
| 5 | One types in a sticky for a second (a write every 100 ms) while the other moves it | Both kept | **Move lost**; the mover sees the note jump back | Both kept | **yes** | high | Lane H |
| 6 | Both edit the same sticky's text | Later write wins the block's `:content` | Later write wins | Same | One text (same key, as the original) | low | Same as the original; lane H's per-character `:nodes` only covers docs |
| 7 | One deletes a sticky while the other recolors it | Stays deleted (an update doesn't undelete) | **Comes back**: the recolor, a whole write without `deleted`, undeletes it on the server | Same as main | **yes**: the delete | medium | Server: a write without `deleted` shouldn't clear it unless the client says it restores (an explicit flag, like `Yxb`) |
| 8 | One groups two notes while the other moves one of them | Grouped and moved (`:parent-object-id` vs `:rect`) | **One of the two lost**: single server lost the grouping, the cluster lost the move | Both kept | **yes** | high | Lane H |
| 9 | One ungroups while the other moves a member | Ungrouped and moved | **Move lost** | Both kept | **yes** | high | Lane H |
| 10 | One moves a note (its connector re-routes) while the other recolors the connector | Both kept (`:path` vs `:style`) | Race: recolor lost in 1 of 4 single-server runs and in the cluster run | Both kept (4 of 4) | **yes** (sometimes) | high | Lane H |
| 11 | One deletes a note while the other edits its connector | The connector goes with the note, or loses that end, and stays so | Connector kept, **still attached to the deleted note** (the edit's whole write brings it back) | Same | **yes**: a dangling connector | medium | As 7 (no implicit undelete); and on arrival, detach connector ends whose object is deleted |
| 12 | Two add a child to the same mind map node at once | Same order key; resolved on arrival (`uOb`: the later id moves after, written back) | Both children get `:order [2]`; **one is left out of the z-order index on every client and on a fresh load** (`index-object` skips a taken key), so it isn't drawn | Same | **yes**: a node not drawn | high | Resolve collisions on arrival as `uOb` does (re-key by id, write back), in `board.state.sync/index-object` and `items.state.tree` |
| 13 | Two bring different objects to the front at once | Same: resolved by id | Both get the same key; **one isn't drawn** on every client and on a fresh load | Same | **yes**: an object not drawn | high | As 12 |
| 14 | Two add a note at the same moment | Same: resolved by id (the port's own `order-key` says `uOb/vOb`, but only for a local add) | Both `[2]`; **one isn't drawn** everywhere | Same | **yes**: a new object not drawn | **critical** (any two people adding at once) | As 12 |
| 15 | A table cell edit (board or doc table) | `:tb-head`/`:tb-row` are items like any other (inferred: they are items in the original's store) | **Never synced**: `:tb-row` and `:tb-head` are in neither the client's `writable-types` nor the server's `WRITABLE_TYPES`. A table's cell text stays in the browser that typed it; others and a reload don't see it | Same | **yes**: every cell edit | **critical** | Add `tb-head` and `tb-row` to both lists (with lane H, diffable: different cells of one row are different keys) |
| 16 | Changes to different fields of one task at once (title / colour / assignee) | Per-key diff: all kept | **Title lost** (the other's whole write won) | **Same as main**: `:task` isn't diffable in lane H | **yes** | high | Add `:task` (and `:comment`, `:file`, `:folder`) to lane H's `diffable-types` |
| 17 | Two comment on the same note at once | Each comment is its own item | Both kept | Same | no | — | — |
| 18 | Two react to the same comment at once, via MCP | Per-key diff of `:reactions :user-reactions` | **One reaction lost**: the server does a read-modify-write of the comment with no lock | Same | **yes** | medium | Server: apply reactions as a diff, or under the workspace's write lock |
| 19 | Two react in the app to the same comment at once | Per-key diff | **One reaction lost** (whole comment write) | Same (`:comment` isn't diffable) | **yes** | medium | As 16 |
| 20 | Two vote at once (3 votes each) | Votes counted on the server | All 6 counted (the voting service keeps one row per vote) | Same | no | — | — |
| 21 | One moves a board into a folder while the other renames it | `moved` and `updated` are separate: moved and renamed | **Rename lost** (the move's whole write won) | Same (`:file` isn't diffable; the parent travels with the data) | **yes** | high | Lane H for tree items, and the parent only written by a move |
| 22 | One moves a board into a folder the other is deleting (to the Trash) | The board goes into the folder in the Trash; restoring the folder brings it back | Same | Same | no (recoverable) | low | — |
| 23 | I move a note, someone recolors it, I undo | Inverse diff of my move: back in place, still recoloured | Back in place, **their colour gone** (undo writes the whole `before` snapshot) | Same | **yes** | high | Undo by diff: keep the diff of each change and apply its inverse to the item as it is now (`nfd`) |
| 24 | I recolor a note, someone moves it, I undo | My colour undone, their move kept | **Their move undone too** | Same | **yes** | high | As 23 |
| 25 | I change a note, someone resizes it, I undo | My change undone, their size kept | **Their size undone** | Same | **yes** | high | As 23 |
| 26 | One edits offline (the connection drops) while the other moves the same note; then the first reconnects | The offline change goes out as a diff: both kept | **Move lost** (the reconnect resends the whole item) | Both kept | **yes** | high | Lane H |

### Several processes, with group commit

All 26 scenarios were rerun against two processes behind the proxy, with `HUB_BUS=postgres` and group commit on.
- The results were the same, with the same losses. Every scenario converged, so no divergence came from the bus
  or from batching.
- Where whole writes race, the winner can differ from the single-process run. In scenario 8, the grouping won on
  the cluster and the move won on one process.
- Group commit doesn't change any outcome: it commits the same writes in the same order.

### Local editions (lane D)

`local.sync` merges per item against a base signature:
- When only one side changed an item since the base, that side's version wins.
- When both changed it, the **local version wins whole** and the server's goes into a conflict list (and the
  board's history). So nothing is lost outright, but it isn't merged either: the conflicting item comes back as
  one or the other until someone resolves it by hand.
- An edit beats a delete.
- The push is a whole-item write after the pull. A server change made between the pull and the push is
  overwritten: the same race as live sync.

This was found by reading the code; the desktop sync wasn't run.

## What it adds up to

1. **Silent loss of a whole object field is the common case on main.** Any two people touching one object
   within the 100 ms flush window lose one person's change (2–5, 8–10, 26). With a second of typing or
   dragging, the window covers the whole gesture (5). Lane H's object diffs fix all of these, and the audit
   confirms it.
2. **Lane H leaves out:**
   - tasks, comments and reactions, files and folders (16, 18, 19, 21): not in `diffable-types`;
   - delete versus edit (7, 11): a whole write undeletes;
   - order-key collisions (12–14);
   - tables (15);
   - undo (23–25).
3. **Critical, and independent of concurrency:**
   - Tables don't sync at all (15).
   - Two notes added at the same moment leave one undrawn for everyone, including on a fresh load (14), and
     likewise for mind map children and z-order (12, 13).

## Suggested order of fixes

1. **Tables:** add `tb-head` and `tb-row` to the writable types on both sides. This is a one-line fix per side,
   plus a test.
2. **Order-key collisions:** resolve them on arrival as the original does (`uOb`), in the board's z-index and the
   tree index, writing the new key back.
3. **Merge lane H**, with `diffable-types` widened to `:task`, `:comment`, `:file`, `:folder` and `:multipage`.
   Its collab interaction with rooms is being fixed.
4. **No implicit undelete:** a write without `deleted` shouldn't clear it; restoring says so.
5. **Undo by diff:** keep each change's diff and apply its inverse to the current item.
6. **Server-side reactions:** apply them as a diff, or under the workspace lock, instead of a read-modify-write.

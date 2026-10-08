# The doc editor's text model and how it is synced

Research for the question: why does the original store a doc block's text as one entry per character, and
what does our port lose by editing assembled `:content` instead? Sources are the recovered bundle
(`src/recovered/main.js`, line numbers below) and our own code.

## What the original does

**Storage.** A block is an item (`:item-type :block`) whose `:data :nodes` is a sorted map, one entry per
character under a fractional key (`"12/FLwm/"`: an index string from `uni.core.str-index` plus a site tag).
Marks are pairs of entries (open `{:tag :b :dep id}`, close `{... :close id}`). `page.model` documents the
format and our port reproduces it.

**Editor positions are node keys.** A position is `[block-id node-key]` (`ri`/`si`/`ti`, 169838-169849;
`Gy(editor, [block key])` reads the node at a position, 193945). A caret or selection therefore names the
entry it is on, not a character offset. A remote insert before it adds entries with other keys and leaves
the caret on the same entry.

**`editor.core.model.operations` is not a sync log.** Its multimethod `apply-operation` (435349) handles
`[:insert-block ..]`, `[:insert-text ..]` (`w_b`, which also turns `:emoji:` shortcodes into emoji nodes,
435380), `[:new-line ..]` etc. They are the steps a paste or an HTML import is turned into
(`editor.core.model.html/form->ops`, 435435), and `ops-postprocess` (200587) is a list kept on the editor
that those steps leave for after the paste. Nothing in them is sent to the server. So the theory's
"emits node ops" half is refuted: the editor edits nodes directly and produces new node maps.

**Sync sends per-item data diffs.** `items.sync` (`/api/items.sync`, 212028) sends, for each changed item, a
change of kind `created`, `updated`, `deleted` or `moved` (`Vsb`, 192143; `Zsb`, 192166). An `updated` change
carries `:data` as a diff, not the new data: `qw(old, new)` (192117) is a recursive map diff, `{:nw
{key nested-diff} :ow {key replacement} pw [removed keys]}` (`Urb`, 192089; sets diff as added and removed),
and `rw(data, diff)` (192126) applies one. For a block, only the character entries added or removed since the
last acknowledged copy are in the diff: the diff of `:nodes` is a key-wise insert and delete.

**Remote changes are applied as diffs too.** A remote `updated` change is applied to the local item with
`rw(local-data, diff)` (192181), so a remote insert is merged into the local node map instead of replacing
the item. Items with local unacknowledged changes are rebased by the sync state (`stag`, `sync-remote-stag`).
What the hosted server does with a diff is not in the bundle. The diff format is what lets it merge by key,
and the client side does.

**Board objects.** An object's text is `:content` hiccup, stored whole (see the fixtures). The sync diff is
still per item, but nothing is merged inside the text. That matches "one person edits an object's text at a
time".

## What our port does

- The editor edits assembled `:content`; on save `page.model/tokens->nodes` diffs it against the block's old
  nodes. Keys of unchanged text are kept, new text gets keys between its neighbours' (so the node keys are
  the original's, and a per-key diff would be small).
- But the sync sends the **whole block item**, and the server stores it with `data = EXCLUDED.data` in
  `server/src/items.rs`: the transit text is opaque to it. A newer write replaces an older one.
- `items.realtime.state/keep-local` drops a remote version of any item with a local pending or in-flight
  change (the local one wins), and `apply-remote-items` otherwise replaces the local block outright.
- Editor selection is `[block-id char-offset]`. Presence carets are sent as `[block offset]`
  (`editor.multiplayer`). After a remote replacement of the block, offsets mean something else.

## Results on our port (tests/server/doc-concurrent.mjs, Alice and Bob in one doc)

Run against this branch (main 96b1ca2 plus lane H). Three clients' worth of cases; "expected" is what the
original's key-wise merge gives. All eight fail.

| Case | Expected | Observed |
|---|---|---|
| Different spots: Alice types `AAAA` at the start of "Hello world", Bob `BBBB` at the end, together | `AAAAHello worldBBBB` on both and on the server | Alice, Bob and the server: `Hello worldBBBB`. Alice's four characters are gone |
| Same spot: both at the end of "Same", `1111` and `2222` together | "Same" + the eight characters in one shared order | all three: `Same2222`. Alice's `1111` is gone |
| Remote typing before my caret: Bob's caret after "Hello", Alice types `>>> ` at the start, then Bob types `X` | `>>> HelloX world` | `X>>> Hello world`. Bob's caret was reset to offset 1 (expected 9) when Alice's version replaced the block |
| Bold mark: "two" bold in "one two three"; Bob types `__` inside it, Alice `!!` at the end, together | `one tw__o three!!`, "two" bold | `one tw__o three` on both, bold `tw__o`. The mark survives (Bob's write carried it), Alice's `!!` is gone |
| Comment anchor: "text" marked in "anchor text here"; Bob types `>>` at the start, Alice `!!` at the end, together | `>>anchor text here!!`, "text" still marked | `>>anchor text here`, "text" marked. Alice's `!!` is gone (when the two writes are not simultaneous, the anchor survives) |
| Presence caret: Alice's caret after "Hello", Bob types `>>>>` before it | Alice's caret after ">>>>Hello" (offset 9), drawn there for Bob | Alice's own caret at 0, Bob draws it at 0 (the replacement reset the caret) |
| Undo, alone (control) | typing `AAA` is taken back: `Base` | the whole paragraph is gone: in a doc, undo takes the block's creation and its typing as one step however long the pause. This is a gap of its own, not about co-editing |
| Undo, with Bob typing `BBB` meanwhile | `BBBBase` | blank doc on both (same granularity problem, so this case can't judge "only my own" until that is fixed) |

What this says:
- **Confirmed:** one person's typing is lost whenever two write one block at once, both when they hit
  different spots and the same spot. The last write wins whole. The theory holds for the data.
- **Confirmed, and worse than predicted:** the local editor's caret does not drift, it is reset to the
  start (or offset 1) when a remote version of its block arrives, and presence carets follow it there.
- Marks and comment anchors are safe only because the winning version carried them; a concurrent mark
  edit by the loser is lost.
- Undo needs its own work (coalescing per typed run), separately from this.

## Plan

Only what the tests show failing, in the original's design: a per-key patch (inserts as a union, deletes as
tombstones or removed keys) in sync out and in; the server applies it to the stored item; the editor
anchors its selection and presence carets to node keys. Docs only.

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

## Predicted failures (tested in `tests/server/doc-concurrent.mjs`)

1. Two people typing in one paragraph at once: the later write replaces the earlier, so one person's
   characters are lost (or, with `keep-local`, the remote ones never arrive until the local write is acked and
   then are overwritten).
2. The local caret is a char offset, so a remote insert before it shifts the text under the caret.
3. Comment anchors and marks are entries of the block; they survive only if the block item survives.
4. Presence carets drift as offsets.
5. Undo restores a whole earlier block version, including the other person's text.

## Plan

Only what the tests show failing, in the original's design: a per-key patch (inserts as a union, deletes as
tombstones or removed keys) in sync out and in; the server applies it to the stored item; the editor
anchors its selection and presence carets to node keys. Docs only.

# Semantic audit: where the port looks the same but differs in data or meaning

Scope: one user on one board or doc (lane Q has concurrency, lane S the server, lane H the doc
editor's text model). Written 2026-10-08 from the latest main (8ea56a5). Nothing here is fixed yet;
this is the list to fix from.

How to read it. **Cosmetic** means nothing else reads the difference (another feature, an export or
import, the original's own app, the MCP). **Semantic** means something does, or a person sees a different
result. Severity is high (data lost or wrong, or a feature that does not work), medium (a visible or
interoperability difference) or low (a corner, or only a mismatch of stored shape). The *check* column
names the port-only scenario that shows it (they run with `node parity/port-only.mjs --only <n>` and
**fail on purpose** while the finding stands).

## Method and what it covers

- **Doc channel (item 1).** `parity/doc-audit.mjs` plays the parity scenarios against the reference and the
  port with pictures and DOM off (quicker) and keeps both persisted documents, normalized as the parity
  runner does; `parity/doc-audit-report.mjs` groups the differences per object type and key path: keys only
  the reference stores, keys only the port stores, and keys both store with another kind of value (integer or
  fraction, keyword or string) or another value. The machine ran each scenario in about three minutes, so the
  run was stopped at **73 of the 199 scenarios that observe the document** (145 checkpoints), picked in a fixed
  scattered order so every kind of scenario was met: shapes, notes, text, stacks and cards, frames, freehand,
  connectors, mind maps, wireframes, tables on boards and in docs, doc headings and quotes, the editor's menus,
  comments, images, folders, trash and the command menu. Finish the rest with
  `node parity/doc-audit.mjs --part 0/3` (and 1/3, 2/3), then `node parity/doc-audit-report.mjs`.
  The doc's per-character nodes (`:nodes`, keyed by site ids) are left to lane H.
- **Value formats.** Across the 145 checkpoints only two kinds of difference in the *kind* of a value turned
  up: integer against fraction (D5) and a list against a string in a table cell (D9). No keyword/string,
  uuid, date or unit differences. Ids, `:order` vectors, `:v 91`, `:created` forms and the fractional-index
  *shape* (`12/<site>/`) agree; the index *values* do not (D1).
- **Undo** (item 2), **round trips** (item 4) and **time** (item 6) were read against the original's code and
  tried in the browser against the reference where a reference could show it (`ud.mjs`-style sequences,
  clipboard types). **History** (item 3) can only be read: the local reference has no log.
- The audit found **no stale derived data** (item 5): rects, text-rects, content-rects and gfx of every type
  sampled equal the reference's after the same edits, apart from the entries below.

## Summary

| Id | Finding | Kind | Severity | Check |
|---|---|---|---|---|
| D1 | Block `:idx` values are other strings than the original's | semantic | medium | none (needs the original app) |
| D2 | Paste style does not save the board's default style | semantic | medium | 721 B1 |
| D3 | Objects get `:only-block-tag :p` and `:marks #{}` the original lacks | cosmetic | low | none |
| D4 | A code object stores `:gfx` (absolute) where the original stores `:rgfx` (relative), and no `:ideal-size` | semantic | low | none |
| D5 | Freehand rects after an erase are fractions, the original rounds | semantic | low | none |
| D6 | A duplicated card is not titled "(copy)"; Enter in a card puts the caret at the start; no import markers | semantic | medium | 721 B3 |
| D7 | The alt-arrow copy gets a z-order below its source | semantic | medium | 722 B2 |
| D8 | A table being edited keeps `:edit-cell` and a `:content` copy in its saved data | semantic | medium | none |
| D9 | A table cell's marks are written differently (bold on a caret) | semantic | low | none |
| D10 | A pasted link in a text object has no hitbox | semantic | medium | none |
| D11 | Stack, w-tabs and notes' gfx structure differ (svg/defs wrapper, icon `<use>`) | cosmetic | low | none |
| I1 | A drag that starts 4px inside an edge resizes; the original moves | semantic (interaction) | medium | 721 B4 |
| U1 | Undo: same steps, same tombstones; one docstring is wrong | cosmetic | low | none |
| U2 | Table undo is the board's checkpoint, not cell by cell | semantic (unverified) | low | none |
| H1 | History: the log is per items write; restore is per object | semantic (unverified) | medium | none |
| R1 | Markdown export writes every code line as its own fence | semantic | medium | 720 M1 |
| R2 | Markdown: callouts, dividers, toggles and underline do not survive | semantic | medium | 720 M2, M3, M5, M6 |
| R3 | Markdown: `*`, `_` and other signs in text are not escaped | semantic | high | 720 M4 |
| R4 | Mermaid: shapes that share brackets come back as another shape; layout replaces positions | semantic | medium | none |
| R5 | `.boards`: round trip keeps data, drops updated, history and viewport | semantic | low | `tests/desktop/roundtrip.mjs` passes |
| R6 | Copy and paste of board objects is not in the original's clipboard format | semantic | medium | 722 C1 |
| T1 | `updated` and `updated-by` are never set, so Modified and By show the creation | semantic | high | none |
| T2 | Client and server clocks both stamp items | semantic | low | none |

## 1. Doc channel: keys, values, order

**D1. Block `:idx` values.** Evidence: `305-new-doc` (`"1/<site>/"` and `"011/<site>/"` in the reference,
`"12/<site>/"` and `"13/<site>/"` in the port), 5 scenarios and 37 blocks; `511-doc-table-edit`
(`"012/…"` against `"1211/…"`). The shape (`value/site/`) is the same, the fractional-index alphabet and
first values are not. Ordering inside the port is consistent, so nothing breaks alone. Semantic where the
original's app (or a future export to it) meets keys it did not make: it may order or insert between them
differently. Severity medium. Fix: take the original's index generator (the doc `idx` allocation in
editor.core.model, the one `#AVLMap` keys come from) instead of ours; lane H owns the doc side.

**D2. Default style is not saved by Paste style.** Evidence: `105-paste-style`, checkpoints `menu` and
`pasted`: the reference's board file has `:default-style {[:shape :rect] {:style {:color :blue :deco
:outline}}}`, the port's has none. The original's paste-style (main.js:310071, `CPg` then `P0d`) saves the
default style of the pasted object's kind; ours does not call `save-default-style`
(src/cljs/board/object/state/default_style.cljs:19; its callers are the keyboard and context menu "set as
default" only). Effect: the next shape of that kind starts blue in the original, plain in the port. Semantic,
medium. Fix: call `board.object.state.default-style/save-default-style` from the paste-style paths
(Ctrl+Alt+V and the menu item). Check: 721 B1.

**D3. Extra keys.** Evidence: `:only-block-tag :p` on simple notes and stack cards in 22 scenarios, `:marks
#{}` on stack cards, a null `:hitboxes` and `:ref-item-deps` on tables, `:tags []` on task refs. The
original app ignores unknown keys it does not use; the MCP and the export carry them. Cosmetic, low. Fix: stop
writing them where the original has none (only-block-tag is the editor's restriction: derive it at load).

**D4. Code object.** Evidence: the two builds' data keys for a code object (an explore run, not a parity
scenario): reference `content hitboxes ideal-size object-type order rect ref-item-deps rgfx style text-rect
v`; port `content gfx hitboxes marks object-type only-block-tag order rect ref-item-deps style text-rect v`.
The original draws a code object from `:rgfx` (relative to its rect, so a move writes nothing) and keeps its
`:ideal-size`; the port stores `:gfx` in board coordinates, so a move rewrites it
(board.object.model.move/translate-object, `translate-gfx`) and the original's app, reading our file,
finds no `:rgfx`. Semantic, low (the original re-renders on load). Fix: render code objects to `:rgfx` as the
text objects of the original do, and keep `:ideal-size`.

**D5. Freehand after an erase.** Evidence: `347-eraser`, `cut` and `deleted`: rect 56 x 8 at 444, 348 in the
reference, 55.06 x 7.13 at 444.87, 348.94 in the port; the path data after the cut differs in its tail.
Integer against fraction on `:rect` (the only kind difference in the sample). The rect is what hit-testing,
selection and export use, so the box is a fraction of a unit smaller. Semantic, low. Fix: round the rect of a
freehand stroke after an erase as the reference does (find where the cut result's bounds are taken).

**D6. Duplicated card.** Evidence: `490-card-duplicate`: the reference's copy has the title "Original (copy)"
and, once Enter and " (copy)" are typed, " (copy)" (Enter selects the title, the typing replaces it); the
port's copy keeps "Original" and ends as " (copy)Original" (the caret goes to the start). The reference's
copy also carries `:backend-import-id`, `:backend-import-job-id`, `:backend-import-root? true`,
`:follower-ids`, `:copied-nodes` and `:hitboxes`, and its `:order` is -1 where ours is 0 and 1. Semantic,
medium (a visible title). Fix: suffix " (copy)" on duplicate, select the title on Enter, write the import markers
the original's server-side import reads. Check: 721 B3.

**D7. Alt-arrow copy z-order.** Evidence: `22-shape-alt-arrows` (and the connector's `:order`, 3 against 2):
the reference orders source 1, copy 2, connector 3; the port 1, 0, 2. The copy lies under its source. Visible
when shapes overlap. Semantic, medium. Fix: give the alt-arrow copy (and the connector) the next order above
the highest (board.keyboard alt-arrows / `board.object.state.add`). Check: 722 B2.

**D8. Edit state saved in a table.** Evidence: `452-table-edit` (typed) and `506-table-format`
(formatted-other): the port's saved table has `:edit-cell [row col]` and a `:content` map of the cell's blocks
(board.table.edit, edit.cljs:33-46: they are set on the table object while its cell is open); the reference's
saved table has neither at those moments. They sync to others and into exports, so a second person sees a cell
as being edited and an export holds a stale copy of the text. Semantic, medium. Fix: keep the edit state in the
transient layer (`board.object.state.transient`) or drop it when the checkpoint closes.

**D9. Table cell marks.** Evidence: `506-table-format` (formatted): after Bold on a cell with the caret in it
the reference's cell content is `["Bod" [:b] "y"]`, the port's `["Body"]`; `489-table-copy` has the cells' block
ids and idx swapped between rows and the reference's copy holds one more, empty, row. Semantic, low (text
formatting of a cell with a caret, and a quirk of the original's copy). Fix: apply Bold to the cell's caret
state as the original does; the extra row is probably not worth copying.

**D10. Link hitboxes.** Evidence: `132-paste-markdown-board`: the pasted text's reference `:hitboxes` has one
`:a` box (`https://d.com`, 35.5 x 18 at 836.8, 479); the port's `:hitboxes` is null. If the board finds links
by the stored hitboxes, a link in a pasted text can't be clicked from the board. Semantic, medium, not tried
by hand. Fix: store link hitboxes in the render of text objects (board.object.render) or find links from the
rendered text.

**D11. Gfx shape.** Evidence: `417-stack-move-card` (the reference wraps the gradient in `:svg`, the port
starts at `:defs`), `379-wireframe-components-more` (the port's w-tabs gfx has an extra icon group), star and
cloud spikes (random per shape in both builds), `466-edit-color-theme-save` (`:fade-fill` follows the new theme
at once in the port, only after Save in the reference). Cosmetic, low.

**I1. Edge hit area.** Evidence: dragging a note from 4px inside its left edge, halfway down: the reference
moves it by the drag, the port resizes it to 144 wide (`ud.mjs`-style run, check 721 B4). Looks the same,
different result. Semantic, medium. Fix: shrink the port's edge handles' hit area to the original's
(board.movable.views.selection, `edge-handle`, `handles`).

## 2. Undo and redo

**U1. Boards.** Verified with the same sequence on both builds (place a note, move it, undo three times, redo
twice): the step contents, the order and the tombstones are identical, including that undoing a creation leaves
the item with `:deleted` (the original does too: the reference shows `(DELETED)` after the second undo). The
stack depth (32) and the squash-on-undo match the original's `XKc`/`UVc` (main.js:210469). The docstring of
`board.undo.state/undo` saying the original removes the object is wrong; correct it. Cosmetic, low.

**U2. Tables.** The original keeps the cells' changes (`cell-changes`) and undoes them cell by cell
(board.table.undo.state docstring); the port closes the board's checkpoint when a cell is left, so one step may
hold more or fewer cells than the original's. Not run against the reference (needs table scenarios with
several cells and undo; add to doc-audit). Semantic, low, unverified.

## 3. History and the time machine

**H1.** The log is the server's `item_log`, written with every items write
(server/src/items.rs:225); the original's `items.list-log` is the same shape (board.history.state docstring).
A step is one sync batch, not one user action, so a burst of typing or a drag is one entry. Restore
(board.history.restore/restore-snapshot) saves each differing object as the snapshot had it with `:deleted
false`, deletes the rest, and is one undo step; the original's restore (main.js:265754 `IYe`) is not compared
line by line. Retention (`ITEM_LOG_RETENTION_DAYS`) keeps the newest version of every item (items.rs:287) so
a restore past the window shows the board as the oldest kept versions, not as it was. The local app has no
log (`:unavailable?`). Semantic, medium, unverified: it needs a server run against the reference's history,
which the local reference cannot show. Fix: add a server scenario comparing the log after a drag, a typed
text and a delete, and a restore.

## 4. Round trips

**R1.** `blocks->markdown` (editor/core/model/ser/markdown.cljs:65) writes a fence for each code block, so
three code lines come out as three fenced blocks (6 fence lines); the original groups the run
(`tEb`, main.js:195357, which writes a group once). Check 720 M1.

**R2.** What comes back from `parse-blocks` (mrkdwn.cljs): a callout is a quote (`:callout-level 0`,
`:quote-level 1`), a divider is the paragraph `---`, a toggle list is a bullet, underline and color marks are
written as plain text. Checks 720 M2, M3, M5, M6. The original's reader and writer were not compared mark by
mark; they are the places to look (`vEb`, main.js:195388).

**R3.** Text with `*`, `_`, backticks or brackets is written unescaped, so `2 * 3 * 4` reads back with italic
in the middle (check 720 M4). High because plain text changes meaning on import. Fix: escape the signs in
`leaves->markdown`.

**R4.** `brackets` (board/mermaid/export.cljs:36): `:ellipse` and `:cloud` share `(( ))`, `:star` and
`:hexagon` share `{{ }}`, `:triangle` and `:diamond` share `{ }`; the import reads them as ellipse, hexagon and
diamond. Every imported connector is an elbow (import.cljs:169), positions are the layout's, ids and text
styles are not kept. The table is the original's (`W8e`), so this is inherent to the format; worth saying in the
UI. Medium.

**R5.** `.boards` (local/boards_file.cljs, tests/desktop/roundtrip.mjs passes: objects, data, connector ends,
images). Kept: items, data, `created`, assets. Dropped: `updated`, the history, the viewport and favorites
(user items), and the trash and deleted items (content-items). The import swaps every uuid in the text,
including one typed into a note (`remap`), and leaves links to items outside the file alone. Low.

**R6.** Board copy writes `<span data-boards-objects="…transit…">` with `text/plain`; the original writes
`text/html` with `data-whi-clipboard` holding the objects as EDN (explore run on both builds; the table paste
in board/table/clipboard.cljs does read `data-whi-clipboard`, the object paste does not). Copying between the
original and the port moves text only, not objects, in both directions. Medium. Fix: write and read the
original's attribute and EDN beside ours. Check 722 C1.

## 5. Derived data

Rects, text-rects, content-rects, hitboxes and gfx matched the reference in all the sampled scenarios, after
moves, resizes, typing, undo, and theme edits (D11 aside), so no staleness was found. Differences: D3 (nulls),
D4 (`:gfx` against `:rgfx`), D8 (edit state), D10 (link hitboxes), D11 (shape of gfx). Not sampled: images
(only `703-image-controls`, `430`, `463`, which matched), mind maps beyond four scenarios, comments, voting,
timers.

## 6. Time

**T1.** Nothing sets `:data :updated` or `:data :updated-by`, and `items.sync.wire/wire->item` drops the
server's `updated` column, so the folder grid's Modified and By columns, "Sort by date modified" and "by
modifier" (folder/views/grid.cljs:56-62) and the item info (items/views/titlebar/actions_menu.cljs:494-499)
fall back to the creation time and author. The original reads the same keys. Semantic, high for server
editions (the local reference has none either). Fix: put the wire `updated` (and the writer's id) on the item
in `wire->item` and read it there; lane S.

**T2.** `:created` (objects) and `:deleted` come from the browser's clock (app.transit/now, undo.cljs:83),
`updated` and the log time from the server's (`now()`, items.rs:219). Trash ("Deleted 4 days ago",
items/removed/views.cljs:71) compares the browser's clock with a client stamp, the retention job the server's
with a server stamp; a skewed laptop mislabels both. The time-zone offset the app reports is the browser's
`getTimezoneOffset()*60` and the server negates it (notify_mail.rs:433): consistent. Low. Fix: let the server
stamp `created` and `deleted` on write.

## What to do first

1. R3 (escape markdown), T1 (the updated stamp), D2, D6, D7 and I1 are one-file fixes with a check each.
2. R6 (the clipboard format) and D1 (the idx generator) are the two that decide whether the port and the
   original can ever share data; decide them before more is built on top.
3. Run `doc-audit` over the remaining 126 scenarios and read the report for the types this sample did not
   reach; extend 720 to Mermaid and `.boards` through the UI once the above are fixed.

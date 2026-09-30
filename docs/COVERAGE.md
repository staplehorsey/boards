# Coverage inventory

What the original board editor lets a person do, collected from the recovered bundle, with the parity scenario
that exercises each behavior. The parity score only measures what a scenario drives, so a behavior without a
scenario has no measured parity, however complete it looks. Add a scenario before or with each port, and keep
this list current.

Sources: pri-tool registrations (`board.tool.state/pri-tool`), object types (`:object-type` values), keyboard
modes (`xV` methods, main.js:490986+), hooks (`ds`), and behavior found by driving the reference with
`parity/explore.mjs` (it prints the saved objects after each step).

Status: **ported** (scenario passes ≥ 90%), **partial**, **not started**.

## Tools (toolbar, `pri-tool`)

| Tool | Shortcut | Scenario | Status |
|---|---|---|---|
| Select / Pan | esc / space | 04, 05 | partial (buttons only) |
| Diagram shapes (rect, ellipse, diamond… via `v2f`) | s | 09, 10, 15 | not started |
| Sticky note | n | 04 | partial (tool selection) |
| Mind map | m | 13 | not started |
| Connector (elbow / straight) | c | 09, 16 | not started |
| Text | t | 12 | not started |
| Icon (icon picker) | x | — | not started |
| Link | k | — | not started |
| Freehand pen / marker | h / shift-h | 14 | not started |
| Section (frame) | . | 11 | not started |
| Template browser | defmod-alt-t | — | not started (template service) |
| All tools (add menu) | / | — | not started |
| Image import | i | — | not started (needs `/local/assets/`) |
| Other tools: table (`fresh-table`), stack, note, task, timer, voting, comment, sequence diagram, wireframe elements (`w-*`), attachment/video | — | — | not started |

## Object types (`:object-type`)

shape, simple-note, text, connector, frame (section), mindmap, freehand, icon, link, group, code, fresh-table,
stack, note, task, attachment, sequence-diagram / sd-actor, and the wireframe set (w-shape, w-icon, w-tabs,
w-slider, w-lorem, w-input, w-group, w-divider, w-cross, w-button, w-annotation, w-tooltip, w-toggle, w-tag,
w-pattern, w-overlay, w-dropdown). Rendering from stored `:gfx` covers most of them (02-boot-fixture draws
sticky, shape and text); creating and editing each is per type.

## Editing behaviors (the nuance)

Observed in the reference with `parity/explore.mjs`:

| Behavior | Where in the original | Scenario | Status |
|---|---|---|---|
| New objects snap to the 12px grid (a drag from y=400 gives y=348 on screen offset 48) | board.movable.views.add, grid | 09 | not started |
| A shape drawn around existing shapes adopts them: they get its id as `:parent-object-id` and draw above it | board.object.state.upd/sync-parent, board.parent.state.index | 10 | not started |
| A section drawn around objects adopts them the same way (including connectors) | board.frame.*, sync-parent | 11 | not started |
| A connector dragged from one shape to another attaches to both; moving a shape moves the endpoint | board.connector.state.* | 09, 15 | not started |
| Deleting a shape deletes the connectors attached to it | board.object.state.del/on-object-deleted hooks | 16 | not started |
| Arrow keys nudge the selection 12px (shift: large step, defmod: 1px); with nothing selected they pan | kb-mode/board | 15 | not started |
| alt-] / alt-[ bring to front / send to back; defmod-alt-] / [ one step | kb-mode/board | 15 | not started |
| Undo restores deletes and z-order changes together (one checkpoint) | board.undo.* | 16 | not started |
| Enter / defmod-r edits the selected object's text | kb-mode/board | — | not started |
| defmod-a selects all objects | kb-mode/board | 17 | not started |
| defmod-shift-g ungroups; grouping from the context bar | board.group.state.upd | — | not started |
| defmod-shift-d saves the selection's style as the default for new objects | board.object.state.default-style | — | not started |
| defmod-shift-arrows resize the selection | kb-mode/board | — | not started |
| alt-arrows on a shape add a connected shape in that direction | kb-mode/flowchart | — | not started |
| alt-arrows on a sticky add a sticky in that direction | kb-mode/simple-note | — | not started |
| Mind map keyboard: add child / sibling, collapse, move | kb-mode/mindmap, board.mindmap.* | 13 | not started |
| shift-alt-v / shift-alt-h reorient a mind map (top-down / left-right) | kb-mode/board | — | not started |
| Mode shortcuts q / w / shift-c switch the toolbar mode | kb-mode/board | 18 | partial (other modes' toolbars not ported) |
| Tool shortcuts (n, t, c, m, h, ., /, s, r, x) select tools | kb-mode/board, kb-mode/flowchart-tool | 18 | partial (red.keyboard, board.keyboard) |
| Context bar on selection: text, shape type, color, fill style, border, opacity, links, rotate, duplicate, comment, more | board.contextbar.* | 19 | not started |
| Copy / paste / duplicate, including images and between boards | board.clipboard.* | — | not started |
| Drag a tool from the toolbar onto the board | board.movable.views.add | — | not started |
| Resize and rotate handles; aspect-locked shapes | board.resize.state | — | not started |
| Multi-select (shift-click, drag marquee) and the selection outline | board.selection.* | 05 | not started |
| Hover highlights of a would-be parent while moving objects | board.object.state.moving/move-highlight-parent-ids | — | not started |
| Presentation mode, time machine, comments, reactions, voting, timer | board.present.*, board.history.*, common.comment.* | — | out of scope for now (see §5 of REIMPLEMENTATION.md) |

## Library and chrome

| Surface | Scenario | Status |
|---|---|---|
| App frame, navbar tree, Trash, create button, resize handle | 01, 02 | ported |
| Board titlebar (breadcrumbs, title, More, Export, Present, Search) | 02, 08 | ported (menus not started) |
| Action bar (undo/redo, time machine, zoom, command menu, help) | 07 | ported (menus not started) |
| Toolbar and mode switcher | 02, 04 | ported (flowchart mode) |
| Rename a board from the title | 08 | not started |
| Folder page (My boards grid) | 03 | partial |
| Create-new modal, move/copy, trash and restore | — | not started |
| Export and backups | — | backups ported (no scenario) |

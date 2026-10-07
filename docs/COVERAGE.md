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
| Select / Pan | esc / space | 04, 05 | ported (selection, marquee, space/middle-button pan) |
| Diagram shapes (rect, ellipse, diamond… via `v2f`) | s, r, o, d, u, p, g, f, y, b | 09, 10, 15, 28, 29, 31, 61 | partial (rect, ellipse, diamond, pill, parallelograms, trapezoids, triangle, hexagon, cylinder and bracket outlines (the bracket silver and unfilled), with every shape's placement size (Tsf) and text boxes; the shape tool's picker column with every shape's icon, and the toolbar's icon of the picked shape; cloud, star, divider, annotation, actor, code, cross and table objects, hit-test outline paths, rotating shape tools and the e/l/j/v/a shortcuts aren't ported) |
| Sticky note | n | 04, 18 | ported (colors, placement with its size label, text) |
| Mind map | m | 13, 26, 66, 80–84 | partial (roots, child nodes (Tab), siblings (defmod-enter) and parents, the horizontal and vertical layouts (the root's bar switches them, sides and text following), branch colors and curvy lines, navigation and deleting subtrees; collapsing (80), angular lines on horizontal maps (81), branches on a root's left side (82) and above a vertical root (83), angular lines on vertical maps (84)) |
| Connector (elbow / straight) | c (again: toggle straight) | 09, 16, 30, 62, 63, 77, 78, 85 | partial (a selected connector's end handles drag its ends onto other spots or objects, Delete with an end selected removes the connector (it has no waypoints), and the middle run of a three-run elbow drags to a pinned, grid-snapped spot (no waypoints or other runs); elbow and straight between object centres, the mode saved in the user settings item; each end's endpoint (arrow, circle, diamond, fork and the four crow's feet, zero-* masking the line) from the bar's endpoint menus; the toolbar icon follows the mode and the tool shows its Elbow/Straight submenu; a selected connector shows its dashed untrimmed ends, its path and anchor handles; no dragging anchors or segments, waypoints, labels, curves, edge anchors or filled endpoints) |
| Text | t | 12 | ported (single-line typing; no rich text) |
| Icon (icon picker) | x | — | not started |
| Link | k | — | not started |
| Freehand pen / marker | h / shift-h | 14, 57, 58, 69, 71 | partial (pen and marker strokes; the toolbar picks the pen, highlighter, eraser and selector, the pen's thin or thick stroke and a color (from the used colors or the color picker menu), and toggles shape detection; a selected stroke resizes freely, scaling its path, and its bar sets the color and kind (thin, thick, highlighter); no custom colors, lasso, eraser, shape detection or marker opacity) |
| Section (frame) | . | 11 | ported (adopts enclosed objects) |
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
| New objects snap to the 12px grid (a drag from y=400 gives y=348 on screen offset 48) | board.movable.views.add, grid | 09 | ported |
| A shape drawn around existing shapes adopts them: they get its id as `:parent-object-id` and draw above it | board.object.state.upd/sync-parent, board.parent.state.index | 10 | ported (simple containment) |
| A section drawn around objects adopts them the same way (including connectors) | board.frame.*, sync-parent | 11 | ported |
| A connector dragged from one shape to another attaches to both; moving or resizing a shape re-routes it (the elbow bends halfway between where it leaves each shape, the label anchor halfway along the drawn line) | board.connector.state.*, board.resize.state (O9e) | 09, 15, 32 | ported |
| Deleting a shape deletes the connectors attached to it | board.object.state.del/on-object-deleted hooks | 16 | ported |
| Arrow keys nudge the selection 12px (shift: large step, defmod: 1px); with nothing selected they pan | kb-mode/board | 15 | ported |
| alt-] / alt-[ bring to front / send to back; defmod-alt-] / [ one step | kb-mode/board | 15 | ported |
| Undo restores deletes and z-order changes together (one checkpoint) | board.undo.* | 16 | ported |
| Enter / defmod-r edits the selected object's text, all of it selected; typing replaces it | kb-mode/board (rVg/pVg) | 19 | ported (not groups, stacks or tables) |
| defmod-a selects all objects | kb-mode/board | 17 | ported |
| defmod-shift-g ungroups; grouping from the context bar | board.group.state.upd | — | not started |
| defmod-shift-d saves the selection's style as the default for new objects; new objects take it | board.object.state.create, board.object.model.default-style | 20 | ported (marks aren't applied to new text yet) |
| defmod-shift-arrows resize the selection by a grid step (right/down grow, left/up shrink, keeping the top left); presses before the event runs resize from the same size | kb-mode/board (sTg), board.resize.state/resize-objects-inplace | 25 | ported (no aspect locking or per-type rules) |
| alt-arrows on a shape add a copy in that direction joined by an elbow connector (or join a shape already there; step aside past one already joined) | kb-mode/flowchart (MZg, t1d/k1d, OLg) | 22 | ported, also from the diagram quick-add arrows (23) (not growing the section or dragging a connector out of an arrow) |
| Quick-add from a shape in a section grows the section to take the copy (24px past it) when that takes in nothing else; the copy and its connector join the section | board.quickadd.state/try-to-expand-section (C1d), board.simple-note.state (FVg, D3d) | 38, 39 | ported (also from stickies' alt-arrows, whose new sticky skips past its own section and joins it) |
| Clicking hits children above their parents (a shape in a section, not the section) | board.hover.state/objects-at (I7b order) | 38 | partial (outline hit tests) |
| A section is picked by its label (and grip) above it; Enter edits its name in a box over the label (the frame-label editor), saved as the section's :text, with the label growing to fit; the section bar stays up (Finish renaming) | board.editor.views, editor.core.views.input/editable, board.contextbar.state/input-contextbar (T9) | 40 | ported (the canvas draws the name as a fixed-size label, KXh; the hover grip isn't drawn) |
| A sticky placed on a section stays outside it | board.placeholder.state | 37 | ported |
| alt-arrows on a sticky add a sticky in that direction (skipping past objects in the way) and edit it | kb-mode/simple-note (KVg/FVg, add-new-note) | 21 | ported (not growing the section it's in) |
| Mind map keyboard: Tab adds a child and defmod-enter a sibling above (editing or selected); delete removes a node with its subtree and selects the closest node; the map re-lays out on every change | board.mindmap.state (y0g, Bof, kof), board.mindmap.views.interactions (Y0g, X0g), board.mindmap.layout | 26, 50–54, 56, 80 | partial (Enter while editing adds a sibling below, defmod-/ collapses, arrows move between nodes, shift-tab to the parent, defmod-d copies a node with its subtree (a root, the whole map), alt-enter adds a parent (a new root on the root), shift-f12 re-lays out, a branch color reaches its subtree; a selected node shows add-child and add-sibling buttons and no resize handles, and branches get the line and color controls; other layouts and the branch palette not started) |
| shift-alt-v / shift-alt-h auto-layout the selected diagram (top to bottom / left to right) | kb-mode/board (c6e, board.layout) | — | not started |
| Mode shortcuts q / w / shift-c switch the toolbar mode | kb-mode/board | 18 | ported (diagram, wireframe and card toolbars; their tools don't place objects yet) |
| Tool shortcuts (n, t, c, m, h, ., /, s, r, x) select tools | kb-mode/board, kb-mode/flowchart-tool | 18 | ported |
| Context bar on selection: text, shape type, color, fill style, border, opacity, links, rotate, duplicate, comment, more | board.contextbar.* | 05, 09–16, 19–21, 58, 60 | partial (bars for text being edited (`:subopt-text`: finish editing, text size, format, block types, link/mention, alignment), for sticky, shape, text, connector, section, mind map and freehand; text size, color, fill/outline/dash, transparent, alignment, author, endpoints, elbow, clip, layout, shape type (the Change shape picker) and stroke kind change objects; marks, block types, links, mentions, comments, menus and pickers don't act yet) |
| Defmod-b / defmod-i (and the bar's Bold and Italic) on selected text objects mark all their text ([:b …] runs, :marks), drawn and measured bold or italic | board.text.state/set-text-style (UJg, qGb), board.text.layout, board.object.render | 47 | partial (marks on the editor's selection while typing, mixed runs in a block, underline and strike-through) |
| The bar's list button makes every block of the selected objects a bulleted list (or back to paragraphs): the text indents 44px with a 6px bullet | board.text.state/set-block-tag (VJg, zGb), board.object.render | 48, 49 | partial (the block menu picks bulleted, numbered (numbers counting through each run) or checklist (box and its hitbox); checking items, lists while editing, nesting) |
| The shape bar's Rotate turns the selection a quarter turn (angle +90, the rect and ideal size swapped about the centre); triangles, hexagons, parallelograms and trapezoids draw turned | board.object.state.rotate (ZFg, Wwb), board.object.render | 44 | partial (free rotation, rotating inside parents, turned text boxes) |
| defmod-g groups the selection (a :group object just above the topmost, its children's keys just above it, its rect following them; the group bar has Enter Group and Ungroup); defmod-shift-g ungroups it | board.group.state.upd (iEf, jEf, cEf), board.contextbar.views.palette | 33 | partial (nested groups ungrouping themselves, grouping inside an entered group) |
| Clicking an object in a group selects the outermost group; dragging it moves the whole group | board.selection.state/select-object (t0c), board.object.state.move | 35 | ported |
| Enter (or the bar's Enter Group) enters a selected group: its outline and an Exit group button show, clicks select inside it, and Escape (after the selection) selects the group again | board.group.object.state (mVc), board.group.object.views (sLg, oAh), select-active-group (v0c) | 36 | ported (double-click entering not checked) |
| The multi-selection bar groups, lays out (buttons only) and aligns or distributes the selection; aligned objects land in what they now lie in | board.object.state.align (I5), board.group.state (fHc), lJg | 34 | partial (diagram auto-layout, the grid distribution and per-type alignment rules) |
| Moving objects carries their children and puts them in the object they're dropped inside | board.object.state.move, board.group.state/calc-parent-id (fHc, hHc) | 05, 11, 33 | partial (outline hit tests, clip rects, links, notes, tasks) |
| defmod-d duplicates the selection, with what's nested in it, 24px down and right and selects the copies (on top, keeping their blocks' ids) | board.clipboard.state/duplicate-selected-objects | 24, 46, 56 | ported (connectors copied with both ends join the copies; no repeated-step memory or frames/groups taking the copies) |
| Alt-dragging (or dragging the bar's Duplicate) drags copies of the selection, with what's nested in them, and leaves the originals | board.clipboard.state/duplicate-for-move (I9e), multiselect register-move | 45, 55 | ported (like the original, a connector is copied only when selected) |
| Copy / paste, including images and between boards | board.clipboard.state (qGg, rGg, Slf), common.clipboard.state (zQ) | 86–88 | partial (defmod-c / defmod-x / defmod-v and the menus' Copy, Cut and Paste go through the system clipboard; plain text from outside pastes as a text object, a paragraph per line, at the middle of the view; pastes land a step down and right, a step further on each repeat, in the middle of the view when out of sight, or where the board menu opened; between boards works through the same payload. Rich text, markdown, images and other apps' content, pasting into selected objects, Paste as and copying as an image, SVG or link aren't ported. The reference needed an imager-url option in the local shell to copy at all) |
| Drag a tool from the toolbar onto the board | board.movable.views.add | — | not started |
| Dragging a selection handle resizes the selection (the dragged edges snap to the grid; the bar hides meanwhile) | board.resize.views (SNf), board.resize.state (resize-start/-finish/-cancel, NZa, mZa) | 27, 41, 42, 43, 59 | ported (a group's children scale with it, on whole pixels, and texts then keep their width; shift, and images and icons always, keep the aspect ratio; stickies stop autosizing and pad 6% of their width; a double click on the handles autosizes a text, sticky or node again; no alt (symmetric), content minimums, alignment guides or rotation) |
| Multi-select (shift-click, drag marquee) and the selection outline | board.selection.* | 05, 17 | ported (no resize handles) |
| The object under the pointer gets a hover outline (not when selected, edited, or with the freehand tool) | board.hover.views (RMg, OMg) | 09, 14, 16, 23 | ported (not inside groups) |
| Hover highlights of a would-be parent while moving objects | board.object.state.moving/move-highlight-parent-ids | — | not started |
| Presentation mode, time machine, reactions, voting, timer | board.present.*, board.history.*, common.reactions.* | — | out of scope for now (see §5 of REIMPLEMENTATION.md) |
| Comments: the comment tool (`c` for a commenter), badges and their clusters, the box of a thread (replies, edit, quote, resolve, reactions, links), the comments panel and its settings, discussions on cards and doc pages, mentions (data and server search), undo | board.comment.*, common.comment.* | 413, 414, 421–423, 425, 486; port-only 540–543; server tests comments.mjs | ported (the editor's @ menu is the mention search of the editor lane) |
| The inbox: the unread count, the notification list and its actions, opening a notification, comment links | notifications.*, common.comment.state.recipients | server tests notifications.mjs, comments.mjs | ported with our server (mention, reply, comment on a followed task or board, assignment) |

## Library and chrome

| Surface | Scenario | Status |
|---|---|---|
| App frame, navbar tree, Trash, create button, resize handle | 01, 02 | ported |
| Board titlebar (breadcrumbs, title, More, Export, Present, Search) | 02, 08 | ported (menus not started) |
| Zoom keys: = + - (and with defmod), 0 (100% around the selection), 1 (content), 2 (selection), 3–9 (fixed levels) | board.keyboard (uTg), board.viewport.state, :board.selection.state/zoom-to-selection and reset-zoom (G0c, I0c) | 65 | ported |
| Action bar (undo/redo, time machine, zoom, command menu, help) | 07, 64, 68 | ported (the zoom menu: cursors and grid toggles, zoom to content or selection, the fixed levels; the help menu; the time machine and the command menu not started) |
| Board and object context menus (right click) | 70, 72–75, 79 | partial (the menu box, kept in the window and closed by a press outside or Escape; a right click selects the object, or its group, unless it is inside a selected group or frame; submenus open on hover; on the empty board the zoom items and the clipboard access notice act; for selected objects delete, save as default style, arrange, align, group/ungroup, lock (also shift-L), wrap in section (titled straight away), snap to grid (not connectors) and the board thumbnail act, and a locked object gets the Unlock bar; copying (as an image, SVG or link), cutting, pasting styles and comments don't act yet) |
| Toolbar and mode switcher | 02, 04, 18, 76 | ported (diagram, wireframe and card modes; tools drag onto the board, where they add their object at the drop; no touch dragging) |
| Rename a board from the title | 08 | ported |
| Folder page (My boards grid) | 03 | ported (header, create buttons, sort header, date groups, cards; the buttons, sorting, list view, multiselect and board thumbnails don't act or render yet) |
| Create-new modal, move/copy, trash and restore | — | not started |
| Export and backups | — | backups ported (no scenario) |

## Docs (the page editor)

Scenarios marked "port-only" are in `parity/port-only/` where the reference can't be driven (offline) or has nothing to compare.
Tables in docs are lane T's (see the table engine).

| Behavior | Where in the original | Scenario | Status |
|---|---|---|---|
| Block handle (hover, click opens the block menu: turn into, insert after; drag to reorder, with the drop line) | editor.block-menu.*, editor.block-button.*, editor.reorder.* | 528 | ported |
| Callout blocks (slash item, icon picker, 12 colors, Change appearance) | editor.callout.* | 530 | ported (no presets or nested levels) |
| Embeds (YouTube, Vimeo, Loom, Spotify, Figma, Google Docs frames; link card; address input with workspace search) and link display as URL, title or card, the display-as menu's Embed option | editor.embed.*, editor.ref.plugins.display-as-menu.* | 531, 533; port-only 536, 537 | ported (the reference's Embed crashes offline; frames can't load offline) |
| Link menu and bubble (address, edit, remove) | editor.link.* | 531 | ported |
| Backlinks on docs and boards | common.backlinks.* | port-only 538 | ported |
| Other people's carets and selections in docs (rides the presence message: :anchor and :focus) | editor.multiplayer.* | server test collab.mjs | ported |
| Images: select, resize handles, caption, align left/center/fit to text, crop, download, replace, lightbox; paste of image data | editor.image.*, editor.core.state.clipboard | 532; port-only 539 | ported (bar's Add comment and More menu left out) |
| Page search (Find in doc): highlights, count, Enter / shift-Enter, opening collapsed toggles | page.search.*, editor.toggle.state | port-only 540 | ported |
| Toggle list arrow: alt (peers), shift (inside), alt-shift (both) | editor.toggle.state | port-only 541 | ported |
| Emoji picker (":" menu, skin tone) and the @ search menu (people, teams, files) | editor.ref.plugins.search-menu.* | 533 | ported (the people and teams need our server; the reference's list is empty offline) |
| Spelling settings: Check spelling, language search, Your dictionary (Edit, Save) | editor.spelling.settings.views | port-only 691 | ported |
| Mention hint: one-time "Mentioned people are not notified" popup under a person's chip | editor.ref.plugins.people-chip.* | unit test only (needs people from a server) | ported |
| Screen-reader live region: the block at the caret is announced ("Heading 1, text", "2. two") | editor.a11y.plugin | port-only 692 | partial (always on, the original is behind a workspace flag; no table summaries) |
| Not ported | | | tables (lane T), :ref-icon on references, callout presets and nesting levels, markdown import and deleted pages (lane S) |

# Nightshift: Boards ClojureScript reimplementation

We are rewriting the Boards client (a sunset whiteboard app) as readable ClojureScript in `src/cljs/`. It uses
the original libraries (React 19.2.8, Reagent, re-frame, transit, malli, data.avl) and the original namespace,
event, and CSS class names. The recovered compiled original (`src/recovered/main.js`, built to `dist/`) is the
spec. A differential harness scores how closely the rewrite matches it.

**Read `docs/REIMPLEMENTATION.md` first.** It has the conventions, tools, porting rules, status, and the view
tree to port. Work on the `reimplementation` branch. Never push, never force anything, and never modify
`src/recovered/`. The only exception is `src/bridge.js`, where probe changes are allowed.

## How to work each item

1. `npm run next:build` (or `npx shadow-cljs compile app`). There must be zero warnings.
2. Read the original with `node tools/oracle.mjs ns <namespace>`, `node tools/decompile.mjs <ident>`, and
   `node tools/decompile.mjs --tree <component> 3`. Decompiled drafts are for reading; write clean idiomatic code
   in the namespace named after the original.
3. Verify with `node parity/run.mjs --only <scenario>`, and read `parity/out/<scenario>/*.dom.diff`, `*.doc.diff`,
   and `*.diff.png`.
4. Before each commit, run `npm run lint:requires`, `npm run next:test`, and `npm run parity:record`. A commit
   must not lower TOTAL PARITY (see `parity/history.ndjson`) unless the item says why.
5. Check the item off here, add a one-line result (score before → after), and commit with a descriptive message
   ending in `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
6. If an item is too large, split it into sub-items here, finish what you can, commit, and continue.

## Checklist

- [x] Shared UI primitives: tooltip trigger (`$W.UP` → `wrd` → `urd`, `$W.Vqd`) as `common.tooltip` (or the
      original ns name found via oracle `uses`), hover tracker `$W.GP`, icon component (`$W.PP`) and the icon
      sprite (`icon.state/load-icons`, `/s/icons/icons_*.json`, `<use href="#…-svg-symbolN">`).
      Accept: unit or visual checks render the same DOM as the reference for the sidebar toggle button.
      Result: `common.tooltip` (trigger), `common.hover`, `common.elevated`, `common.resize`, `red.react`,
      `red.dom`. The toggle button DOM matches. Icons are not done yet (see the navbar item).
- [x] App frame: the mount wrapper div, `Vre`/`Qre` (the parts active locally), `Mqe`, `DCg`, `Wzh`, `nyh`, and
      `KZe`, with the navbar padding style. Accept: `01-boot-empty` and `02-boot-fixture` dom score improves and
      there are no page errors.
      Result: boot 45% → 49%. Every node rendered so far matches the reference exactly (no `+` lines in
      `boot.dom.diff`).
- [x] Navbar body `uZe` (sidebar with My boards tree item, Trash link, + create button) and its item rows.
      Accept: boot scenarios dom ≥ 30%, and sidebar pixels match visually in `boot.diff.png`.
      Result: boot 49% → 78% (dom 94%). All rendered navbar nodes match exactly. Remaining navbar TODOs are
      marked `TODO(port)` in `navbar/views*.cljs`: drag and drop, context menus, unpinned hover, favorites,
      and templates.
- [x] Pane content and board chrome, split:
  - [x] Bottom action bar (`jTh`/`iTh`: undo/redo, time machine, zoom −/100%/+, command menu, help) in
        `board.actionbar.views`, with the shared styled button (`$W.TV`/`Nue`) in `common.button`.
        Result: total 37.2% → 47.3% (linux); `07-zoom` 0% → 71%/90%; all action bar nodes match the reference
        classes. `cx` now registers its result so a nested `cx` still merges per property, as the original's
        class-list objects do. TODO: zoom menu (`$W.AQ`), help menu (`fhe`), command menu, history mode (`PSh`),
        template tips (`wVf`). After a click the rewrite's tooltip can turn active 500ms later while the
        reference's doesn't (`aria-describedby` in `07-zoom:zoomed-out`); left for the tooltip item.
  - [x] Board top bar: breadcrumbs, item icon, title, More, Export, Present, Search (`items.views.titlebar`,
        `file.titlebar.views`, `board.present.primary.views`), rendered under the pane content like the original.
        Result: total 47.3% → 56.3% (linux); fixture pixels 96.1% → 98.2%; `08-rename-board` 0% → 71%/68% (it
        runs, but renaming isn't ported). Every banner node matches the reference classes. Export follows the local
        host adapter's patch (`src/bridge.js` over `ngi`). Also fixed `tools/css-table.mjs`: conflict keys of
        selector blocks (`'["&:hover"]|background-color'`) were truncated to the selector, so two `&::placeholder`
        classes knocked each other out in `cx`. After regenerating `classes.edn`, clean-build
        (`rm -rf .shadow-cljs/builds`), because shadow-cljs doesn't track the edn file the macro reads.
        TODO: rename editing (`pBg`/`RBg`, needs the title editor), the More menu (`O3h`/`A3h`), the icon picker
        (`TBe`), the ancestors menu (`qCg`), the share/export menu, presenting, search, favorites (`xgi`).
  - [x] Left toolbar with mode switcher (`board.toolbar.views`: mOg/iOg, toolbar-content* for [:mode :flowchart],
        the mode switcher, Select/Pan, the shapes/sticky/mind map spotlight tools and the tool buttons), with tool
        state (`board.tool.state`, `board.viewport.pan.state`, `board.toolbar.state`, one small ns per tool).
        Result: total 58.2% → 70.3% (linux); fixture pixels 100%; `04-sticky-add` now runs (83% tool-selected).
        Also ported the local service worker (`src/html/sw.js`, registered by `local.service-worker` before
        the library loads, like `src/bootstrap.js`). Its network-first caching makes the icon sheets arrive in
        size order, as in the reference, which removed the run-to-run DOM noise: boot dom 75% → 99.3%, stable.
        TODO: the other modes and per-tool toolbars, dragging tools onto the board, the placement preview
        objects (`sN`), the hidden upload inputs (`RRg`/`yRg`), and `/local/assets/` in the service worker.
- [x] Board viewport state (`board.viewport.state`: zoom, offset, the per-board viewport user item
      `{:zoom 1 :offset {…}}`, zoom-in/out/reset). Accept: `01-boot-empty` doc = 100%, and `07-zoom` checkpoints
      ≥ 80%.
      Result: `01-boot-empty` doc 100%. `07-zoom` is still blocked on the action-bar zoom buttons (chrome item).
- [x] Canvas painter: dot-grid background and drawing stored `:gfx` hiccup of objects onto `<canvas>`
      (`red.canvas.draw`). Accept: `02-boot-fixture` pixels ≥ 95%.
      Result: fixture pixels 93.8% → 96.0% (linux). The objects facet (`board.canvas.facets.objects`, original
      `lYh`/`fYh`/`$W.bYh`) draws every object from the render copy (`board.object.state.transient`, filled by
      `board.state.sync` at boot). The remaining pixel diff is the missing board chrome (top bar shifts the canvas
      48px) and the sticky author chip. Still TODO in `create-instance`: stats `LYh`, image `EYh`/`FYh`, tip
      `UYh`, debug `vTh`, history `CYh`/`yYh`, placeholder `GYh`; in the objects facet: movement sprites `iYh`,
      frame labels `KXh`, overlay sprites, child clip shapes `RXh`, shadows, icons and author names.
- [x] Boot lifecycle events (router, offline, app.api, account, workspace members/stats/teams/integrations via
      `app.api/request`, keyboard modes, board mount events, file sidebar container, objects-in-view recalc).
      Result: boot events 43% → 90%; total 70.3% → 77.7% (8 scenarios).
- [x] Coverage inventory (`docs/COVERAGE.md`), `parity/explore.mjs`, and scenarios 09–18 (diagram drawing,
      enclosing shapes, section capture, text, mind map, freehand, nudge/z-order, delete cascade + undo, select
      all, keyboard tools). Total 75.0% across 18 scenarios.
- [x] Keyboard shortcuts: `red.keyboard`, keyboard modes and predicates (`app.keyboard.state`), the binder
      (`app.keyboard.views/mode-bindings`), and `board.keyboard` (modes, tools, esc). 75.4%.
- [x] Board rename from the titlebar (rename events, `update-item`, rename input `RBg`). 08: 76% → 92%.
- [x] Canvas interaction layer. The overlay `Ieh` (main.js:319733) with its layers (`ceh`/`beh`/`aeh`:
      selection `EMg`, connectors `ech`, resize `RMg`, text input `Ydh`, guides `vLg`…), the mouse handlers
      `feh`/`oeh`/`keh`, hover hit testing (`:board.hover.state/active-top-hover-object`), and the surface
      interaction machine: a pure transition function `yje` (main.js:238700-238960; phases :ready, :pending,
      :drag-selecting, :panning, :delegating; effects take-press, auto-pan, suppress-click, dispose, trace) run
      by `qre`/`pre` (main.js:240310). Clicking an object delegates to `eeh`/`neh` (board.canvas.events
      on-mouse-down/up, default `$Of`/`aPf`), which selects on release without movement
      (`board.selection.views.multiselect/move-finish`) or moves (`move-objects`). Accept: 05 ≥ 80%.
      Result: `board.canvas.pointer.machine` (pure transition, 7 tests) run by `board.canvas.pointer.views`;
      overlay, hit testing, snapping, moving and auto-pan. Total 74.1% → 87.1% with the next item.
- [x] Selection outline, handles and context bar (`EMg`, board.contextbar.*). Accept: 05:selected ≥ 90%.
      Result: 05:selected 96.3% (dom 100%). Context bars for sticky, shape, text, connector, section and mind
      map (`board.contextbar.*`), the frame position maths, first-edit tracking, shape quick-add arrows.
      Total 93.7% → 95.4%.
- [x] Object store operations on existing objects: delete (with attached connectors), z-order (`gN`), select all,
      nudge (`rTg`), the undo/redo stack (board.undo.*). Note: the reference renders into the transient copy
      only; saved `:gfx` stays stale after moves. Accept: 15, 16, 17, 06 ≥ 80%.
      Result: 15 97.7%, 16 92.8%, 17 97.7%, 06 93.0%.
- [x] Object rendering (`BMc`, per-type `render-object`) and creation (placeholder `sN`, `add-finish`,
      `board.object.state.upd/update-object` with `sync-parent`): shapes first (path library `iv` in main.js,
      paper-compatible JSON), then the text engine (`editor.*`) for stickies, text and labels.
      Accept: 09, 10, 11 doc ≥ 90%; 04 ≥ 80%.
      Result: docs 97–99%; 04 93%. Rect shapes, stickies, text, sections, connectors, freehand (paper.js
      PathFitter port in `geom.fit`) and mind map roots; a minimal contenteditable editor. Other shape types,
      rich text and mind map children remain (see the night report).
- [x] Folder page. Done: 03 at 96-97%. The My boards section renders `IRi` → `HRi`: the team header
      (`kQi`/`cQi`/`$Pi`/`ZPi`/`bQi`, `team.views.content`), then `JPi`/`IPi` (`folder.views.content`) with the
      create buttons (`ioi`/`hoi`, `items.explorer.create.views`) and the explorer grid (`sqi`/`mci`/`ici`,
      `folder.views.grid`), and `Rme`. Sorting, list view, multiselect, the create actions and board thumbnails
      (`Tbi`, which renders the board to an image) don't act or render yet.
- [ ] Tooltip popup (`Ird`, main.js:221830-221860, positioned with arrow) and shortcut chips (`$W.QP`,
      main.js:450431) in `common.tooltip` / `common.shortcut`. Add a parity scenario that hovers the sidebar
      toggle and checkpoints after 600ms. Accept: that scenario ≥ 90%.
- [ ] Keyboard shortcut and command registration (`IW`/`f1` bindings, `DV` → `command.registry/register`,
      `Qie` global shortcuts, `Jce` keyboard modes). Accept: the boot event trace includes the
      `command.registry/register` events the reference dispatches (events score up).
- [ ] Snackbar (`Iie`) and context menu (`KEd`) contents, and the loading view (`oRd`).

- [ ] Replace the minimal `red.router` with the original reitit route table (main.js:453221) and URL→route
      matching on load and popstate. Include `history.pushState` on open, as `localOpen` did in
      src/bridge.js.
- [ ] Create-new modal (`items.new.modal.*`, `:simple-create-new`): board/doc/folder creation from the + button
      and "Create new in …". Add a parity scenario.

## Environment notes

- Parity runs on Linux (cloud sessions) use `/opt/pw-browsers/chromium` automatically, and history entries carry
  `platform`. Compare totals only within one platform: the same commit scores about 2 points lower on linux.
- Icon sprite sheets: the original appends each sheet when its fetch finishes, so the reference's order varies
  with timing. The rewrite injects deterministically (`common.icon/flush-pending!`): sheets requested within
  100ms of each other land smallest first, later ones in request order, which matches the reference's usual
  order. If dom scores suddenly drop ~20 points, compare the `data-total-symbols` order in the diff first.
- Cloud sessions run `.claude/hooks/session-start.sh`. It points Maven Central at Google's mirror in
  `~/.shadow-cljs/config.edn` (repo1.maven.org rate-limits the cloud environment with 429s, which the resolver
  cached as corrupt checksums), then installs npm deps, builds `dist/` and warms the shadow-cljs cache (about 75s
  cold). The project's `shadow-cljs.edn` is unchanged, so local Mac builds behave as before.

## Handoff notes (from the interactive session)

- Renderer API names: `…/scratchpad/names.md` is gone after the session, so the mapping from the original's
  mangled JS API names to the readable ones is in `src/js/red/canvas/*.js` doc comments. Examples:
  `nj` → addFacet, `Wa` → invalidate, `XE`/`YE` → moveSpriteTo/By, `hE` → createSprite, `JE` → spriteAtPoint.
- Theme colors: `theme.model.token` has every light and dark token. The canvas resolves "token/color" strings
  through the color map. `theme.state.token/theme-csscol` resolves them for DOM styles.

- Next up was `board.viewport.state`: I had read the whole namespace with
  `node tools/oracle.mjs ns board.viewport.state` (66 registrations) but hadn't written the port. Viewport data
  lives at `[:items file-id :woc :viewports viewport-id]` (helper `tK`). The viewport key is a map
  `{:pane-id :file-id :viewport-id :primary? :store-viewport? …}` (`FJc`/`CJc`). `store-viewport?` writes
  `{:zoom :offset}` into the file user item (`anc`), which is the missing doc diff in `01-boot-empty`.
- The board view tree starts at `c8h` → `b8h` → `U7h` (main.js:345121). Outline it with
  `node tools/decompile.mjs --tree c8h 4`.
- css workflow: copy `(css …)` forms from `node tools/decompile.mjs` output verbatim, including trailing
  `"us-…"` pins. Then check `node tools/dom-classes.mjs parity/out/<scenario>/<checkpoint>.dom.diff`, which
  should show no `+` lines.

## Night report

### This session (context bar onward)

Linux totals: 93.7% → 95.5%.

- Context bar (`board.contextbar.*`): frame, positioning (`contextbar-object-rect`, `contextbar-pos`, the
  quick-add allowance), the 100ms show delay, and per-type bars for sticky, shape, text, connector, section
  and mind map built from `board.contextbar.views.controls` (UQ/e1/wtd/OQ/PQ/M5/i3/lKg/kgf ports).
- Text sizes (`board.text.state`), first-edit tracking (`board.contextbar.state.root`), "Filter selection".
- Toolbars for the wireframe and card modes; shape tool preview; tools leave keyboard modes after their
  children's cleanups (passive-effect order).
- Sprite sheets inject deterministically: requests within 100ms land smallest first, later ones in request
  order (`common.icon/flush-pending!`). This replaced the fetch-completion order that made dom scores flaky.
- Tooltips hide on window mousedown (fixed `07-zoom`); placement presses flush queued pointer moves; picking a
  tool unselects; author avatars are requested when stickies draw.

### Second session (folder page onward)

Linux totals: 95.5% → 98.1% on the original 18 scenarios; 97.7% across 23 after adding five scenarios for
newly ported behaviors (19-23).

- Folder page (above), `items.explorer.state`, and the `:section` select-item method.
- Undo and redo restore the selection like `tO`/`ydd`: clear it, record the empty selection in the inverse
  checkpoint, then select the checkpoint's objects that aren't deleted. Undone creations are removed in the
  original and marked deleted here, so they count as missing (06 "redone" 90% → 100%).
- The canvas listens for window scroll in the capture phase (`h_a`), so scrolling the title input refreshes the
  viewport rect; the viewport key listeners (`BVg`: space arms panning, z/alt-z zoom mode, the modifier's keyup
  clears it) are ported (08 "renamed" 90.8% → 96%).
- The minimal editor emits the original editor's lifecycle events (emoji loading, first measure, spellcheck
  marking, DOM focus, selection sync, re-measuring on resize); the handlers keep small per-editor state.
- The pane favicon (`OBe`) asks a minimal `icon.state` for the item's icon, and the navbar section reads its
  team (`BG`), which reloads the teams; boot events now match the reference exactly in 01 and 02.
- A canvas press flushes queued events first, so a tool picked just before the press is active (a placement
  flake under load).

- Context bar: the rect tracker follows lGg (locks x/width, re-measures when editing starts or ends), and
  context bar edits re-render the object's graphics.
- Documents: content blocks get the original's site-suffixed sort keys (`uni.core.str-index`, the parity
  normalizer masks the random site id), tool templates build their block once, sections start at 1344×756,
  connector corners use the original's truncated kappa. Doc scores of 09-16 reach 100%.
- New behaviors with scenarios: Enter / defmod-r edit the selected object with its text selected (19);
  defmod-shift-d saves default styles and new objects take them (20); alt-arrows on a sticky add a sticky
  beside it (21); alt-arrows on a shape add a connected copy (22) and so do the diagram quick-add arrows (23).

Noise that remains: the reference itself reorders sprite sheets under load (they append when their fetch
finishes), which drops one checkpoint's dom score to about 80% now and then; `recalc-no-objects-in-view`
(500ms debounce) can land one checkpoint early or late; navbar link clicks trace `red.router/replace` in the
reference (its local adapter routes them) where we trace `go`.

### Third session (editing bar onward)

Linux totals: 98.0-98.1% across the 23 earlier scenarios (run-to-run noise is about ±0.2); 97.7% across 27
with four new scenarios (24 duplicate, 25 keyboard resize, 27 resize handles, and 26, which records the
unported mind map child nodes at about 92%).

- The context bar while editing text (`:subopt-text`), keyed by context so it remounts as the original's does.
- Editor events follow their sources in the original: emoji requests come from building an object's editor
  context (`board.editor.state/editor-context`, read by the board's text commands `k7h` through
  `items.views.cmd` → `file.views.cmd` → the board's commands, and by undo checkpoints `qR` through
  `board.undo.state/commit-hooks`); only object types with the full plugin list (`plugins`, NU) request them
  and clear focus on escape; spellcheck is debounced after edits and dropped at teardown; the page's first
  editor checks before marking.
- The canvas keeps the select cursor while editing; the section tool keeps the mode toolbar; text objects
  re-send the bar's rects and re-measure as they grow; the bar's tracker re-sends only when the original's
  does (zoom/mode, collision rects, the edited object).
- Placement: the sticky shortcut shows the placeholder under the pointer, the placeholder canvas facet
  (`GYh`) draws it, its size label (`XNf`/`WNf`) shows, and placement tools turn interactive objects off
  (`R1f`).
- Hover outlines (`RMg`/`OMg`/`R5`, with `geom.paper/path-data` writing paths as paper.js does), duplicate
  (defmod-d), keyboard resize (defmod-shift-arrows) and resizing by dragging the selection handles.
- Freehand used colors (`init-used-colors`), alt-arrow stickies dispatch `add-new-note`.

### Remaining TODO(port) markers (triaged)

About 300 `TODO(port)` comments remain (the second session added about 40, mostly the folder page's
unported actions; the third about 15, for the parts of the new behaviors noted below). They mark scope that isn't ported, not known bugs. By area:

- Editor and text: the rich text engine (`editor.*`: marks, lists, IME, paste, block metrics, synthetic
  cursor, spellcheck, plugins, emoji data; the lifecycle events are emitted), text marks and block tags from the context bar, word breaking and hard line breaks in
  `board.text.layout`, rich text rendering in `board.object.render`.
- Object types and rendering: shape types other than `:rect`, connector straight/curved/waypoints/labels,
  mind map children, frame labels and frame types, wireframe elements, task cards and stacks, icons, emoji,
  ref icons, vote bubbles, shadows, the icon index and partitions (`icon.state`; requests are ported), avatar
  images.
- Interaction: rotation, aspect-locked and modifier resizing, alt-drag duplicate, copy and paste, drag-and-drop (toolbar tools, navbar items, files),
  the board context menu, hover outlines inside groups and for connectors, hitboxes, the spatial index (R-tree), groups and indirect selection.
- Not yet: dragging a connector out of a quick-add arrow, growing a section on quick-add, groups, mind map
  child nodes (Tab and the map layout; scenario 26), the connector selection view (edge handles, untrimmed
  ends), the command palette (only the editor contexts of `k7h` are subscribed).
- Context bar actions not wired: link editor, mention search, comments, shape/icon/endpoint pickers, custom
  colors, rotate, AI ideas, filter-selection menu, `obn` align/distribute buttons.
- Chrome: tooltip popup and shortcut chips, zoom/help/command menus, the More/share/export menus, history
  (time machine), presenting, search, favorites, templates, notifications, snackbar and context menu contents,
  loading and error views, the create-new modal, the reitit route table; on the folder page: sorting, list
  view, multiselect, the create actions, drag and drop, board thumbnails and section tabs.
- Account/workspace: server sync, teams per workspace, member search index, plan limits (none locally).

Resolved in the scan: `:kb-pred/input-active` now reads `:board.input.state/input-active?`; the navbar toggle
dismisses tooltips (`common.tooltip/hide!`, original `jrd`); the usage-tracking TODOs became notes (the local
app sends usage events nowhere); stale mode-toolbar notes updated.

## Second stretch: working through docs/PORT-TODO.md

Scenarios 30–48 were added (48 in all; total parity 98.0–98.3% at each record, run-to-run noise about
±1.5% per scenario). Since the list above, these are ported (see docs/COVERAGE.md for each):

- Connectors: straight mode (the `c` toggle saved in the user's settings item), re-routing on resize, elbow
  bends between the trimmed ends, connectors joining their ends' parent, copies re-attached to copies.
- Shapes: the picker column with every shape's icon, trapezoids and cylinders, content padding, quarter-turn
  rotation with turned outlines.
- Groups: group/ungroup (defmod-g, the bars), indirect selection, entering groups (outline, Exit group
  button, Escape), group resize scaling the children.
- Sections: growing on quick-add (shapes and stickies), hit testing children above parents, renaming via the
  label editor, names drawn on the canvas, parent syncing on moves and adds.
- Moving and resizing: align and distribute, alt-drag duplication, aspect-locked resizing (shift, stickies),
  sticky resize rules (padding, autosize), fixed-width texts.
- Text: Defmod-b/i and the bar's Bold/Italic on whole objects, bulleted lists from the bar, the editor
  measuring after each edit, the original's Enter event name.
- Lists: numbered lists and checklists (markers, indents, numbering).
- Mind maps: arrow navigation, shift-tab to the parent, defmod-d duplicating a node with its subtree,
  alt-enter adding a parent (or a new root), shift-f12 re-layout, branch colors reaching the subtree,
  quick-add buttons and branch controls.
- Duplicating: defmod-d copies nested objects (a mind map root copies the map).
- Freehand: resizing scales the stroke (and isn't aspect-locked, like stickies); the stroke's context bar
  (color, thin/thick/highlighter) with the original's widths.
- Handles: a double click sizes a text, sticky or mind map node to its content again.
- Shapes: the bar's Change shape picker (the original's 13 plain shapes) changes the shape type; the
  bracket shape and the y/b shortcuts; every shape's placement size; esb's arc constant (0.552284).
- Connectors: the endpoint menus and every endpoint's geometry (arrows, circles, diamonds, forks, crow's
  feet with paper.js's arcs and rotation, the zero-* clip masks); bar menus close on the next click; the
  connector tool's icon follows its mode and it shows the Elbow/Straight submenu; a selected connector's
  own selection view (untrimmed dashes, path, anchor handles).
- Action bar: the zoom menu (show cursors and grid toggles, zoom to content or selection, 50–200% levels),
  the zoom keys (=, +, -, 0, 1, 2, 3–9) and the help menu.
- Mind maps: the vertical layout (fitted exactly: row placement, branch start points, the corner
  rounding's floats), set-layout from the root's bar; text measured in 1/64px steps.
- Parity: gensym counters masked in documents; scenario 32 settles between key presses.
- Freehand toolbar: the pen, highlighter, eraser and selector pictures (secondary tools, as in the
  original), the thin/thick stroke, detect shapes and the used colors; strokes take the active color and deco.
- Context menus: the menu layer and box (KEd, clamped into the window, closed by a press outside) and
  the empty board's menu (zoom items, the clipboard access notice).
- The color palette popover is shared (board.contextbar.views.color); the freehand toolbar's color
  picker opens it as a context menu; popover arrows point any way.
- Object context menus (one or several selected): copy/cut/delete, Copy as… and Arrange/Align submenus
  (hover-opened, portaled into the menu layer), styles, group/ungroup, lock (a new lock event, and the
  locked object's bar), wrap in section, snap to grid, the board thumbnail.
- Wrap in section works (a section 24px around the selection, its title edited); shift-L locks and
  unlocks; picking a toolbar tool renders the toolbar straight away (r/flush), as the original's
  React state update does, so its mode toolbar unmounts before the pointer moves on.
- Escape closes an open context menu (ahead of the board's shortcuts); a right click on an object in
  a group selects the group unless a selected group or frame holds it (hEc, jEc).
- Toolbar tools drag onto the board (d3f): past 3px or off the button the tool is picked with its icon
  following the pointer over the toolbar; a drop on the board adds the object there (add-finish), a
  drop back on the toolbar cancels.
- A selected connector's end handles drag its ends (board.connector.state.move-anchor, run through
  board.canvas.pointer.handle actions as in the original): the end attaches to the object under it;
  the press selects the anchor (shown active) and the bar hides during the drag. The pointer position
  is now a ratom, so hover outlines follow the pointer even when nothing else changes.
- A selected elbow connector shows its edge handles (one per straight run); the middle run of a
  three-run route drags to a grid-snapped spot and stays pinned there (an edge without :c), which the
  router honours. Corner radii are clamped by the drawn (trimmed) runs, as in the original.
- Snap to grid (menu): positions round to the grid, resizable sizes grow to it, children follow, attached
  connectors re-route (connectors' own ends and strokes aside).
- Palettes leave disabled colors as empty slots (white for mind maps, notes and stacks; the marker's
  palest three). A mind map node with children puts its add-child button past the collapse button;
  vertical maps get the add-before button and vertical icons.
- Mind map nodes collapse (the bar's Collapse button, defmod-/): the subtree stops being drawn or laid
  out, the node shows a count badge 30px past its side, and expanding brings the subtree back. Enter
  while editing a node adds a sibling below (alt-enter a parent), as the original's editor binds it.
- Angular mind map lines (the root's Lines control) on horizontal maps: from the root they leave its
  middle, further in the further the child is from it, and turn once; other branches step halfway.
  An arrow doesn't go into a collapsed node. A selected root shows add-child buttons on both sides.
- Mind map branches on the root's left side (its left add-child button): they stack right-aligned
  the same gap away and their lines mirror the right side's; the root's container spans both sides.
- Vertical maps grow above the root too (its top add-child button): rows line up on their bottoms and
  lines leave the top edge; each side's lines spread over that side's own row. New nodes inherit the
  parent's own style as well (a root's layout set from the bar).
- Lines from a mind map root now follow the original's mnf: the child's place across the root's whole
  container (clamped to -1..1) sets where curvy lines leave and how far in angular ones start, worked
  out relative to the child so the floats match. Vertical maps take angular lines too.
- Delete with a connector end selected runs remove-connector-segment (S0d): without waypoints the
  connector goes. Handle drags end the pointer's auto-pan on release, as the handle machine does.
  Arrows on a selected end (sliding it along its object) wait on non-centre attach positions.
- Copy, cut and paste through the system clipboard (window copy/cut/paste events, now bound by the
  keyboard modes; the menus' Copy, Cut and Paste). Copied objects travel as transit in the clipboard
  HTML; pastes follow Slf's placement. The reference's local shell lacked an `imager-url` option, so the
  original couldn't copy at all locally; src/bootstrap.js now sets it. The parity doc compare's item sort
  looked up unquoted keys and never sorted objects; it now sorts by type, rect and object type as meant.
- Plain text pastes as a text object (Ylf): a paragraph per line, its top left at the middle of the view
  (the original centres it before measuring it). A text's paragraphs each get their own group in its
  gfx, as the original renders several. The doc compare also orders maps keyed by random ids (a text's
  blocks) by what they hold.

Still open in these areas: connector labels while typing headless, waypoints and curves; mixed marks and
marks on the editor's selection; free rotation; copy/paste (the reference doesn't paste headless); mind map
node dragging; frame types; the freehand eraser and lasso; copy/cut/paste and the other no-op items in the object menus.

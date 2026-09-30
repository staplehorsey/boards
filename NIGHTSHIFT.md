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
- [ ] Pane content and board chrome: board top bar (breadcrumbs, title, Export, present, search), bottom action
      bar (undo/redo, time machine, zoom −/100%/+, help), and the left toolbar with mode switcher.
      Accept: boot dom ≥ 60%, and the `07-zoom` scenario runs without failing.
- [x] Board viewport state (`board.viewport.state`: zoom, offset, the per-board viewport user item
      `{:zoom 1 :offset {…}}`, zoom-in/out/reset). Accept: `01-boot-empty` doc = 100%, and `07-zoom` checkpoints
      ≥ 80%.
      Result: `01-boot-empty` doc 100%. `07-zoom` is still blocked on the action-bar zoom buttons (chrome item).
- [ ] Canvas painter: dot-grid background and drawing stored `:gfx` hiccup of objects onto `<canvas>`
      (`red.canvas.draw`). Accept: `02-boot-fixture` pixels ≥ 95%.
      Progress: the Unicanvas engine is in `src/js/red/canvas` (readable JS). `board.canvas.views` creates the
      renderer with the viewport, color-map, grid and present facets, so the grid and background render
      (boot pixels 94–98%). Next is the objects facet `lYh` (main.js:341468): `fYh`/`iYh` render each object
      to sprites via `$W.bYh` and the `ARc`-family draw helpers (main.js:279100+), then frame labels `KXh`.
      Other facets are still TODO in `create-instance`: stats `LYh`, image `EYh`/`FYh`, tip `UYh`, debug
      `vTh`, history `CYh`/`yYh`, placeholder `GYh`.
- [ ] Board object index on load (`VJ` insertion into `:object-index`/`:children-index`, see `board.object.state`)
      so objects render in z-order.
- [ ] Selection: click to select, the selection overlay and handles, and click-away to deselect.
      Accept: `05-select-move:selected` ≥ 80%.
- [ ] Move by drag, delete key, and the undo/redo stack (`undo`, `board.undo.*`, `board.editor.state.undo`).
      Accept: `05-select-move:moved` and `06-undo-redo` ≥ 80%.
- [ ] Title rename control. Accept: `08-rename-board` ≥ 80%.
- [ ] Folder page (My boards grid: create buttons, sort bar, board cards with thumbnails). Accept: `03-library-page`
      ≥ 70%.
- [ ] Sticky-note tool and placement (`board.simple-note.state`, `board.movable.views.add`), before text editing.
      Accept: `04-sticky-add:placed` ≥ 70%.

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

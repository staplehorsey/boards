# Boards reimplementation plan

We are rewriting the Boards client as readable ClojureScript. The recovered bundle in `src/recovered/` is the
**behavioral specification**. We cannot prove parity through compilation, so we measure it.
The same human interactions run against both builds, and we compare what each one renders, persists, and dispatches.
Work proceeds by hill-climbing that score.

- **Reference**: `src/recovered/` plus `src/bridge.js`, built to `dist/` (`npm run build:reference`). It is frozen,
  except for host adapters and the parity probe.
- **Next**: `src/cljs/`, built by shadow-cljs to `target/next/`. This is the human-editable application.

## 1. What the original is

The fingerprints come from the compiled bundle.

| Layer | Original | Reimplementation |
|---|---|---|
| Compiler | ClojureScript via shadow-cljs (Closure advanced) | same (`shadow-cljs.edn`) |
| React | react / react-dom **19.2.8**, custom root (`red.react.root`) | same versions |
| Components | **Reagent** (compiler API, functional components) | reagent 2.0.1 |
| Subscriptions | **re-frame** subs over re-frame `app-db` | re-frame 1.4.7 (`reg-sub`, `subscribe`) |
| Events | Custom `red` event queue: pure `(fn [db & args] db')` handlers, effects queued in db | `red.events` (ported) |
| Data | transit-cljs with `DateTime`, `paper`, uuid tags | transit-cljs 0.8.280 |
| Schemas | malli (plus some cljs.spec, spec-tools, expound) | malli 0.20.2; spec only if needed |
| Routing | reitit (trie, frontend controllers) plus `red.router` | reitit when routing is ported |
| Styling | "uni" atomic CSS: compile-time classes `us-<hash>`, one declaration each, with conflict merging | `uni.core/css` macro that resolves declarations against the original CSS bundle |
| Board rendering | Canvas 2D: objects store `:gfx` hiccup, painted by `red.canvas.draw`; SVG overlays for UI | same model |
| Other npm | elkjs (auto layout), @floating-ui, react-virtualized, pako, parinfer, exifreader, micromark/remark, yaml, file-type | added when the feature that needs them is ported |
| Other cljs | sci, edamame, instaparse | only if a ported feature needs them |

`red.*` was the company's private utility library, so there is no public source. We port the parts we need, under the
same namespace names.

Scale: about 520K formatted lines, about 19K keywords, about 960 keyword namespaces, and 2,665 registered events.
About 1,300 of those events are in scope: `board.*`, `editor.*`, `items.*`, `common.*`, and parts of `app.*`.

## 2. Conventions that make parity checkable

1. **Keep the original namespace names** (`board.viewport.state`, `editor.selection.state`, …). Namespaced keywords
   such as `:board.viewport.state/zoom` then come out identical, so event traces and app-db keys line up with the
   reference without a translation table.
2. **Keep the original event ids and handler shape.** Register `::zoom-in` in `board.viewport.state` as a pure
   `(fn [db & args] db)`. Trace names are read straight from the reference (see `window.__parity.events`).
3. **Emit the original DOM.** Use the same tags, `aria-*`, `data-wc`, and atomic classes. Write styles readably as
   `(css {:display :flex :align-items :center})`. The macro resolves each declaration to the original `us-…` class,
   so the original stylesheet applies unchanged.
4. **Persist the same document format.** Transit snapshot `{format 1, selected, preferences, data, userData}` in the
   same IndexedDB/localStorage locations. Existing libraries must open in either build.
5. **Reuse assets and CSS verbatim** (`public/s/…`, fonts). They are data, not code.
6. **Read before writing.** Before porting a namespace, find its keywords and handlers in `src/recovered/main.js`
   (search the keyword name), read the compiled logic, then write readable code with the same behavior. Record
   anything deliberately different in §7.

## 3. The parity harness (`parity/`)

`node parity/run.mjs` plays each `parity/scenarios/*.mjs` against both builds in headless Chrome. Both builds run
with seeded randomness, the same fixture library, and the same viewport. At each `checkpoint()` the harness records:

| Channel | Observation | Score |
|---|---|---|
| `dom` | Normalized serialization of `<body>`: tags, classes, aria/data attributes, text, SVG geometry, with ids renamed | LCS line similarity |
| `doc` | Persisted library snapshot, decoded from transit, items sorted, uuids and timestamps normalized | exact → 1, else line similarity |
| `events` | Dispatched event ids, with bookkeeping noise filtered | LCS similarity |
| `pixels` | Screenshot, with canvas-rendered board objects included | share of pixels within tolerance |

The score is the mean over channels, checkpoints, and scenarios. Artifacts go to `parity/out/<scenario>/`: side-by-side
PNGs, a diff PNG, DOM diffs, and document diffs. `--record` appends the total to `parity/history.ndjson`, which is the
hill-climb log.

**Noise floor**: `PARITY_SELF=1 node parity/run.mjs` plays the reference against itself and scores about 99.9%. Any
score below that is real divergence.

Adding coverage: write a scenario with human input only (mouse, keyboard, original accessible names), run it with
`--targets reference` until it passes deterministically, then commit it. Fixtures are made by driving the reference
(`parity/fixtures/make.mjs`), so they are always documents the original produced.

## 4. Source layout (next)

```
src/cljs/
  red/        runtime ported from the private library: events, subs, react root, canvas draw, keyboard, pointer
  uni/        atomic CSS macro and class merging (table generated from the original bundle)
  app/        boot (app.main/init), app-db, root view, API boundary
  local/      browser host: IndexedDB/localStorage persistence, backups, migration (replaces bootstrap/bridge JS)
  items/      library model: items, folders, ordering, trash, copy/move
  board/      board editor: viewport, canvas, tools, objects, selection, undo, toolbar, contextbar
  editor/     rich-text engine used inside objects (and docs)
  common/     shared UI widgets (menus, tooltips, tables, icons)
  parity/     window.__parity probe (dev builds)
src/html/index.html   host page (same stylesheets and theme class as the reference)
src/test/             unit tests (shadow :test build), including differential unit tests
```

## 5. Phases

Each phase ends when its scenarios reach the stated score and the earlier scenarios have not regressed.

| # | Phase | Scope | Exit |
|---|---|---|---|
| 0 | Harness | Parity runner, probe, fixtures, noise floor | ✅ self-parity ≥ 99.5% |
| 1 | Runtime and data | `red.events`, subs, transit handlers, app-db, local persistence, boot from saved snapshot, `__parity` probe | new build boots; `doc` channel 100% on boot scenarios |
| 2 | Shell | `uni` CSS macro, icons sprite, app frame, navbar/sidebar tree, breadcrumbs/title, action bar (undo/redo/zoom), toolbar skeleton | boot scenarios ≥ 90% dom/pixels |
| 3 | Canvas and viewport | Canvas painter for `:gfx` hiccup, dot grid, pan/zoom, viewport persistence per board | 02, 07 ≥ 95% |
| 4 | Selection and movement | Hit testing, selection overlay/handles, drag-move, resize, delete, undo/redo stack | 05, 06 ≥ 95% |
| 5 | Text engine | Measuring, layout, and editing for object text (`editor.core`), caret/selection, spelling hooks | 04 ≥ 95% |
| 6 | Object types | Sticky, shapes (all variants), text, connectors, freehand, mind map, images/attachments, sections, groups, tables, code, wireframe components, cards/tasks | one scenario family per type |
| 7 | Library | Folder pages, create/rename/move/copy/delete/restore, tabbed folders, thumbnails | library scenarios ≥ 95% |
| 8 | Editor chrome | Context bar (styles, colors, fonts), menus, keyboard shortcuts, command menu, clipboard, search | per-feature scenarios |
| 9 | Export and present | PNG export/clipboard, backups/restore, presentation mode | ported from `scripts/browser-e2e.mjs` |
| 10 | Docs | Doc editor (`editor.blockument`, `page.*`) | doc scenarios |

Out of scope, as in the restoration: accounts, teams, billing, sharing, comments, multiplayer, AI, admin
(`inspect.*`), desktop app, and hosted templates. They stay out unless the local product regains them.

## 6. Working loop and tools

1. Pick the lowest-scoring checkpoint in `parity/out/report.json`, or the next phase item.
2. Read the original with the tools below.
3. Port it readably into the namespace with the same name. Keep the draft's structure and naming intent,
   give locals real names, and delete dead branches (cloud, desktop, mobile) only with a note.
4. `npm run next:watch`, then `node parity/run.mjs --only <scenario>`. Iterate until it matches.
5. Run `npm run lint:requires`, `npm run next:test`, and `npm run parity:record`. Commit with the score delta.

| Tool | Use |
|---|---|
| `node tools/oracle.mjs ns <namespace>` | Every event, sub, and hook registered by an original namespace, with handler and helper source. The unit of porting for state code. |
| `node tools/oracle.mjs event\|sub <id>`, `def <ident>`, `tree <ident>`, `uses <keyword>`, `name <ident>` | Point lookups in the annotated bundle (`.cache/annotated/main.js`, with keyword names inlined as `«:ns/name»` and core functions aliased with `ʹ`). |
| `node tools/decompile.mjs <ident\|id>` | Draft ClojureScript for a compiled function: hiccup, subs, dispatches, and classes as readable `(css …)`. It is a reading draft, not code to paste. |
| `node tools/decompile.mjs --tree <component> [depth]` | Outline of the view tree below a component, for planning ports. |
| `node tools/css-table.mjs "us-… us-…"` | Readable `(css …)` for a class list. `--edn` regenerates `src/cljs/uni/classes.edn`, which the macro reads. |
| `npm run lint:requires` | Flags keyword references to namespaces the file doesn't require. |

### Porting rules learned so far

- **Require what you reference.** A sub or event referenced only by keyword may not be registered yet when
  it's used. `lint:requires` enforces this.
- **Side-effect registrations go in `app.modules`.** Namespaces that only add `defmethod`s or hooks (for
  example `file.state.select`) must be listed there, or they never load.
- **Subs can have side effects.** Some original subs dispatch or read localStorage (for example
  `navbar.state/pin-navbar?`). Keep that behavior, because the event trace and the stored keys depend on it.
- **`css` takes ordered pairs** (`(css :display :flex …)`), because map literals with more than 8 entries
  lose order and class order is part of the DOM. `cx` merges like the original: later classes win per
  property.
- **Timestamps are `goog.date.UtcDateTime`** (transit `DateTime`), created with `app.transit/now`.

## 7. Status

Last run: `parity/history.ndjson`. Baseline 15.5% (boot scenarios about 45%; others need UI).

| Phase | State |
|---|---|
| 0 Harness | ✅ Self-parity 99.9%. Oracle, decompiler, CSS table, and require lint are done. |
| 1 Runtime and data | ✅ `uni.flow` (events, dispatch-next, timed dispatch, subs with deps DSL, multi-subs), `red.hooks`, transit tags, `uni.core.vindex`, item store and subs, selection, panes, root view, navbar state, user items, local persistence, and boot. Fixture boot has 100% document parity. Empty boot is missing only the per-board viewport user item (Phase 3). |
| 2 Shell | ⏳ Started: `uni.core/css` and `cx` are done and tested against the original classes. Next is the view tree below. |
| 3–10 | Not started. |

### Next: the view tree to port (from `node tools/decompile.mjs --tree Qre`)

```
app mount (init-mode :default): [:div (css :display :flex :flex-direction :column :flex-grow 1 "& > *" …) [Vre]]
Vre  app-error-boundary        -> Qre  app shell
Qre  ine (color mode cookie), Ike, Ore(fragment) [E0a title, Jce, Nre, Sce, Mqe, Rqe, Fce, ghe, RDe, lGe, Yme, eRd]
Mqe  root view switch: $W.CX multimethod on root-view-id (:app.pane.layout.state/pane-layout -> DCg)
DCg  pane layout: RV context provider -> Wzh frame [CCg [HAg] [ACg]]
Wzh  frame (navbar padding) [nyh sidebar toggle+navbar, tyh, zyh, Dyh, AAg, Eyh, content]
nyh  KZe close-sidebar button (needs common tooltip $W.UP -> wrd/urd, hover $W.GP), uZe navbar body
```

Shared UI primitives to port first, because everything uses them: tooltip (`$W.UP`, `wrd`, `urd`,
`$W.Vqd`), hover tracker (`$W.GP`), icons (`$W.PP`, `use` sprite symbols, `icon.state/load-icons`),
buttons (`$W.TV`), and menus.

## 8. Deliberate differences

Record every intentional divergence here, with its reason. Probe-only additions (`?parity=1`) don't count.

- **Files are never discarded after being unselected** (`file.state.select`). The original keeps three
  recent files loaded and reloads others from the server on demand. The local library has no server, so
  discarding would lose data.
- **Workspace data loads up front.** The original loads members, member stats and integrations from the
  subscriptions and panels that read them (members lists, the backlinks panel). The local app loads them at
  startup and board mount, in the reference's trace order, from the local service answers (`app.api/request`).
- **Import completion** (`items.state.imp/backend-import`) only clears the pending import marker, because
  there is no import service.

- **Add page makes tabbed folders everywhere.** The original's workspace feature `:multipage` ("Enables
  creating multipages through the Add page actions") was on only in its development builds, so the
  reference build's menus have no Add page. It is on here, locally and with a server (`local.library/
  plan-features`): a board's, folder's or tabbed folder's actions menu starts with an Add page submenu, and
  the command menu has the Add page commands. Parity scenarios that open a board's actions menu or browse
  the command menu (162, 170, 200, 207, 465, 466, 462, 468 and the like) show that one extra row.

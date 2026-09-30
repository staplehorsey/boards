# Restoration evidence and remaining work

The original application code is retained, rather than recreating its appearance in a different editor. This does not establish complete runtime parity with the former hosted application. No original source maps or server code were available.

## Verified

`npm test` compares the original and recovered ASTs for all six JavaScript modules, ignoring only source positions and literal spelling. It also checks baseline hashes, atomic document replacement, stale-write rejection, previous-version backup, multipart asset assembly, and binary backup payloads.

`npm run test:e2e` drives the original UI with mouse and keyboard in an isolated library. It covers:

- Sticky-note placement and original rich-text input.
- Diagram shape placement and text.
- Undo, redo, object deletion and undoing deletion.
- Text, mind-map root, freehand stroke, connected shape/note connector.
- Wireframe mode and button component placement.
- Card mode, card creation and text, with a local task container.
- Native image chooser, attachment upload, and placement.
- Board creation, original title rename, switching, deletion and restore.
- Preserving IDs and rectangles for nine object types across switching and IndexedDB restoration with localStorage cleared.
- Full backup export and replacement restore, including binary assets.
- No runtime errors or missing HTTP resources in the covered workflows.

## Deliberate host changes

- Local identity replaces login; cloud synchronization and multiplayer watchers are disabled.
- Original sidebar, folder pages, creation controls, breadcrumbs, move picker, grid/list display, rename, and Trash components are reused. The original My boards menus contain browser save status and backup export/restore actions; the floating backup button and custom dialog have been removed.
- Account/team switchers, comment sidebar button, and cloud save status are suppressed at their original component boundaries. Some contextual team/comment controls remain in the original UI.
- The original workspace capability definitions are available locally, with a 64 MiB upload cap enforced by the local server.
- One CSS rule makes the invisible toolbar drag-preview icon ignore pointer events. Without it, the cached preview overlays its interactive icon and swallows clicks. No editor geometry or rendering functions were rewritten.
- Original Transit data and preferences are saved in browser IndexedDB; uploaded binary assets are also stored in IndexedDB. Old disk libraries migrate on first use.

The branding cleanup also changes `src/recovered/` and its cache inputs. The checksum manifest now describes the rebranded baseline, not the original capture. The previously hidden Share position now hosts the original Export panel, with team-sharing/embed tabs removed; the original renderer, preview, selection bounds, size/background controls, download and clipboard logic are retained.

## Present in the source, not comprehensively verified

Every original client module is retained, including diagram shape variants, wireframe components, nested mind maps, card stacks, groups, sections, tables, code, styling, rotations, resizing, arrangement, keyboard shortcuts, clipboard formats, search, presentation, themes, links, and export code. Their presence is not evidence that every path works without the old backend. Tests exercise representative tools, not every option or combination.

## Remaining gaps

- Original backend-dependent AI, template catalogs, remote link previews,  historical versions, and workspace-wide search need further local adapters or replacement services. Unknown API methods show a visible unavailable-service message and do not fake success.
- Collaboration, team membership administration, invitations, sharing and hosted integrations are intentionally outside the solo restoration.
- Native folder creation, nested boards, rename, moving/copying boards, navigation, deletion and restoration are adapted to local storage. Broader combinations such as copying large folder trees still need coverage.
- The original inspector module returned HTTP 404. It is recorded in `assets.json`; 228 of the 229 discovered static asset URLs were recovered. It was not requested by the tested editor workflows.
- Original ClojureScript source, descriptive variable names, comments, and module boundaries cannot be recovered perfectly from optimized JavaScript. The editable JS is formatted compiled source, not the original authoring repository.
- One active editor tab is supported. Concurrent multi-client changes are not merged. Session undo history is not persisted across closing the editor.
- General binary attachments, large/multipart browser uploads, all thumbnail formats, arbitrary nested-object restoration, and formats beyond the tested PNG export/clipboard still need broader browser coverage.

## Traceability

- `inputs.json`: original JavaScript hashes.
- `assets.json`: exact original asset paths, hashes, and missing-file results.
- `keywords.json`:  namespace/keyword strings recovered from original compiled assignments.
- `scripts/lookup.mjs SYMBOL`: prints original definitions by compiled symbol.
- `scripts/find-owner.mjs TEXT`: finds original function owners of literal strings.
- `?debug=1`: opt-in original-runtime diagnostic access.

A source-map URL referenced by the main bundle was checked, but its source-map host did not resolve. The supplied HTML provided startup configuration, not serialized boards or missing server implementation.

## Browser-only verification

`npm run test:browser` serves `dist/` using only static files and asserts that no API or local-storage HTTP endpoint was requested. It verifies IndexedDB persistence of notes/images after clearing localStorage, an offline reload, original PNG export of a selection versus the full board, actual PNG clipboard contents, and offline full-library backup/restore. The test also checks that single-board export excludes unrelated boards and assets.

Original PNG export is browser-native; it does not need the old imager service. The earlier gap list overstated this dependency before the original Share/Export panel was traced and restored.

## Native library restoration

`npm run test:library` exercises the original sidebar and folder components against a static host with no API. It creates nested folders and a board inside them, edits the board, moves it while preserving its identity/content, reloads offline with a folder selected, restores from IndexedDB without localStorage, deletes/restores through native Trash, copies a board with independent object IDs, verifies saved folder display settings and browser-rendered thumbnails, and exports the library. Folder ordering indexes are rebuilt from original item data on startup; legacy boards without ordering receive valid original order values. Container restoration initializes containers before inserting children so nested data survives any serialization order.

The adapter persists original per-item user data (including navigation and display preferences), materializes native copy jobs with remapped subtree IDs, commits native file/folder creations locally instead of waiting for a hosted acknowledgment, resolves original navigation routes from local item IDs, and renders board-card previews using the original browser image-export renderer. Native teams, account switching, inbox, promotional notices, remote recents, hosted template entry points and backlink feed are removed from this flow. The private section is labeled My boards. Cached and recovered source share the same rebranded baseline.

## Local identity cleanup

The app title, source strings, keyword names, clipboard identifiers, package metadata, backup envelope/download names, and database/cache identifiers now use Boards. Renamed compiled keywords have their cached hashes cleared so runtime-created keys still match. Cache inputs and formatted modules were changed together and their parity checks still pass against the updated baseline.

Branded SVG symbols and standalone/authentication logos were replaced with a neutral board mark. The promotional help menu was replaced with local backup guidance; company/contact components were removed. The asset inventory no longer downloads from a retired service, and static builds start with an empty output directory to avoid leaving renamed assets behind. Retired service references use the reserved `.invalid` domain.

A full case-insensitive text scan of project source, cached inputs, bundled assets and generated distribution found no former product-name or asset-host strings. User-created content, third-party dependencies, and previous browser databases are outside the source cleanup. The project directory is now `boards`; editor swap data and the previous Git object store were archived outside the repository before its initial clean commit. Previous databases are preserved as recovery copies; new saves use only the new database. Browser regression coverage includes schema-based database/image migration, previous backup envelopes, offline reload, PNG clipboard/export, and native board/folder management.

A subsequent visual audit of the 79 standalone image assets found a path-only export wordmark and a raster favicon. Both originals were moved to the external archive. The app uses a neutral SVG favicon and no export wordmark.

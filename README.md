# Boards

A local browser application restored from the supplied cached client (build `2026.12.205`, commit `5c8be40999590d80117515840b372c6bf5b87b1c`) with a browser storage adapter. The editor is the recovered application, including its original rendering, object models, interaction handlers, text engine, layout, and undo/redo code.

This is a working restoration, **not a verified claim of complete feature parity**. The browser cache did not contain server implementation or original source maps. See [restoration/STATUS.md](restoration/STATUS.md) for verified behavior and remaining gaps.

## Run

```sh
npm ci
npm start
```

Open **http://127.0.0.1:4173**. Use the original **My boards** sidebar to browse folders and boards. The **+** menu creates boards, folders, and tabbed folders; folder pages also have creation buttons. Rename with the original title control; use its menu to move, copy, or delete an item. The original toolbar has diagram, wireframe, and card modes.

Node.js 22+ is recommended. The server binds to loopback. Assets are included locally; normal editing does not require the original service. `PORT` and `DATA_DIR` can override the default port and storage directory.

## Browser-only use and offline use

```sh
npm run build:static
```

Publish the contents of `dist/` at the root of any HTTPS static host, or serve them over localhost. No application backend, database server, or account is required. Opening `index.html` directly with `file://` is not supported because browser storage/worker features require HTTPS or localhost.

The service worker caches the app and resources as they load. After an initial online visit, the editor and already-loaded assets work offline. A tool whose extra assets have never loaded may still need one online visit. Static hosts should route application URLs to `index.html`; a `_redirects` file is included for hosts that support it.

## Saving, image export, and backups

Boards, nested folders, their ordering, folder display settings, sidebar expansion, preferences, and uploaded images are saved in **IndexedDB in this browser**. They persist across reloads and browser restarts. Clearing site data, using another browser profile, or changing the site's origin creates a separate library. Use downloaded backups to transfer or protect your work. Browser storage availability still depends on browser settings and quota.

The **Export** control beside **Present** revives the original export panel, original preview, and original canvas renderer. It supports the whole board or selected objects, 1×/2× output, a background toggle, PNG download, and PNG clipboard copy. Select objects before opening Export to enable **Selection only**. Clipboard writing requires permission from the browser.

**My boards menu → Export this board** downloads the current board and its referenced images. Open the menu from the My boards sidebar row, or from **More** on the My boards page. Save status and backup actions use the original menu components. **Export all boards** downloads the complete library. **Restore backup** accepts either and replaces the current library after confirmation. The original **Trash** view lets you reopen deleted boards and folders and use their **Restore** control.

On the first visit through the included development server, existing `.local-data` boards/assets are copied into browser storage. The old disk files are left intact; subsequent edits save to the browser. The supported working model is one active editor tab; simultaneous changes are not merged. Undo history remains session state.

## Source

- `src/recovered/`: complete formatted JavaScript for main, shared runtime, spelling, wireframe library, syntax highlighting, and polyfill modules. These are editable source inputs to the running app. Compiled identifiers remain where the original names were not recoverable.
- `src/bridge.js`: local startup, identity, board initialization, persistence, and service adapters inside the original client closure.
- `src/bootstrap.js`, `src/browser-db.js`, `src/local-navigation.js`, `public/sw.js`: local boot, save transport, save status, and backups.
- `src/local.css`: one targeted pointer-input correction for the original toolbar's invisible drag preview.
- `scripts/server.mjs`, `storage.mjs`, `assets.mjs`: development HTTP server and legacy disk migration support.
- Cache inputs and editable source have both been rebranded; the project root inputs are the current rebranded baseline. `restoration/inputs.json` records checksums; `restoration/assets.json` inventories recovered assets and missing resources.
- `restoration/keywords.json`: recovered namespace/keyword names with compiled symbol names and original bundle line numbers.

`npm run build` combines the recovered source with the adapter. `npm run recover` reconstructs missing recovered files without overwriting existing edits; `-- --overwrite` intentionally regenerates all of them. `npm run assets` retries fetching the exact referenced static assets. No CDN dependency is needed at runtime for tested workflows.

## Validation

```sh
npm test
npm run test:e2e
npm run test:browser
npm run test:library
```

Unit checks compare parsed source syntax against all six original modules and verify document/asset persistence. The browser suite uses Chrome, an isolated temporary data directory, real mouse/keyboard input, and IndexedDB restoration with the localStorage recovery copy cleared. Set `CHROME_PATH` if Chrome is installed elsewhere. The default path is the macOS Chrome application.

The static-browser suite also runs with no API endpoints, disables the network, verifies image dimensions and actual PNG clipboard bytes, and exercises individual/full backups and offline restore.

The library suite exercises the original folder/sidebar components, nested board creation, rename, move, offline reload with a folder selected, Trash/Restore, independent board copies, local thumbnails, and saved list/grid preferences on a static-only host.

The optional `?debug=1` URL exposes `window.recovery` for inspecting the recovered runtime. It is not enabled on the normal app URL.

## Application identity

The app, backup downloads, storage, source strings, cached bundles, and logo artwork use the Boards identity. Retired service URLs are inert reserved-domain placeholders; the help menu no longer advertises the former service. Existing browser libraries are discovered by schema and copied atomically to the new database, including images. Previous databases remain recovery copies. Backup imports accept the previous version-one envelope after document validation. User-authored board content is not renamed.

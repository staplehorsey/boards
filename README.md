# Boards

A local browser application restored from the supplied cached client (build `2026.12.205`, commit `5c8be40999590d80117515840b372c6bf5b87b1c`) with a browser storage adapter. The editor is the recovered application, including its original rendering, object models, interaction handlers, text engine, layout, and undo/redo code.

This is a working restoration, **not a verified claim of complete feature parity**. The browser cache did not contain server implementation or original source maps. See [restoration/STATUS.md](restoration/STATUS.md) for verified behavior and remaining gaps.

## Getting started

Boards comes in four editions built from the same code: **Desktop**, **Personal**, **Team** and **Platform**. [docs/EDITIONS.md](docs/EDITIONS.md) explains who each one is for and what it includes. Boards move between all of them as `.boards` files.

On the first visit a short tour points out the toolbar, export and import, and, on a server, workspace settings. In the desktop app and in a browser, you can then open the **sample board**, which has one of every kind of object: sticky notes, shapes, connectors, text, lists and checklists, sections, a mind map, drawing and an image. It's an ordinary `.boards` file ([public/s/samples/sample.boards](public/s/samples/sample.boards)). Opening it imports a copy, so you can change it however you like and open a fresh one later.

### Desktop: "it's just an app"

No account and no server. Boards are saved on your computer.

```sh
npm ci
npm run desktop:start     # run from source
npm run desktop:dist      # or build an installer: desktop/release/
```

`desktop:dist` builds for the OS you run it on: a `.dmg` and `.zip` on macOS, an NSIS installer on Windows, and an AppImage and `.deb` on Linux. Use `desktop:dist:mac`, `:win` or `:linux` to pick one. Builds aren't signed unless signing keys are set in the environment; see [desktop/electron-builder.yml](desktop/electron-builder.yml).

- **Help → Open the Sample Board**, or **Take the Tour**.
- **File → Export…** saves the open board or folder as a `.boards` file. **Export All Boards…** saves the whole library.
- **File → Import…** (Cmd/Ctrl+O), double-clicking a `.boards` file, or dropping one on the window imports it as a copy.
- **File → Connect to a Server…** opens a Personal, Team or Platform server in its own window. To move a board between your computer and a server, export it from one and import it into the other.

`npm run desktop:test` runs the desktop unit tests and an end-to-end test that drives the real menus. On Linux without a display, it runs under `xvfb-run`.

### In a browser, no install

`npm ci && npm run next:build`, then serve `target/next`, `src/html` and `public` together (`npm run next:watch` does this on http://localhost:4180). Boards are saved in that browser. Right-click **My boards** in the sidebar to export everything, import a `.boards` file, open the sample board or take the tour again.

### Personal: "my own Boards, anywhere"

One container with built-in accounts and Postgres inside; no identity provider to set up:

```sh
docker build -t boards .
docker run -d -p 8080:8080 -v boards:/data -e PUBLIC_URL=http://localhost:8080 boards
```

**[docs/SELF-HOSTING.md](docs/SELF-HOSTING.md) is the step-by-step install, written so an agent can follow it.** A self-hosted server runs with `MODE=selfhost` (the default): collaboration, teams and sign-in, every feature on, and no billing, usage metering, reports or platform admin.

The first visit asks you to create the owner account. Put it behind any HTTPS proxy, or set `DOMAIN=boards.example.com` (with ports 80 and 443 published) to let the container get its own certificate. `docker compose up -d` does the same from this repository. See [docs/SERVER.md](docs/SERVER.md) for every setting.

### Team: "Boards for us"

The same container. In **Settings → Members**, invite people by email or link, give them roles and sort them into teams. Turn on Google, Microsoft or OIDC sign-in and require two-factor in **Settings → Sign-in**. **Settings → Export & import** moves a whole workspace in or out as a `.boards` file, and the board and folder menus export and import single boards, so moving between the desktop app and a server is export → import.

### Platform: "Boards as a service I sell"

`cp .env.example .env`, set `MODE=platform` and fill in the Platform section (domains, admin account, secrets, Stripe keys), then `docker compose --profile platform up -d`. This adds Postgres, Zitadel (an organization per workspace, with SSO and MFA) and Caddy (automatic TLS, including customers' custom domains); Stripe sells the Solo and Teams plans. People listed in `PLATFORM_ADMINS` get the **Platform admin** page (`/admin`): every workspace with its plan and status, comped plans and suspension. Details are in [Server and self-hosting](#server-and-self-hosting) below and in [docs/SERVER.md](docs/SERVER.md).

## Reimplementation in progress

A human-editable ClojureScript rewrite lives in `src/cljs/`. It uses the original libraries (React 19.2.8, Reagent,
re-frame, transit, malli) and the original namespace, event, and CSS class names. Its behavior is measured against
this restored build by a differential parity harness (`npm run parity`). See
[docs/REIMPLEMENTATION.md](docs/REIMPLEMENTATION.md) for the plan, tools, and status.

```sh
npm run next:watch        # dev build at http://localhost:4180
npm run parity            # score the rewrite against the reference build
```

## Server and self-hosting

`server/` is the open-source Rust backend: multi-tenant workspaces, members,
teams, invitations, sharing, live collaboration, custom domains, Stripe
billing (Solo and Teams plans) and an MCP endpoint for AI agents. Sign-in is
built in (accounts, invitations, two-factor, Google/Microsoft/OIDC single
sign-on), or Zitadel for the Platform setup. See
[docs/EDITIONS.md](docs/EDITIONS.md) and [docs/SERVER.md](docs/SERVER.md).

Host it yourself (Personal or Team): one container, Postgres inside.

```sh
docker build -t boards .
docker run -d -p 8080:8080 -v boards:/data -e PUBLIC_URL=http://localhost:8080 boards
```

Open it and create the owner account. `docker compose up -d` does the same
from this repository.

Sell workspaces (Platform): fill in the Platform section of `.env` (from
`.env.example`), then

```sh
docker compose --profile platform up -d   # adds Postgres, Zitadel, Caddy (automatic TLS) and Stripe billing
```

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
- `src/modules.json`: the runtime URL mapping for the six editable JavaScript modules.
- `public/s/css/`, `public/fonts/`, and the other `public/s/` directories: runtime styles, fonts, dictionaries, icons, and artwork.

`npm run build` combines the recovered source with the adapter. `npm run build:static` packages it with local assets. Duplicate capture bundles, recovery-only scripts, and generated recovery indexes are archived outside this repository. The spelling binary is embedded in its JavaScript module; no separate WASM file is needed.

## Validation

```sh
npm test
npm run test:e2e
npm run test:browser
npm run test:library
```

Unit checks validate all six runtime modules, the embedded spelling binary, and document/asset persistence. The browser suite uses Chrome, an isolated temporary data directory, real mouse/keyboard input, and IndexedDB restoration with the localStorage recovery copy cleared. Set `CHROME_PATH` if Chrome is installed elsewhere. The default path is the macOS Chrome application.

The static-browser suite also runs with no API endpoints, disables the network, verifies image dimensions and actual PNG clipboard bytes, and exercises individual/full backups and offline restore.

The library suite exercises the original folder/sidebar components, nested board creation, rename, move, offline reload with a folder selected, Trash/Restore, independent board copies, local thumbnails, and saved list/grid preferences on a static-only host.

The optional `?debug=1` URL exposes `window.recovery` for inspecting the recovered runtime. It is not enabled on the normal app URL.

## Application identity

The app, backup downloads, storage, source strings, cached bundles, and logo artwork use the Boards identity. Retired service URLs are inert reserved-domain placeholders; the help menu no longer advertises the former service. Existing browser libraries are discovered by schema and copied atomically to the new database, including images. Previous databases remain recovery copies. Backup imports accept the previous version-one envelope after document validation. User-authored board content is not renamed.

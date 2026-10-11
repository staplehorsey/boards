# Distribution: four targets, one client

Boards ships as four things built from this repository. This page is the plan
for building, releasing and connecting them, with what exists today (checked
by building it) and what's left as TODO lists. docs/EDITIONS.md says who each
edition is for; docs/SERVER.md documents the server.

| Target | For | One command | Output |
|---|---|---|---|
| **Web** (standalone) | anyone with a browser; no server | `npm run dist:web` | `dist/web/`: static files for any CDN |
| **Desktop** (Electron) | one person, offline, files on disk | `npm run dist:desktop` (`-- --linux`, `--mac`, `--win`) | `desktop/release/`: AppImage, deb, dmg, zip, NSIS |
| **Server** (self-hosted) | a person or a team | `npm run dist:server` | the `boards` container image |
| **Platform** | a host selling many workspaces | `docker compose -f deploy/platform.yml up -d` | the same image + Postgres, Zitadel, Caddy |

The web and desktop editions run the client in **local mode** (the library in
the browser's IndexedDB, or the Electron window's). The server serves the same
client in **server mode** (`GET /app-config` answers). A local edition can
also **connect** to a server and keep chosen boards in sync with it (below).

Legend: [x] done and verified here, [ ] to do. Files are relative to the
repository root.

---

## 1. Web: the standalone app on a CDN

### Today

- `npm run build:reference` still packages the **recovered reference build**
  (`src/recovered/`, `src/bridge.js`) into `dist/`, not the ClojureScript
  client. Verified: it builds in 2 s, 192 MB (149 MB of it the spelling
  dictionaries). It is the parity reference, not a product.
- The ClojureScript client's local mode works from `target/next` +
  `src/html` + `public` (`npm run next:watch`), with a service worker
  (`src/html/sw.js`) for offline use and `/local/assets/<id>` uploads in
  IndexedDB.
- Every path in the client is absolute (`/s/…`, `/js/main.js`,
  `/local/assets/…`, `/sw.js`), so the app must be served at the root of
  its origin.
- `sw.js` caches `/js/main.js` under a fixed cache name: a new release is
  only picked up network-first, and an old cache is never dropped.

### TODO

- [x] `npm run dist:web` (`scripts/dist-web.mjs`): a shadow-cljs release
  build with content-hashed module names, `index.html` pointing at it, the
  service worker's core list and cache name derived from the build, `public/s`
  and `public/fonts`, `_redirects` (SPA fallback), `_headers` (immutable
  caching for hashed files, no-cache for `index.html`/`sw.js`), and a
  `version.json`. Files: `scripts/dist-web.mjs`, `src/html/sw.js`,
  `package.json`.
- [x] The base path: by default the bundle is served at the root of an
  origin (`https://boards.example.com/`); see the sub-path item below.
- [x] Sub-path deployments: `npm run dist:web -- --base /boards` builds for
  `https://example.com/boards/`. The client gets the base as `app.base/path`
  (the router prefixes its paths with it and strips it from URLs; the service
  worker registers there); the static files' absolute paths (`"/s/…"`,
  `url(/fonts/…)`, `src="/js/…"`) are rewritten; `_redirects`/`_headers` name
  the base. The worker asks for the whole origin's scope so it can still
  answer the library's `/local/assets/<id>` (the host sends
  `Service-Worker-Allowed: /` with `sw.js`, which `_headers` does); without
  it, it settles for the base, and uploaded images still draw on boards
  (they are read from IndexedDB) but not where the page loads them by URL.
  `npm run test:web -- dist/web` checks either build. Files:
  `src/cljs/app/base.cljs`, `src/cljs/red/router.cljs`,
  `src/cljs/local/service_worker.cljs`, `src/html/sw.js`, `scripts/dist-web.mjs`.
- [x] `--no-dictionaries` for hosts with file-count or size limits (the
  spelling packs are 149 MB; they load only when a language is chosen).
- [ ] CDN deploy: a CI job that uploads `dist/web/` (see "CI and releases").
  **Decision needed:** which host (Cloudflare Pages, Netlify, S3 +
  CloudFront, GitHub Pages) and which domain.

## 2. Desktop: Electron

### Today

- `desktop/`: `main.cjs` serves the release client from `desktop/app`
  under `boards://app/` with a strict CSP; IPC for save/open dialogs,
  `.boards` file association, drag and drop, single instance, recent
  servers; **File → Connect to a server…** opens a server in its own window
  and session (`desktop/connect/`).
- `npm run desktop:dist:linux` builds here (see "Verified builds").
- Auto-update is off (`setupAutoUpdates` is a TODO; `publish: null`).
- Signing is wired to the standard electron-builder environment variables but
  no identities exist.

### TODO

- [x] `npm run dist:desktop` at the root, with platform variants
  (`dist:desktop:linux|mac|win`). Files: `package.json`.
- [x] The app version comes from the root `package.json` (one version for all
  targets): `desktop/scripts/copy-client.mjs` stamps `desktop/app/BUILD.json`
  and electron-builder's `extraMetadata.version`.
- [ ] Auto-update with `electron-updater` and a `publish` provider in
  `desktop/electron-builder.yml`; channels `latest` and `beta` from the
  version's pre-release tag. **Decision needed:** where updates are served
  (GitHub Releases or a generic HTTPS server).
- [ ] Signing in CI. **Decision needed:** an Apple Developer ID (certificate,
  team id, notarization credentials) and a Windows code-signing certificate
  (or Azure Trusted Signing). Without them, macOS Gatekeeper and Windows
  SmartScreen warn on first launch.
- [x] Sign in to a server *from the app window* and sync boards (see
  "Connecting a local edition"), instead of only opening the server in a
  separate window. Files: `desktop/main.cjs`, `desktop/preload.cjs`.

## 3. Server: self-hosted (Personal and Team)

### Today

- `Dockerfile`: three stages (client release build, `cargo build --release`,
  a Debian runtime with Postgres 15, Chromium for page snapshots and Caddy).
  `deploy/entrypoint.sh` starts Postgres inside the container when there's no
  `DATABASE_URL`, Caddy when `DOMAIN` is set. `docker compose up -d` runs it.
- Verified: see "Verified builds".
- No image is published (`ghcr.io/staplehorsey/boards` is a placeholder name).

### TODO

- [x] `npm run dist:server` (`scripts/dist-server.mjs`): `docker build` with
  the version as a label and tag (`boards:<version>` and `boards:latest`),
  `BOARDS_VERSION` passed into the build so the server reports it. Files:
  `scripts/dist-server.mjs`, `Dockerfile`, `package.json`.
- [x] `.dockerignore`, so the build context doesn't send `node_modules`,
  `target`, `server/target`, `desktop/` and `dist/`.
- [ ] Multi-arch images (`linux/amd64,linux/arm64`) with `docker buildx` in
  CI, pushed to a registry. **Decision needed:** the registry and image
  name (GHCR under which org?).
- [ ] An image without Chromium (`--build-arg SNAPSHOTS=0`) for small
  servers: Chromium is most of the runtime image and only page snapshots use it.
- [x] Backups: document `pg_dump` from the internal Postgres
  (`docker exec … pg_dump`) and `/data/assets`. Files: docs/SERVER.md.

## 4. Platform: many teams and workspaces

### Today

- `docker compose --profile platform up -d` adds Postgres, Zitadel and Caddy
  (on-demand TLS for custom domains); `PLATFORM_ADMINS` gets `/admin`
  (`server/src/platform.rs`: list workspaces, comp a plan, suspend).
- The platform compose shares one file with the single-container setup, so a
  platform operator reads past the Personal settings.

### TODO

- [x] `deploy/platform.yml` (a compose file of its own) and
  `deploy/platform.env.example`, with every multi-tenant setting in one
  place, and docs/PLATFORM.md: DNS, first start, admins, billing, custom
  domains, backups, upgrades and scaling notes. Files: `deploy/`, `docs/`.
- [x] Scaling past one server process: `HUB_BUS=postgres` fans live updates
  out through Postgres `LISTEN/NOTIFY` (server/src/bus.rs), and rate limits
  count in Postgres too (docs/PLATFORM.md, Scaling).
- [x] Uploads on object storage (S3-compatible: `S3_BUCKET` and friends,
  server/src/storage.rs; local disk stays the default) instead of `/data/assets`, for
  replicas and for size. Files: `server/src/assets.rs`.
- [x] Per-workspace usage in `/admin` and its CSV export (`/admin/usage.csv`,
  server/src/usage.rs); each workspace sees its own under Settings → Usage.

---

## Connecting a local edition to a server

### Sign-in

A local edition can't use the server's session cookie (another origin, or
`boards://app`), so it signs in once and gets an **API token** for the
account:

1. The user enters a server address (**Sync with a server…** in the My
   boards menu, **File → Sync with a Server…** on the desktop, or any
   server-feature prompt).
2. The client reads `GET <server>/app-config` (CORS-enabled) to check it's a
   Boards server and that the versions are compatible (below).
3. It opens `GET <server>/auth/connect?client=<name>&origin=<its origin>&state=<random>`
   in a popup (web) or a sign-in window (desktop). The server asks the user
   to sign in if needed, then shows **"Allow Boards on <origin> to use your
   account?"**.
4. On **Allow**, the server creates an API token for the account (named
   after the client, listed and revocable with the other tokens) and passes it
   back: to the opener with `postMessage(…, origin)` (web), or through the
   `/auth/connect/done#…` URL the desktop's main process watches for.
5. The client keeps `{server, token, user, workspace}` in the browser
   (IndexedDB) and calls `<server>/api/<action>` with `Authorization: Bearer`.
   The server answers cross-origin requests that carry no cookies (CORS:
   any origin, `authorization` and `content-type` headers, no credentials),
   so a token is the only way in.
6. **Sign out** revokes the token on the server (`POST /auth/connect/revoke`
   with the token) and forgets it locally.

TODO:

- [x] Server: `/auth/connect` (consent page), `/auth/connect/done` and
  `/auth/connect/revoke`, a token per connected client. Files: `server/src/connect.rs` (new),
  `server/src/main.rs` (routes).
- [x] Server: CORS (any origin, no credentials) for every route. Files:
  `server/src/main.rs`.
- [x] Client: `app.api` calls with a base URL and a bearer token, for a
  connection that isn't the page's own server. Files: `src/cljs/local/remote.cljs`
  (new).
- [x] Client: the connect dialog (address, version check, popup, result).
  Files: `src/cljs/local/sync_views.cljs` (new).
- [x] Desktop: a sign-in window that catches `/auth/connect/done`. Files:
  `desktop/main.cjs`, `desktop/preload.cjs`.

### Sync of local boards (`src/cljs/local/sync.cljs`)

- **Choose boards to upload.** The sync dialog lists the library's boards and
  folders; the chosen ones are written to the server, with the same item ids,
  into the workspace's My boards. Each stays linked: the library keeps working
  offline, and the link syncs whenever the server can be reached.
- **The protocol** is the server's `items.sync` (docs/SERVER.md): one call
  writes our changes and answers everything that changed after the last
  `stag`; the live socket says when to ask. Items are converted with `items.sync.wire` (the same wire format and
  `writable-types` as live sync in `items.realtime.state`), and the server's
  changes are merged in with live sync's own `apply-remote-items`. A sync runs
  every 15 s while the page is visible, when the browser comes back online,
  and 2 s after local edits.
- **The base.** For every linked item the client remembers a signature of
  the version both sides last agreed on (`local.sync.merge`: type, parent,
  deletion and data, independent of map order), so each side's change is told
  apart from the other's:

  | Local since base | Server since base | Result |
  |---|---|---|
  | changed | unchanged | written to the server |
  | unchanged | changed | applied locally |
  | changed | changed, same content | nothing to do |
  | changed | changed, differently | **conflict** |
  | deleted | changed | the server's version is restored locally (an edit beats a delete) |
  | changed | deleted | written back to the server (an edit beats a delete) |

- **Conflicts lose nothing.** The local version wins on both sides (it's the
  one the person is looking at), and the server's version is kept in the
  conflict list of the sync dialog with **Use the server's** (which puts it
  back, and syncs that) and **Keep mine**. The server also has the overwritten version in
  the board's history (time machine).
- **Ids.** A board's items keep their ids on the server; a board belongs to
  one workspace (the server refuses an item from another), so a board is
  linked to at most one server. A copy (Duplicate) gets new ids and can go to
  another.
- **Unlink** stops syncing; both copies stay.

TODO:

- [x] The engine: links, base, three-way merge, conflicts, persisted in
  IndexedDB. Files: `src/cljs/local/sync.cljs`, `src/cljs/local/sync/merge.cljs`.
- [x] The sync dialog: choose boards, status, conflicts, unlink, sign out.
  Files: `src/cljs/local/sync_views.cljs`, the My boards menu.
- [x] Tests: the merge rules (`src/test/local/sync/merge_test.cljs`), a
  browser test of a local page signing in to a dev server and syncing both
  ways, with a conflict and a reload (`tests/editions/local-sync.mjs`), and
  the desktop's sign-in window (`desktop/test/electron-e2e.mjs`).
- [x] Live updates while connected: while boards are linked, the client keeps
  a socket on `/api/events.sub` with the token as a WebSocket protocol
  (`["boards", "bearer.<token>"]`: `auth.rs` reads `bearer.<token>` from
  `Sec-WebSocket-Protocol`, `ws.rs` answers the `boards` protocol), and an
  `items` frame from another connection starts a round at once (its own
  writes carry its connection, so their echo doesn't). The 15 s timer only
  runs while the socket is down; it reconnects with backoff.
- [x] Uploaded files in synced boards (`local.sync.assets`): a file keeps its
  id on both sides. Going up, `/local/assets/<id>` reads `/assets/<id>` and
  each file a write refers to (by URL or `:attachment-id`) is uploaded first
  (`attachment.initiate-upload` with that id, one part, complete) unless the
  server has it; coming down, the server's `/assets/<id>` reads
  `/local/assets/<id>` and missing files are downloaded into the library
  first. A file that fails to upload is reported in the dialog and tried
  again next round; the library's own extras (`<id>.thumbnail`) stay local.
- [ ] Boards created on the server (or by others) inside a linked folder come
  down (they do), but whole new server boards outside linked folders are not
  offered: a "Download from server" list.
- [ ] Opening the server workspace itself in the desktop window (today:
  File → Connect to a Server… opens it in its own window).

### Server-feature prompts (`src/cljs/local/sync_views.cljs`)

Where a feature needs a server, the local editions show it and explain,
instead of hiding it or failing:

| Feature | Where |
|---|---|
| Share (people, teams, links, public links, passwords) | the board's Share button |
| Invite people | the My boards menu → Invite people… |
| Inbox and email notifications | the sidebar's Inbox |
| AI ideas and agents (MCP) | the My boards menu → AI agents (MCP)… |
| Save as template for a team | the board's menu → Save as template… |
| Comments from others | the comments panel's foot |
| Voting | the voting panel's Start voting |
| History (the time machine) | the action bar's time machine |

Each opens the same dialog. Signed out: **Sign in to a server** (the sign-in
above) or **Set up your own** (two commands: clone and `docker compose up -d`,
and a link to docs/EDITIONS.md). Signed in: **Sync it** (the board), and once
it syncs, **Open it on the server** to do it there. The prompts don't show in
parity runs (`?parity`), which compare the local app with the reference build.

TODO:

- [x] The prompt dialog and its entry points (the table above). Files:
  `src/cljs/local/sync_views.cljs`, and a few lines in each feature's view:
  `items/share/views.cljs`, `navbar/views.cljs`,
  `items/views/titlebar/actions_menu.cljs` (other lanes' files).
- [x] Prompts for comments from others (a line at the foot of the comments
  panel), voting (Start voting) and history (the time machine button). Files:
  `board/comment/sidebar.cljs`, `board/voting/state.cljs`,
  `board/actionbar/views.cljs` (a few lines each).
- [ ] Once signed in, those entry points act on the *server copy* of a
  synced board (share it, open its comments) instead of prompting.

### Boards in this browser, before an account (`src/cljs/local/browser_boards.cljs`)

Someone who opens a share link without an account can make boards of their own:

- The share link's sidebar has **Your own boards**: **New board**, and once there are some,
  **Your boards (N)**, with Sign up (when the server's sign-in has one: Zitadel; the built-in
  sign-in makes accounts from invitations) and Log in.
- They open the **browser library**: the local edition (its IndexedDB library), on the server's
  own address. `app.server/load!` answers it for a visitor, or someone not signed in, who asked
  for it (`?browser`) or chose it before and opens the app's address; `app.main` then boots the
  local edition. Its sidebar links back to the share links opened (localStorage), and offers to
  sign up or log in; so do the prompts of what needs an account (local.sync-views).
- **Logging in** comes back with `?bring=1`: the app offers to bring the boards along. The
  library goes to the server as one `.boards` file (`workspace.import`, as Import… does) into My
  boards of the person's own workspace, and the browser's library is emptied (its last snapshot
  kept aside in IndexedDB as `state/moved-<time>`). "Not now" asks again only when the boards change.

`tests/server/browser-boards.mjs` goes through it: a visitor makes a board, reloads, goes back to
the share, logs in and brings it along.

### Version handshake

- One version for every target: the root `package.json`. The client gets it
  as `app.version/version` (a closure define set by the build); the server as
  `BOARDS_VERSION` (set by `dist:server`, else its Cargo version).
- A **protocol number** (`app.version/protocol`, `server::PROTOCOL`, today 1)
  changes only when the wire format or the API changes incompatibly; each side
  states the oldest of the other it supports (`min-client-protocol` from the
  server, `min-server-protocol` in the client).
- `GET /app-config` answers `version`, `protocol` and `min-client-protocol`.
- The connect flow refuses an incompatible server with a message that says
  which side to update. In server mode, a client older than the server (a
  cached page) shows **"Boards was updated: reload"**.

TODO:

- [x] `app.version` (client), `version`/`protocol`/`min-client-protocol` in
  `/app-config` (server), the check in the connect flow and at server-mode
  boot. Files: `src/cljs/app/version.cljs` (new), `server/src/domains.rs`,
  `src/cljs/app/main.cljs`, the build scripts.

### Import and export between editions

- `.boards` files move boards between every edition (docs/EDITIONS.md,
  "Portability"); the desktop app, the web app, `workspace.export/import` and
  MCP write the same format. [x] exists.
- [ ] A round-trip test across editions in CI: export from the web build,
  import on a server, export again, import on desktop, compare
  (`tests/desktop/roundtrip.mjs` covers desktop ↔ server today).

---

## CI and releases

Drafted, not yet confirmed: `.github/workflows/ci.yml` (the gates, on every push and pull
request) and `.github/workflows/release.yml`. The release workflow
(`.github/workflows/release.yml`), on a tag `v<version>`:

| Job | Runs on | Does | Artifacts |
|---|---|---|---|
| test | ubuntu | `npm ci`, `lint:requires`, `next:test`, `cargo test` (Postgres service), parity 01-boot | — |
| web | ubuntu | `npm run dist:web` | `boards-web-<version>.tar.gz`; deployed to the CDN (channel by tag) |
| desktop-linux | ubuntu | `npm run dist:desktop:linux` | AppImage, deb, `latest-linux.yml` |
| desktop-mac | macos | `npm run dist:desktop:mac` (signed, notarized) | dmg, zip, `latest-mac.yml` |
| desktop-win | windows | `npm run dist:desktop:win` (signed) | NSIS exe, `latest.yml` |
| server | ubuntu | `docker buildx` amd64+arm64, push `:<version>`, `:<major>.<minor>`, `:latest` (stable only) | image |
| release | ubuntu | a GitHub release with the above and notes | — |

- **Versioning:** semver in the root `package.json`; `npm version` bumps it,
  the tag triggers the release. Pre-releases (`1.2.0-beta.1`) go to the
  `beta` channel: the desktop updater's `beta` channel, the image's `:beta`
  tag, and the CDN's preview deployment.
- **Secrets the workflow needs** (none exist yet): CDN deploy token, registry
  token, `CSC_LINK`/`CSC_KEY_PASSWORD`, `APPLE_ID`/
  `APPLE_APP_SPECIFIC_PASSWORD`/`APPLE_TEAM_ID`, `WIN_CSC_LINK`/
  `WIN_CSC_KEY_PASSWORD`.
- [x] Draft the workflows (GitHub Actions, unconfirmed). Every publishing step
  is skipped until its placeholder is set: `vars.BOARDS_IMAGE` (+
  `REGISTRY_USERNAME`/`REGISTRY_PASSWORD`) pushes the multi-arch image;
  `vars.WEB_DEPLOY_COMMAND` (+ `WEB_DEPLOY_TOKEN`) uploads `dist/web`; the
  signing secrets sign the installers. Without them a tag gives a draft GitHub
  release with the web tarball, the unsigned installers and the image as a
  tarball.
- [ ] Desktop auto-update (`electron-updater`, a `publish` provider): waits for
  the update-server decision.

## Decisions needed

1. **CDN** for the web edition: host and domain.
2. **Container registry** and image name.
3. **Desktop signing:** Apple Developer ID and notarization account; Windows
   certificate.
4. **Desktop updates:** GitHub Releases or a generic update server.
5. **CI:** GitHub Actions on this repository (the plan above), or another.

## Verified builds

Built in this container (Linux x64, Node 22, Docker 29) on 2026-10-07:

| Command | Result |
|---|---|
| `npm run build:reference` | the reference build in `dist/` in 2 s (192 MB, 149 MB of it spelling dictionaries) |
| `npm run dist:web` | `dist/web/` in 4.5 min (174 MB, one hashed `js/main.<hash>.js`); `npm run test:web` serves it like a CDN (SPA fallback only) and checks boot, the versioned service worker, the fallback and an offline reload: passes |
| `npm run desktop:dist:linux` | `Boards-0.1.0-linux-x86_64.AppImage` (131 MB) and `Boards-0.1.0-linux-amd64.deb` (105 MB) in 10.5 min (electron-builder 26.15.3 downloads Electron, AppImage tooling and fpm); `npm run desktop:test` (unit + Electron end-to-end under xvfb) passes |
| `npm run dist:server` (`docker build`) | **not built here**: Docker Hub answered 429 (rate limit) for the `rust`, `eclipse-temurin` and `caddy` base images, and with them (pullable through `mirror.gcr.io`) the build needs ~5 GB of disk this shared container didn't have. An image built from the previous Dockerfile (`boards:test`) exists here; the changes since are the version build argument, `server/build.rs` and `.dockerignore`. Build it once on a machine with room. |
| `docker compose -f deploy/platform.yml config` | valid with the required settings; refuses to start without them (`POSTGRES_PASSWORD`, `ZITADEL_MASTERKEY`, domains, admins) |

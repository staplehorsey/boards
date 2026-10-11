# Boards

Whiteboards, docs and tasks, together: an open-source, human-editable ClojureScript port of a commercial app, with a Rust server for live collaboration. Run it as a desktop app, in a browser, or on your own server.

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
the reference build (below) by a differential parity harness (`npm run parity`). See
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

## The reference build

The original app, recovered from its cached client (build `2026.12.205`), is the spec the port is measured against. `src/recovered/` holds its formatted JavaScript and `src/bridge.js` its local host adapter; `npm run build:reference` packages them with the assets in `public/` as a static site in `dist/`, which the parity harness serves next to the port. It is a reference, not a product. [restoration/STATUS.md](restoration/STATUS.md) records how it was restored.

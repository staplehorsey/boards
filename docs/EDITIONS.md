# Who runs Boards, and how

One codebase and one server binary. What you get depends on how it's packaged
and configured. Data moves between all of them as `.boards` files.

| | **Desktop** | **Personal** | **Team** | **Platform** |
|---|---|---|---|---|
| For | one person, on their computer | one person, on their server | a team, on its server | a host whose customers pay for workspaces |
| Get it | download the app (macOS, Windows, Linux) | `docker run` one container | `docker run` one container (or compose) | `docker compose --profile platform up` |
| Sign-in | none | built-in: one owner account | built-in accounts + invites; optional SSO | Zitadel: SSO, MFA, an organization per workspace |
| Data | on disk, in the app | Postgres inside the container (`/data` volume) | same, or an external Postgres | external Postgres |
| Billing | — | — | — | Stripe: Solo / Teams plans |
| Custom domains | — | — | optional | per workspace, automatic TLS |
| AI agents (MCP) | — | yes | yes | yes |
| Sharing with people outside, history, voting, templates | — | yes | yes | yes |

## The story for each

### Desktop: "it's just an app"
Install it and start drawing; no account, nothing to configure. Boards save
on your computer. A short tour shows the way around, and **Help → Open the
Sample Board** imports a board with one of every kind of object. **File → Export** writes a `.boards` file and **File →
Import** opens one. **File → Sync with a Server…** signs in to a Boards
server and keeps the boards you pick in sync with your workspace there: they
stay on your computer and work offline (docs/DISTRIBUTION.md). **File →
Connect to a server…** opens a server's own app in a window. Sharing,
inviting people, the inbox and agents say they need a server, and offer to
sign in to one or set one up.

### Personal: "my own Boards, anywhere"
docs/SELF-HOSTING.md is the step-by-step install (for a person or an agent). Personal and Team run
with `MODE=selfhost`, the default: what collaboration, teams and sign-in need, and no billing,
usage, reports or platform admin.

```
docker run -d -p 8080:8080 -v boards:/data -e PUBLIC_URL=http://my-server:8080 ghcr.io/staplehorsey/boards
```
(The image isn't published yet: build it first with
`docker build -t ghcr.io/staplehorsey/boards .` from this repository.)
On the first visit, Boards asks you to create the owner account. That's it:
Postgres runs inside the container (its data in `/data/postgres`, uploads in
`/data/assets`), and there's no identity provider to set up. Put it behind
any HTTPS proxy, or let Boards get its own certificate:

```
docker run -d -p 80:80 -p 443:443 -v boards:/data -e DOMAIN=boards.example.com ghcr.io/staplehorsey/boards
```

`docker compose up -d` in the repository does the same (settings in `.env`,
see `.env.example`).

### Team: "Boards for us"
The same container. In **Settings → Members**, invite people by email or
link, give them roles and sort them into teams. Turn on Google, Microsoft or
any OpenID Connect sign-in, or require two-factor sign-in, in **Settings →
Sign-in**: Boards signs people in with those providers itself, so there's no
identity provider to run (SAML needs the Platform setup's Zitadel). Set
`SMTP_URL` to email invitations and password resets, and `DATABASE_URL` to
use an external Postgres instead of the one inside.

### Platform: "Boards as a service I sell"
The server runs with `MODE=platform` (deploy/platform.yml sets it).
`docker compose --profile platform up` adds Zitadel (each workspace is its
own organization with its own SSO and MFA), Caddy (TLS for every customer's
custom domain) and Stripe billing (a 14-day trial; Solo $48 a year; Team $600 a year with 10 editor seats and 10-seat packs at $500; viewers free: docs/PRICING.md). The
**Platform admin** page (`/admin`, for the emails in `PLATFORM_ADMINS`)
lists every workspace with its owner, plan, members, boards and status, and
can comp a plan (Stripe then leaves it alone) or suspend a workspace (nobody
can open it until it's unsuspended).
Customers manage their own members, teams, SSO, domains and billing from
their workspace's Settings, the same as Team users.

## What the page does on a server (every server edition)

The desktop app and the browser run the same client; with a server behind it
they gain what needs one:

- **Sharing:** a board or folder can be shared with a person by email, a team
  or a link, as viewer or editor. People who aren't members open it as guests
  (read-only or editable, live), and the navbar lists what others shared with
  them.
- **History:** the **time machine** steps through a board's changes. The
  server keeps `ITEM_LOG_RETENTION_DAYS` of them (default 90, 0 keeps
  everything); older changes that newer ones replaced are forgotten, never the
  boards.
- **Voting:** start a session with a number of votes each (and optionally a
  timer through the API), vote on objects, see only your own votes until it
  ends, then the totals.
- **Templates:** **Save as template** copies a board into a Templates folder;
  the toolbar's Template tool inserts one into a board or starts a new board
  from it.
- **Images and files:** files of any type can be added, and images cropped
  (Freeform or Square). With billing on, a workspace without a paid plan is
  limited to 10 MB a file and 1 GB in all; with billing off there are no
  limits.
- **Links:** pasted or added links show their page's title and icon, and a
  link with a picture is a card. The server fetches only public web
  addresses.
- **AI ideas:** with `ANTHROPIC_API_KEY` set, the sparkles button on a mind
  map node writes new ideas as child nodes; without it the button is off.
- **Plans:** only with billing on: a workspace without a paid plan can create
  50 board objects a month, and the toolbar says so when they are used up.
- **Your settings** follow you to every browser, and changes to your role or
  your workspace's plan show without a reload.

Without a server (the desktop app on its own) none of this applies: boards
are yours alone, and links show their address.

## Workspace settings (every server edition)

One place, in plain language, whatever runs underneath:

- **General:** name, icon, leave or delete the workspace.
- **Members:** list, invite (email or link), roles (Owner, Admin, Member,
  Viewer), remove, pending invites.
- **Teams:** create teams, add people, share boards with a team.
- **Sign-in:** password sign-in on/off, Google / Microsoft / OIDC / SAML,
  require 2FA. Boards configures Zitadel (or its built-in accounts) behind
  the scenes.
- **Domains:** a custom domain for the workspace, and "anyone with an
  @acme.com email can join".
- **Billing** (Platform): plan, upgrade, invoices and payment method (Stripe
  portal).
- **Developers:** API tokens, the MCP URL and a copy-paste config for
  Claude and other agents.
- **Export & import:** download the whole workspace as a `.boards` file, or
  import one.

## Portability: `.boards` files

A `.boards` file is a zip:

```
manifest.json      format "boards/1", what's inside, exported-at, source
items.ndjson       one item per line, as on the wire (data in transit-JSON)
assets/<id>        uploaded files
```

- **Export** works for a board, a folder or a whole workspace, from every
  edition. The desktop app, the server API (`workspace.export`) and the MCP
  tool `export` all write the same format.
- **Import** reads into any workspace. Ids are remapped, so importing twice
  makes copies instead of clashing. Members and shares aren't carried over;
  only content is.
- The old local backup format (`boards-backup-v1`) imports too.
- Uploads are referred to inside items by URLs ending in `/assets/<id>`
  (a server's `https://host/assets/<id>`, the desktop's
  `/local/assets/<id>`). Importers store the files again and point those
  URLs at their copies, so a board moves between the desktop and any server
  with its images.
- In the app: **Settings → Export & import** (the whole workspace), and
  **Export…** / **Import into folder…** on a board's or folder's menu. On a
  server those go through `workspace.export` / `workspace.import`
  (docs/SERVER.md).

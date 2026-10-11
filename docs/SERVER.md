# Boards server

The open-source backend for the Boards client (`src/cljs`). Written in Rust,
it hosts many organizations from one deployment, and is just as easy to run
for a single team.

## Goals

- **Multi-tenant hosting.** One deployment serves many organizations
  (workspaces). Each has its own members, teams, boards, billing and,
  optionally, its own domain.
- **Easy self-hosting.** One container (`docker run … -v boards:/data`)
  is a whole server, Postgres included, with built-in sign-in. `docker
  compose --profile platform up` adds the identity provider (Zitadel) and
  Caddy (TLS, custom domains) for hosting many organizations. Billing is off
  unless configured.
- **Teams and sharing just work.** Workspaces, teams, invitations, roles,
  per-item sharing and domain-based joining follow the original app's model,
  so the client's existing views drive them.
- **Live collaboration.** Edits stream to everyone on a board in real time,
  with presence (cursors, selections).
- **AI agents.** An MCP endpoint lets any agent read and edit everything a
  user can, through scoped API tokens.
- **Billing.** Stripe, with two plans: Solo ($2.99/month, one user) and Teams
  ($299/month, unlimited members).

## Architecture

```
browser (Boards client, cljs)
   │  HTTPS: POST /api/<action>, GET /auth/*, /assets/*
   │  WSS:   /api/events.sub   (sync + presence)
   ▼
Caddy (TLS, on-demand certificates for custom domains)
   ▼
boards-server (Rust: axum + tokio + sqlx)
   ├── Postgres (items, orgs, members, billing state, sessions)
   ├── Zitadel (OIDC identity provider: login, orgs, invites)
   ├── Stripe (checkout, customer portal, webhooks)
   └── object storage (local disk or S3-compatible) for uploads
```

### The server (`server/`)

One crate, `boards-server`, with a module per concern:

| module | role |
|---|---|
| `main`, `config`, `state`, `error` | startup, settings from the environment, shared state, API errors |
| `api` | `POST /api/<action>`: the account, workspace, items and link actions |
| `items`, `transit`, `portability` | the item store and its writes (each also logged for history), the transit codec, `.boards` export and import |
| `ws`, `hub`, `account_events` | the live socket, per-workspace and per-user broadcast channels, account events |
| `auth`, `accounts`, `sso`, `oidc`, `zitadel`, `domains`, `platform` | sessions and API tokens, built-in accounts, sign-in providers, Zitadel, custom domains, the Platform admin page |
| `workspaces`, `teams`, `sharing` | members and roles, teams, shares and guest access |
| `billing` | Stripe, plans, object and upload limits |
| `assets` | uploads in parts and downloads |
| `voting` | voting sessions and votes |
| `notifications` | the inbox (mentions, replies, comments, assignments), board follows, who a comment can mention |
| `links`, `snapshot` | link.enrich, the page-title fetcher; link.snapshot, page pictures from a headless Chromium |
| `ai`, `ai_chat` | AI idea generation and the agent chat (Anthropic Messages API) |
| `emojis`, `favorites`, `requests`, `task_export` | custom emojis, each user's favorites, requests for editor or item access, the tasks CSV |
| `mcp` | the MCP endpoint (tools over the same store) |
| `mail`, `pages` | email, the server-rendered pages |

## Data model

The client already holds everything as **items** (`items.state`): each item
has an `item-id`, `parent-id`, `item-type` (`:workspace`, `:section`,
`:folder`, `:file`, `:object`, `:trash`, …), `data`, and a `stag` (a
per-item version). The server stores items the same way:

- `items(item_id uuid pk, workspace_id, parent_id, item_type text, data
  jsonb, stag bigint, created, updated, deleted)`: `data` holds the client's
  transit-encoded payload. The server reads only what it needs
  (titles for search, sharing policy).
- `workspaces` (organizations: name, plan, Stripe customer, Zitadel org id,
  its last stag), `members` (workspace, user, role: owner/admin/member/viewer),
  `teams` and `team_members`, `invitations`, `domains` (custom domains and
  join-by-email-domain), `users` (name, email, built-in credentials, and
  `data`: the user's settings as transit text), `sessions`, `api_tokens`,
  `stripe_events` (webhook idempotency), `settings`, `sso_providers`,
  `password_resets`.
- `shares` (a board or folder shared with a user or a team, as viewer,
  commenter or editor), `item_public` (an item's public access: `access`,
  the password's hash, `allow_visitor_updates`; migration `0035`) and
  `public_visits` (who opened an item by it, and entered its password).
- `emojis`, `favorites`, `role_requests` and `access_requests` (migration `0015`).
- `assets` (uploads: parts, size, state) and the files themselves under
  `STORAGE_DIR`.
- `item_log` (every logged change to a board's objects and the board, for
  history mode; see "History retention") and `voting_sessions` and `votes`.
- `notifications` (one row per person told of something: reason, actor, the
  item, board, comment and thread it is about, read and deleted times) and
  `board_follows` (boards whose comments a person gets all of).
- Migrations `0001` to `0015` run when the server starts (`sqlx::migrate!`).

### Sync (`items.sync`, `/api/events.sub`)

- The workspace-wide `stag` is a monotonic counter (a Postgres sequence per
  workspace). Every item write takes the next value.
- `items.sync {:since stag}` returns the items changed since `stag`.
  `items.get-last-stag` returns the current one.
- **Who changed an item, and when (the original's "modified by").**
  - **Where it's answered:** an item carries `updated` and `updated-by`, its last writer (`items.updated_by`, migration 0039). `items.sync` since a stag, `items.get`, `items.list`, a write's answer and live updates include them.
  - **Boards and docs:** writing objects, doc blocks or table parts also sets their board's or doc's `updated` and `updated-by` to now and the writer. That happens once per board per write, in the same statement, and doesn't change the board's stag, so the board isn't sent again. Folders show when a board was last edited.
  - **History:** an `items.list-log` entry's item has the `updated-by` of that change.
- First loads (`items.sync` from 0, `items.sync-shared`) are built once for
  everyone asking while nothing changes (server/src/loads.rs), never older
  than the stag the request came at. With `snapshot?: true` the bulk comes
  as a URL: `{snapshot: "/snapshots/<w|s>/<id>/<stag>/<expiry>-<sig>.json",
  items, stag}` (`items`: what is the caller's own, e.g. their private
  sections). `GET` on that URL answers `{items, stag}` to anyone who has it
  until it expires (it is signed, expiry included, with a key kept in
  `settings`, shared by every process; changed or expired: 404), gzipped.
  The expiry is the end of the hour (the next one when less than 10 minutes
  are left), so everyone joining within the hour shares one URL; it is kept
  until then (`max-age` = the time left): by anyone in between (`public`, a
  CDN) only for a board open to anyone (public access on, no password),
  else only by the browser (`private`). The server serves it itself without
  a CDN. Its stag says what it holds (a newer one than its URL names is as
  good); the client catches up from there, and asks for the load inline
  when the snapshot can't be had (expired meanwhile).
- Writes are item-level upserts with the version the client last saw. On a
  conflict, the later write wins per item (the original's model), and the
  loser receives the winning item.
- `/api/events.sub` (WebSocket) pushes committed item changes for the
  workspace, plus presence (pointer, selection, editing, moves), voting
  events and account events (see "Live sync" below). Items travel in the wire
  format (`data` as transit text).

### Teams and their sections

A team has a **section** in the item tree (an item of type `section` under the
workspace item, its data `{"name", "team-id"}`, made by `team.create` and, for
teams that existed before, by migration 0016), an `icon`, a `color` and a
`private` flag. The client shows a section per team in the sidebar's Teams, with
the team's icon, and the page of a team section has its name, the favorites
star, the open or private badge, the members and, for an open team the caller
isn't in, Join team. Renaming a team renames its section; deleting it deletes
the section and everything in it.

A **private** team's section, and everything inside it, belongs to its members
(`teams::hidden_items`): the others (workspace admins too, until they add
themselves) don't get it from `items.sync` or the live socket (items, presence
and voting), can't read it with `items.get`, `items.list` or `items.list-log`,
and can't write into it: `items::write` itself refuses (`teams::check_writes`),
so the app, the socket, MCP and the AI chat alike. `sharing::require_item` and
the MCP's `item_for` treat those items as absent, so `items.get`, `items.list`,
`items.list-log`, `get_board` and every board tool, task export, voting,
favorites and comments refuse them. The lists leave them out: `items.sync`, the
socket (items, presence, voting), MCP `list_items`/`search`/`list_templates`,
`workspace.export` and the `export` tool, the inbox (`notifications.list`/`get`
and the counts), followed boards and `favorites.list`. A share still reaches
people outside. Comments there tell only the team's members
(`teams::private_audience`), and their mention suggestions are those members and
no team. `team.get-workspace-teams` lists a private team only to its members and
the workspace's admins. Joining or leaving a private team (or making a team
private or open) sends the people it concerns the account event `team-access`,
and the page reads the workspace again. The server's own changes to a team's
section (`team.update`, `team.delete`) use `items::write_unchecked`, so a
workspace admin outside the team can still rename or delete it. What an
agent or tool names by id (`mcp::lookup`, `item_for`: an object, a thread, a
parent, a stack, a task, a template) is looked up the same way: an item that is
hidden, in another workspace or missing answers alike, `404 item`, with nothing
of it. Not guarded by team: the platform admin's counts.

### Uploaded files

`GET /assets/{id}` follows the access to what the file belongs to, as in a
drive. Each asset records its `item_id`, the board, doc or item it was uploaded
into (the client sends `item-id` with `assets.presign` and
`attachment.initiate-upload`: the open item; the agent's images and an
import's files take their board or root). Whoever can read that item reads the
file (`sharing::require_item`: a workspace role, a share, a share-link visitor,
and not what a private team hides). A file with no item (emojis, files from
before `item_id`) is read by the workspace's members. Anyone else, signed in
or not, gets `404`, the same as for a file that is not there. Uploading into an
item needs edit access to it (403). When `link_access` is on, anyone with the
address reads the file. `assets.set-link-access {asset-id | asset-ids, on}`
(editors of the item; `404` otherwise) turns it on or off, `assets.get-link-access
{asset-id | asset-ids}` reads it; both answer `{link-access}`. The attachment's
context bar has the switch, "Anyone with the link" (an attachment's thumbnail
is turned with it). Turning it off takes effect at once, apart from copies the
browser has cached.

Where the files are kept (`server/src/storage.rs`): a folder by default,
`STORAGE_DIR` (`data/assets`; `/data/assets` in the container), or an
S3-compatible bucket, which several server processes can share. Every upload
(images, attachments and their thumbnails, an upload's parts while it comes
in, imported files, agents' images, bug reports' snapshots under `reports/`)
goes there by id, and every read still goes through `GET /assets/{id}` (or the
report download) and its access check: the bucket stays private, and the
server streams the file from it. (Presigned bucket addresses would skip that
check for as long as they last, and break "turning link access off takes effect
at once".)

| Setting | |
|---|---|
| `S3_BUCKET` | use this bucket (unset: the folder) |
| `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` | its keys (required with a bucket) |
| `S3_REGION` | default `us-east-1`; Cloudflare R2 takes `auto` |
| `S3_ENDPOINT` | default `https://s3.<region>.amazonaws.com`; R2 `https://<account>.r2.cloudflarestorage.com`, Backblaze B2 `https://s3.<region>.backblazeb2.com`, MinIO `http://minio:9000` |
| `S3_PREFIX` | a folder in the bucket (optional) |
| `S3_CREATE_BUCKET=1` | create the bucket at start if it's missing (development) |

Requests are signed with AWS Signature Version 4, path-style
(`<endpoint>/<bucket>/<key>`). The server checks the folder or bucket at
start and refuses to start without it. Moving an existing server's files to a
bucket is a copy: every file in `STORAGE_DIR` (and `reports/`) to the same
key in the bucket (`aws s3 sync /data/assets s3://<bucket>/<prefix>`, or
`mc mirror`), then restart with the settings.

### Permissions

The workspace role (`viewer`, `commenter`, `member`, `admin`, `owner`) sets
the baseline. A **commenter** reads like a viewer and writes comments (and the
per-user items that keep what they have read), never another item type and
only their own comments (`items::check_writer`, for `items.sync` and the live
socket alike); the client gives them the comment tool (`c`) and comment-only
access. A share on a board or folder (or on anything above it) widens access
to a person, a team or "anyone with the link", as viewer, commenter or editor,
for everything inside it (`sharing.rs`: the
access to an item is the best of the caller's role and their shares). A
person who is not a member is a guest: they read the shared item with
`items.sync-shared` and follow it on `/api/events.sub?item-id=`, and what they
may write is only inside it. Every API action and every sync frame is checked
against the resolved access. Plans can restrict further (see "Plans and
limits").

## Auth: built-in accounts (Personal and Team)

`AUTH=builtin` (the default when `ZITADEL_ISSUER` isn't set): the server
keeps accounts itself, with argon2-hashed passwords and optional two-factor
sign-in (TOTP). No identity provider to run.

**The sign-in page** is the server's own: `GET /auth/login` (where the app
sends anyone signed out) serves one page (`server/src/pages/auth.html`)
that drives the routes below. It shows "create the owner account" while
`setup-needed`; otherwise the sign-in form (email, password, a two-factor
code when asked, a button per SSO provider, "Forgot your password?" with
email). Its query picks the other forms: `?invite=` (join: sign up, or sign
in when the account exists), `?reset=` (choose a new password),
`?forgot=1`, `?setup-2fa=1` (set up two-factor sign-in, shown when a
workspace requires it), `?error=` (an SSO failure), and `?next=` (where to
go afterwards). `GET /setup` goes there too. The app sends a session that
must set up 2FA (`totp-setup-required`) to `?setup-2fa=1`.

The client reads `GET /app-config` first:

```json
{"auth": "builtin", "setup-needed": false, "email": false, "billing": false,
 "login-url": null, "workspace-id": null,
 "sign-in": {"password": true,
             "sso": [{"provider-id": "…", "kind": "google", "name": "Google", "url": "/auth/sso/…"}]}}
```

- `auth` is `builtin` (show the app's own forms) or `zitadel` (send people to
  `login-url`). `email` says whether the server does email (`SMTP_URL`, or
  the development capture), so "Forgot password?" makes sense; without it
  the page says to ask an admin for a reset link.
- **First run:** while `setup-needed` is true, the page shows "create the
  owner account" and calls `POST /auth/setup {email, name, password, workspace-name?}`.
  It creates the owner and their workspace and signs them in. It's refused
  once any account exists.
- **Sign in:** `POST /auth/password {email, password, code?}`. Errors (JSON
  `{error, message}`): `invalid-credentials` (401), `totp-required` (401:
  ask for the 6-digit code and send it again as `code`), `invalid-totp`
  (401), `locked` (429: five wrong passwords in a row lock the account for 15
  minutes), `rate-limited` (429: 30 attempts per 10 minutes per address),
  `password-disabled` (403: the workspace uses SSO only). Passwords need 8+
  characters (`weak-password`, 400).
- Every successful sign-in (setup, password, signup, reset) answers
  `{user-id, needs-2fa-setup, workspace-id?}` and sets the `boards_session`
  cookie. With `needs-2fa-setup` (a workspace requires 2FA), every call but
  `account.get-user`, `account.setup-totp`, `account.enable-totp` and
  `/auth/logout` answers 403 `totp-setup-required` until it's set up.
- **Invitations:** `GET /invite/{token}` without a session redirects to
  `/auth/login?invite={token}`. The page calls `POST /auth/invitation {token}` →
  `{workspace-id, workspace-name, email, role, account-exists, auth}` and
  shows a sign-up form (or, with `account-exists`, a sign-in form; after
  signing in, open `/invite/{token}` again to join). `POST /auth/signup
  {token, name, password}` creates the account (with the invited email) and
  joins the workspace.
- `GET /auth/login?next=` is the sign-in page; after signing in it goes to
  `next`.
- **Password reset** (there may be no email): an admin calls
  `workspace.reset-member-password {workspace-id, user-id, email?}` →
  `{reset-url, emailed, expires-hours}` and passes the one-time link on (it's
  also emailed when `SMTP_URL` is set, unless `email: false`). `GET
  /reset/{token}` redirects to `/auth/login?reset={token}`, where the page asks for
  a new password and calls `POST /auth/reset {token, password}` (signs in;
  other sessions end). Admins can reset members below their role who aren't
  in other workspaces. `workspace.reset-member-2fa {workspace-id, user-id}`
  turns off a member's 2FA (lost phone).
- **Forgot password** (with `SMTP_URL`): `POST /auth/forgot {email}` →
  `{emailed}`; emails a one-hour reset link if the account exists. Without
  email it answers `{emailed: false, message}`.
- **Your account:** `account.change-password {current-password,
  new-password}`; `account.setup-totp` → `{secret, otpauth-url}` (show the
  URL as a QR code); `account.enable-totp {code}`; `account.disable-totp
  {code}`. `account.get-user` also answers `has-password`, `totp-enabled`,
  `platform-admin` and `auth`.
- **Email** (optional): `SMTP_URL` (`smtps://user:pass@smtp.example.com`,
  or `smtp://host:587?tls=required`) and `SMTP_FROM`. Invitations
  (`workspace.invite` answers `emailed`) and reset links go out by email;
  without it the app shows the links to copy. Every message goes through a
  queue (the `mail_outbox` table, `mail.rs`): a request only adds a row, a
  worker sends it, a failed send is tried again after 1, 5, 15 and 60
  minutes and then every 3 hours (8 tries), and several servers can share
  the queue. In development (`DEV_AUTH=1` without `SMTP_URL`) mail is
  captured instead: `GET /auth/dev-mail?to=<email>` lists what was queued
  for an address (`&run=1` first turns pending notifications into mail and
  runs the daily digest as at `&at=<RFC 3339 time>`, ignoring the delay);
  `DEV_MAIL=off` turns the capture off.
- **Without email** (no `SMTP_URL`, no capture) it turns off cleanly: no
  queue worker, nothing queued or recorded for email, `/app-config` `email:
  false`, so the app shows no notification email settings or digest (only
  the inbox), invitations show their link to copy (`emailed: false`), a
  forgotten password is for an admin to reset (the sign-in page and
  `/auth/forgot` say so; `workspace.reset-member-password` answers the
  link), a new password's link is shown rather than mailed, and requests and
  notifications aren't mailed. `tests/server/mail-off.mjs` checks it (a
  server with `DEV_MAIL=off`).

### Email notifications

People get email for what reaches their inbox (mentions, replies and
comments, assignments), for reactions to their comments, when a board or
folder is shared with them (a file invitation), and, as admins, for access
requests, editor role requests and people joining by email domain; plus a
daily digest. `notify_mail.rs` decides with the person's preferences, kept
in their user data as the original's settings page keeps them
(`[:notifications :channels :email]`, `[:notifications :settings :email
:notifications.preference/<type>]`; the client's Settings → Notifications
tab): every type is on by default except assignments and reactions. An
inbox notification is emailed `NOTIFY_EMAIL_DELAY` seconds (default 60)
after it was made, and only if it is still unread. The digest goes out at
8:00 in the person's time zone (the app reports it at boot with
`account.update-profile {tz-region, gmt-offset}`; `account.get-user`
answers both) with the unread notifications since the last digest, when
there are any. Each email has a one-click unsubscribe link
(`List-Unsubscribe`, `GET`/`POST /unsubscribe/{token}?type=`).

### Sign-in settings (every edition)

`workspace.get-sign-in-settings {workspace-id}` (admins) answers:

```json
{"auth": "builtin", "password": true, "require-2fa": false,
 "providers": [{"provider-id", "kind", "name", "client-id", "has-secret",
                "issuer", "metadata-url", "allowed-domains": ["acme.com"], "idp-id"}],
 "kinds": ["google", "microsoft", "oidc"],
 "redirect-uri": "https://boards.example.com/auth/sso/callback",
 "saml": {"supported": false, "message": "SAML sign-in needs …"},
 "totp-supported": true, "zitadel-org-id": null}
```

`workspace.update-sign-in-settings {workspace-id, …}` changes any of these
and answers the settings again:

- `password: bool`: password sign-in for the workspace's members (owners
  always keep it, so they can't lock themselves out). Turning it off needs a
  provider first.
- `require-2fa: bool`: members must use two-factor sign-in. Signed-in
  members without it are asked to set it up (`needs-2fa-setup`).
- `add-provider: {kind, name?, client-id, client-secret, issuer?,
  metadata-url?, metadata-xml?, allowed-domains?}`, `update-provider:
  {provider-id, …}` (an empty `client-secret` keeps the old one),
  `remove-provider: provider-id`. Kinds: `google`; `microsoft` (`issuer` is
  the tenant id, or `organizations`/`common`/`consumers`; default
  `organizations`); `oidc` (any OpenID Connect provider: `issuer` URL);
  `saml` (`metadata-url` or `metadata-xml`, Zitadel only).
  `allowed-domains` (list or comma-separated): people with those verified
  email domains may join the workspace by signing in with the provider;
  anyone else needs an invitation (or an existing account with the same
  verified email).
- Register `redirect-uri` with the provider (the OAuth client's redirect /
  callback URL).

The app's **Settings → Sign-in** tab uses the same settings in a simpler
shape, one provider per kind: `workspace.get-sign-in {workspace-id}` answers
the settings above plus `password?`, `require-2fa?` and, on each provider,
`provider` (its kind) and `enabled?`; `workspace.update-sign-in
{workspace-id, password?, require-2fa?, providers: [{provider, enabled?,
client-id, client-secret, issuer, metadata-url, …}]}` adds a provider of
that kind, updates the one the workspace has (an empty secret keeps it), or
removes it (`enabled? false`), and answers the settings again.

**Built-in accounts:** the server runs the OpenID Connect flow itself:
`/app-config` lists each provider under `sign-in.sso` with its `url`
(`GET /auth/sso/{provider-id}?next=/path`); the provider sends people back to
`/auth/sso/callback`, which signs them in and goes to `next` (or to
`/auth/login?error=<message>` when it can't). SAML answers 400
`needs-platform`.

**Zitadel:** the same settings are made on the workspace's Zitadel
organization (its login policy: username/password, force MFA, external IdPs;
and its identity providers), so admins never open the Zitadel console.
`redirect-uri` is then Zitadel's (`…/ui/login/login/externalidp/callback`;
for SAML, `saml.acs-url` and `saml.metadata-url` with the provider's
`idp-id`). Sign in to a workspace's organization (and see its providers)
with `GET /auth/login?workspace={id}`.

In Zitadel mode (`ZITADEL_ISSUER` set, or `AUTH=zitadel`) none of the
`/auth/*` password routes apply: login is Zitadel's, as below.

## Auth (Zitadel)

- **Login:** OIDC authorization code with PKCE. The server is the
  confidential client and keeps an httpOnly session cookie.
- **Organizations:** each workspace maps to a Zitadel organization.
  Invitations go through Zitadel's user management (email invite and
  self-service sign-up), so sub-org invites, roles and SSO/MFA per org come
  from Zitadel. Membership and roles are mirrored into Postgres through
  Zitadel actions and webhooks, and on login.
- **An organization per workspace:** creating a workspace creates a Zitadel
  organization with the creator as its owner (`workspace.get-sso-info` links
  to it in the Zitadel console), where an admin sets up that workspace's SSO
  (Google, Microsoft, SAML, OIDC), MFA and login policy. A custom domain
  logs people in through its workspace's organization.
- **API tokens** (for agents, MCP and scripts) are issued by the server,
  scoped to a user and a workspace, and stored hashed.

## Platform admin

`PLATFORM_ADMINS` (comma-separated emails) names the people who run the
deployment. `account.get-user` answers `platform-admin: true` for them, and
the app's workspace menu links to `GET /admin`, a page of its own
(`server/src/pages/admin.html`; others get a 403, the signed-out go to sign
in). It lists every workspace and acts through these actions (403 for anyone
else, and for API tokens):

| Action | Params | Answer |
|---|---|---|
| `platform.list-workspaces` | — | `{workspaces: [{workspace-id, name, plan, plan-status, comped, suspended, suspended-reason, members, boards, owner-email, created, last-active, stripe-customer}], billing, plans}` |
| `platform.comp-plan` | `workspace-id, plan` (`free`/`solo`/`teams`) | `{}`: the plan, active and free of charge; Stripe's webhooks leave a comped plan alone |
| `platform.uncomp` | `workspace-id` | `{}`: Stripe sets the plan again from the next subscription event |
| `platform.suspend` / `platform.unsuspend` | `workspace-id, reason?` / `workspace-id` | `{}` |

A suspended workspace answers 403 `workspace-suspended` to every action,
sync and socket of its members (open sockets close), and takes no writes.
`account.get-user` lists it with `suspended: true`, and the app opens
another workspace instead.

## Custom domains

`workspace.create-domain` registers a domain for a workspace. Caddy's
on-demand TLS asks `GET /internal/tls-allowed?domain=…`, which allows only
verified domains. Verification uses a DNS TXT record. A request's `Host`
picks the workspace (and its login branding).

## Billing (Stripe)

The plans are in docs/PRICING.md, "Chosen pricing". All of them are annual.

**Trial.** A new workspace starts a 14-day trial: Team features, 3 editors,
5 GB, 25 AI credits, no card (`plan` `trial`, `trial_ends`). Then it chooses
Solo or Team, or turns read-only (402 `trial-ended` on writes; the client
shows "Choose a plan"). Nothing is deleted.

**Solo**: $48 a year, one editor, 10 GB, 25 AI credits a month.

**Team**: $600 a year with 10 editor seats, plus 10-seat packs at $500 a year,
up to 250 seats.

- Editors (owner, admins, members) take seats; viewers, commenters and
  guests are free.
- Each purchased seat brings 10 GB and 25 AI credits a month, pooled. SSO
  and full history are included.
- An editor beyond the seats is refused with 402 `seat-limit` ("Buy 10 more
  seats"). This applies to invitations, accepting one, role changes, and
  joining by email domain or SSO.

**Custom** (Enterprise, above 250 seats): set by a platform admin with
`platform.set-custom-plan {workspace-id, seats, storage-gb?, ai-credits?,
price-cents?, note?}`, without Stripe. `platform.set-trial {workspace-id,
days}` moves a trial's end (0 ends it).

**Top-ups**: extra AI credits at $8 per 100 (one-time), and extra storage at
$1.30 per 100 GB a month, billed yearly with the plan.

**Stripe prices** come from env:

- `STRIPE_PRICE_SOLO_ANNUAL`
- `STRIPE_PRICE_TEAM` (the base)
- `STRIPE_PRICE_TEAM_PACK`
- `STRIPE_PRICE_AI_CREDITS`
- `STRIPE_PRICE_STORAGE`

`boards-server stripe-setup` creates the products and prices in a Stripe
(sandbox) account and prints them.

**`billing::entitlement`** is what a workspace may use now: seats, storage,
AI credits, SSO, the trial's end, and why it is read-only.
`get-user`'s workspaces carry it, with `read-only?`.

**Billing in the app** (owners and admins, `billing_plans.rs`):

- `workspace.get-billing-info`: the plan, seats used and purchased, packs
  (and fewer from the renewal), the trial's end, the subscription, prices,
  storage, AI credits, and the contact link near the cap.
- `workspace.set-seat-packs {packs}`: more packs now, prorated to the
  renewal; fewer from the renewal, and the seats stay until then.
- `workspace.preview-plan`: Stripe's invoice preview of Solo to Team.
- `workspace.confirm-switch-plan`: Solo to Team, now.
- `workspace.downgrade-subscription` and `workspace.cancel-downgrade`:
  Team to Solo at the renewal, through a subscription schedule. Solo needs
  one editor.
- `workspace.cancel` and `workspace.resume`: at the period's end.
- `workspace.set-storage-blocks {blocks}`: extra storage.

**AI credits** (`ai_credits.rs`):

- `workspace.get-ai-credits`: the allowance, used this month, bought credits
  left, the total left, and when it renews.
- `workspace.buy-ai-credits {packs}`: a Checkout in payment mode. The
  `checkout.session.completed` webhook adds the credits, once per session.
- A month's use comes out of its allowance, then out of bought credits.
- The AI meter (`ai_usage.rs`) asks `billing::ai_credits_left` before a turn
  and answers 402 `ai-credits-exhausted` at zero.

**Checkout and the portal.** `workspace.checkout {plan, packs?}` makes a
Checkout session: Solo, or Team's base plus its packs (by default, enough
for the editors). `account.create-customer-portal-session` opens the portal
for invoices, payment methods and tax details.

**Webhooks.** `/stripe/webhook`, verified with `STRIPE_WEBHOOK_SECRET`,
updates the workspace's plan, status, customer and packs.

**Other limits with billing on:**

- Boards and objects are unlimited, and files may be up to 64 MB.
- Adding an SSO provider needs Team, the trial or a custom plan (402
  `sso-needs-teams`).
- Paid plans keep their whole history; the trial keeps
  `ITEM_LOG_RETENTION_DAYS`.

**Billing off** (`BILLING=off`, self-hosting): everything is unlocked and
unmetered.

**Testing.** `STRIPE_API_BASE` points the server at another Stripe API.
`tests/server/billing-details.mjs` runs a stand-in.

## Usage and cost

What each workspace costs us to serve (`usage.rs`, migration 0090; docs/PRICING.md, "Chosen pricing").

**Meters.** `usage_daily` has one row per workspace and day:

- **storage**: the day's largest total of its files, measured hourly; GB-days add up from it;
- **egress**: bytes served for file downloads, first loads (members' and guests') and exports;
- **realtime**: editor-seconds (sockets of people who can edit) and the most sockets open at once;
- **emails**: notification, digest and invitation emails.

The counters are kept in memory and written every minute. `GET /auth/dev-usage` (DEV_AUTH only) writes them at once, for tests.

**AI.** AI usage is lane S's `ai_usage` table:

- `ai_usage::cost_usd` prices the tokens per model at Anthropic's prices.
- Requests on people's own keys (BYO) cost us nothing and are counted apart (`byo_turns`).

**Unit costs.** `cost_units` holds the platform admin's settings; `COST_<KEY>` env variables override the defaults. Defaults, from the Hetzner model, in US dollars:

| Key | Default |
|---|---|
| `storage-gb-month` | 0.0102 |
| `egress-gb` | 0.00117 |
| `editor-hour` | 0.002 |
| `email` | 0.0015 |
| `seat-overhead-month` (a share of fixed costs, per editor) | 0.42 |
| `stripe-percent` (of revenue) | 3.6 |

**Revenue** comes from the plan as Stripe bills it: `billed_quantity` and `billing_interval` are kept by the webhook and the editors worker, plus extra storage and the AI credits bought that month.

**Platform admin** (the Costs tab of `/admin`):

- `platform.usage-costs {month?}` answers each workspace's meters, estimated cost (with its parts), revenue and margin, plus totals.
- `platform.get-cost-units` and `platform.set-cost-units {units}` read and set the unit costs; `null` goes back to the default.
- `GET /admin/usage.csv?month=YYYY-MM` gives the same table as CSV. Text cells that look like formulas start with `'`.

**Workspace owners and admins** (Settings → Usage): `workspace.get-usage {workspace-id}` answers:

- storage used against the allowance;
- data served this month;
- AI credits used and left, with BYO requests apart;
- editors billed and free members, and editor-hours;
- their bill a month;
- a 30-day storage and egress trend.

It never shows our costs.

## MCP

`/mcp` (MCP over streamable HTTP; a bearer API token or OAuth) lets an agent do what a
person does in the app, with every tool answering structured JSON. Every
write goes through the same sync path as the client's (and the history log),
so open clients see an agent's edits live and the data has exactly the shape
the client writes: objects arrive without `:gfx` and the client draws them,
connector routes and mind map layouts are computed there.

**Signing in with OAuth** (`oauth.rs`, the MCP authorization spec), so a
client such as a Claude.ai connector needs only the MCP URL: `/mcp` without a
token answers 401 with `WWW-Authenticate: Bearer
resource_metadata="<PUBLIC_URL>/.well-known/oauth-protected-resource/mcp"`;
that document (RFC 9728) names this server as the authorization server, whose
metadata is at `/.well-known/oauth-authorization-server` (RFC 8414). Clients
register at `POST /oauth/register` (RFC 7591: https, loopback http or app-scheme
redirect URIs; public, or confidential with a secret), send the person to
`GET /oauth?response_type=code&client_id&redirect_uri&code_challenge&code_challenge_method=S256&state&scope&resource`
(the app's consent page, `oauth.views`: "What will <app> be able to do?",
Cancel or Allow; actions `oauth.get-client-name`, `oauth.approve`,
`oauth.deny`, which answer `redirect-url`), and trade the code at `POST
/oauth/token` (`authorization_code` with the PKCE verifier, S256 only, a code
works once and a reused code revokes what it gave; `refresh_token`, which
rotates). Access tokens last an hour and work at `/mcp` only; refresh tokens 30
days. `POST /oauth/revoke` (RFC 7009) revokes a token (a refresh token ends the
connection). An app acts as the person in all their workspaces. The person's
connected apps (Settings → Developers → Connected apps):
`installations.get` → `{installations: [{installation-id, client-name, scope,
created, last-used}]}`, `installations.remove {installation-id}`.

- **Diagrams from text** (`agent_mermaid.rs`, the original's agent tools):
  `flowchart_create` (Mermaid flowchart: shapes by brackets, labeled links,
  subgraphs as sections, laid out in layers by `agent_layout::layered`; one
  connected graph per call),
  `sequence_diagram_create` (Mermaid `sequenceDiagram`; `actor` sets the
  person icon), `mindmap_create` (an indented outline).
- **Sequence diagrams, read and edited** (`agent_sequence.rs`, the original's
  `sequence_diagram_read` and `sequence_diagram_edit`; its `compound->ednl`,
  Tqg). `sequence_diagram_read {sd_id}` returns the diagram as EDNL, one EDN
  vector per line: participants left to right
  (`[:participant {:id "2b9f4c" :type :actor :color :blue} "Alice"]`), then
  messages top to bottom (`[:message {:id … :from … :to … :deco :dashes
  :head :none} "label"]`). Ids are the shortest unique prefix, 6 or more
  characters, of each part's UUID; whole UUIDs work too.
  `sequence_diagram_edit {sd_id, delete?, update?, insert_after?, move_after?}`
  applies its operations in that order:
  - `delete`: participants (their messages go with them) or messages.
  - `update`: `[[id, ednl]]` sets labels, `:type`, `:color`, a message's
    `:from`/`:to`, `:deco` and `:head`.
  - `insert_after`: `{participants, messages}` as `[[anchor, [ednl…]]]`. New
    parts carry placeholder `:id`s that later lines and anchors can use. A
    null anchor means the start; a deleted part's id means its place.
  - `move_after`: `[[id, anchor]]`, the port's way to reorder participants
    and messages.

  The answer is the new EDNL, a summary, and the id each placeholder became.
  Order keys are renumbered and `:gfx` is dropped, so the open app lays the
  diagram out and draws it again. Mistakes go back to the model with what to
  do ("Participant not found: … Use sequence_diagram_read …").
- **The selection:** `ai.chat` takes `selected-ids`, the objects selected on
  the open board (up to 20). Those on that board that the person may see are
  named with their kinds in the agent's prompt, so "this" means them, and a
  selected sequence diagram points the agent at the two tools above.
- **Workspace and tree:** `list_workspaces`, `list_items` (folders, boards,
  docs and tabbed folders), `search`, `create_board`, `create_folder`
  (`tabbed: true` makes a tabbed folder whose boards are its tabs),
  `rename_item`, `move_item`, `delete_item`, `list_members`, `invite_member`.
  New boards, folders and docs get an `:order` after their siblings.
- **Objects:** `add_objects`, `update_objects`, `delete_objects`, `get_board`
  and `get_object`. `add_objects` takes a list of `{type, ...}`:
  - `sticky`, `shape` (`shape`: rect, pill, ellipse, diamond, ...), `text`, `section`
    and `frame` (`frame_type`: plain, desktop, iphone-14, ipad, ...): `x`, `y`, `width`,
    `height`, `color`, `text`, or `blocks` for rich text. A block is a string
    or `{tag, text | runs, checked}` with tags `p`, `h1`-`h3`, `ul`, `ol`,
    `checklist`, `code-block`, `callout`, `quote`, `togglelist`; runs are
    strings or `{text, bold, italic, underline, strike, code, highlight, href}`.
  - `connector`: `from` and `to` (an object id or a `ref` made earlier in the
    same call), with a `text` label.
  - `mindmap` (a root with nested `children: [{text, children}]`) and
    `mindmap_node` (branches under an existing node: `parent`).
  - `sequence_diagram` (`x`, `y`, `participants`: names or `{name, color}`, left
    to right, and `events`: `{from, to, text, dashed, head}` top to bottom, the
    ends being participant names or positions from 0) makes the diagram object
    the app's tool makes: its `:diagram` (participants and events, each
    `{:identifier :content :style :order}`, events also `:from` and `:to`) with an
    empty rect, which the client lays out and draws when it loads it. `get_board`
    describes one as a diagram, not raw data: `participants` in order
    (`{id, position, name, color}`), `events` in order (`{id, position, from, to,
    from_name, to_name, label, dashed, head, tail}`) and `text`, the participants then
    `A -> B: label` (`-->` when dashed) per event. `update_objects` reaches a
    diagram's parts through `patch` only.
  - `stack` (`title`, `cards`) and `card` (`title`, `stack`; a card is a
    `:task` object plus a `:task` item in the board's task container, made
    for you). `link` (`url`; `enrich: true` fetches the page's title and
    icon like the app) and `image` (a public `url`, or `data_base64`, stored as an
    asset; optional `crop: {x, y, width, height}` as fractions).
  - `freehand` (`points: [[x, y], ...]`, `stroke`: pen or marker, `color`,
    `deco`) is a pen stroke; the client draws it from its path.
  - `wireframe` (`element`: rect, ellipse, image, avatar, video, button,
    link, tag, input, textarea, dropdown, checkbox, radio-button, h-tabs,
    h-mobile-tabs, v-tabs, tooltip, toggle, slider, progress-bar, stars,
    divider (`x2`, `y2`), annotation, lorem-ipsum, block-font, overlay, map)
    places a component of the Components tool, with its default size and
    text (`text`, `color`, `pos` for sliders). Tables are drawn in the app.
  - `ref` names an object so later ones in the call can point at it
    (`from`, `to`, `parent`, `stack`). The answer lists the ids and
    the refs, each object's `box` and a `layout_report` (below).
  - `update_objects` changes position, size, text, color, shape, a
    connector's ends, a link's url, a crop, the frame holding an object, or
    any data key through `patch`; it answers the boxes and the report too.
- **Layout** (`agent_text.rs`, `agent_layout.rs`, `agent_arrange.rs`): what an
  agent makes is the size it is drawn at, and the agent is told where it is.
  - Text is measured as the client measures it: the board font's advances and
    kerning, taken from the client's canvas by `scripts/text-metrics.mjs` into
    `server/src/text_metrics.json`, words in 1/64px steps, lines broken as
    `board.text.layout` breaks them. A shape is sized to its text (widened to a
    few lines when no width is given, a diamond to its quarter insets, its
    `:ideal-size` what the client grows it from), a text to its lines, a mind
    map's nodes to their text and placed as `board.mindmap.layout` places them
    (again when a node is moved or branches are added). A section made without
    a size around objects made in it fits them.
  - `layout_report` (`add_objects`, `update_objects`, `layout_objects`, and the
    whole board's in `get_board`): `overlaps`, `connectors_through_objects`,
    `label_collisions`, `text_overflow` (text out of a round outline, a title
    wider than its section), `out_of_section`, each naming the objects, with
    `ok` and a hint. `get_board` also answers the board's `bounds` and its
    `regions` (sections, connected diagrams, mind maps, loose objects, each
    with its box) and a connector's line and label `box`. Geometry is what the
    client drew and wrote back; for what no client has drawn yet, the measured
    sizes and a connector's route estimated from its ends and pinned runs.
  - `layout_objects {board_id, mode, ids?, rows?, direction?, columns?, gap?,
    within?, x?, y?}`: `graph` lays shapes and the connectors between them out
    in layers (dagre/ELK style: cycles broken, longest-path layers, each label a
    node of its own in the band between layers, barycenter ordering, isotonic
    placement) and routes every connector orthogonally through its bands and
    lanes as pinned elbow runs (`:edges` without `:c`, as a person pins them),
    its label on its own stretch (`:text-anchor {:rel}`); `rows`, `grid`,
    `row`, `column` place objects with even gaps (a text first in a row heads
    it); `within` puts them in a section fitted around them; `tidy` lays out
    each connected group and mind map where it is and moves what still
    overlaps. Moved objects lose their `:gfx`, so clients draw them again.
  - The instructions (`initialize`) and the in-app agent's prompt carry the same
    short guide (`agent_layout::GUIDE`): sizes, spacing, use the layout tools
    for connected shapes and grids, fix what the report lists.
  - Clients settle what they didn't lay out (`board.state.sync/render-unrendered`,
    the relayout pass): objects that came without `:gfx` are rendered until
    their size holds, mind maps laid out, then connectors routed against them
    (and drawn ones at objects that moved), and the result written back by a
    client that may write, so the next reader gets what was drawn. A diff
    merged over a newer version that has no drawing doesn't bring an older
    drawing back (`items::write`), nor does a client's merge keep one.
  - `tests/server/agent-layout-eval.mjs` scores the same diagram tasks done
    naively, naively then fixed from the report, and with the tools
    (overlaps, label collisions, text overflow, connectors through objects,
    near-miss alignment, objects out of their section, unsettled objects, and
    stored or estimated geometry against what is drawn).
- **Docs:** `create_doc`, `get_doc`, `update_doc` (title, blocks replaced or
  appended with `append: true`): a `:page` file with its block map.
- **Comments:** `add_comment` (on an `object_id`, at a point `x`, `y`, or a
  reply with `thread_id`), `list_comments`, `resolve_thread` (and reopen),
  `react_to_comment` (emoji, `add: false` to take it back), `delete_comment`.
- **Voting:** `voting_start` (`votes_per_person`, `duration_seconds`),
  `voting_vote` (`delta` 1 or -1), `voting_end`, `voting_results`.
- **Copies and templates:** `copy_item`, `save_as_template`,
  `list_templates`, `create_from_template`.
- **Sharing and files:** `share_item` (a person, a team or an anyone-with-
  the-link, as viewer or editor), `list_shares`, `unshare_item`, `export`
  (`item_id` or `workspace_id` → a `.boards` file as `file_base64`) and
  `import` (`workspace_id`, `file_base64`, `parent_id`?).

Data shapes are the app's own: `tests/server/mcp-shapes.mjs` makes each kind
of object by hand in the browser and again through MCP, and the saved data
must have the same keys and kinds of values (a section's or frame's name is
its plain `:text`, an edited object carries `:only-block-tag` and `:marks`,
a sticky its `:author-id`, and so on). What the client works out when it
draws (`:gfx`, text rects, paths) is left to it. Not covered: wireframe
tables and the icon library (`get_object` and `update_objects` with `patch`
still reach whatever exists). Tools check the
caller's role and the plan (read-only after a lapse, object limits) like the
app does. `tests/server/mcp.mjs` is an agent script that builds a board with
one of everything, reads it back, and opens it in the browser.

## API

All calls are `POST /api/<action>` with a JSON body `{"params": {...}}`.
They answer the action's JSON, or `{"error", "message"}` with a 4xx/5xx
status (401 when not logged in, 402 when the plan doesn't allow it). Keys are
kebab-case, as in the client. Sessions use the `boards_session` cookie, and
agents send `Authorization: Bearer <token>`.

| Action | Params | Answer |
|---|---|---|
| `account.get-user` | — | `{user-id, email, name, workspaces: [{workspace-id, name, plan, plan-status, role, suspended, limits, plan-features}], has-password, totp-enabled, platform-admin, auth, ai?, created, invite-data: {shared-item-ids, inviter}}` (`invite-data`: what was shared with the person and by whom, for the invited-to-file tour) |
| `account.update-profile` | `name` | `{}` |
| `account.update-user-data` | `data` (transit text of a nested map of settings) | `{}`: merged into the user's settings (`account.get-user` answers them as `data`, transit text); the user's other browsers hear it |
| `items.list-log` | `item-id` (a board), `before-ktag`?, `limit`? (at most 500), `forward?`, `after-ktag`? | `[{ktag, time (ms), user-id, type (created, updated, deleted), item-id, before, item}]`, newest first (or with `forward?` oldest first after `after-ktag`): the changes to the board's items (objects and the board), `item` as saved (its `stag` is the `ktag`), `before` the item's previous logged version (null when created). Written with every items write into `item_log` (kept as described under History retention); read access to the board is enough |
| `voting.start` | `board-id`, `votes-per-person`? (1-1000; none: unlimited), `duration-seconds`? (10-86400) | the session (below); member role or more; 409 `voting-in-progress` while one runs |
| `voting.get` | `board-id` | the running session of the board, else the last that ended; null with none |
| `voting.vote` | `board-id`, `object-id`, `delta` (1 or -1) | the session; member role or more; 409 `voting-not-running`, `no-votes-left`, `no-vote-there` |
| `voting.end` | `board-id` | the ended session; the person who started it, or an admin (403 otherwise) |
| `link.enrich` | `url`, `assets?` (also the icon and the og:image as data URIs, up to 64 KB and 400 KB) | `{url, title, description, icon, image}` of a public web page (the final URL after up to 3 redirects; null fields when it has none). 400 for anything not a public http(s) address: loopback, private, link-local and similar hosts are refused, checked again at each redirect, and the connection is pinned to the checked address |
| `link.snapshot` | `url`, `width` (200-2048, default 1024), `height`? (100-4096; the whole page, up to 6000, without it), `scale`? (0.1-3, default 1), `mobile`? | `{image, width, height}`: a JPEG data URI (at most 600 KB; quality and scale come down to fit) of the page as a browser of that size shows it, `width` and `height` being the picture's pixels. The same rule as `link.enrich` for addresses (400 for anything not public); 501 `snapshots-unavailable` without a browser, 502 `link-unreachable` when the page does not load, 504 `snapshot-timeout` after 45 s. See "Page snapshots" |
| `ai.generate-ideas` | `workspace-id`, `topic`, `existing`? (texts), `count`? (1-12, default 5) | `{ideas: [text]}` written by Claude (model `claude-sonnet-5-5`, Messages API) for a mind map node's text; member role or more. 501 `ai-disabled` without `ANTHROPIC_API_KEY`; 502 `ai-unavailable` when the API fails |
| `ai.chat` | `workspace-id`, `board-id`?, `parent-id`? (the folder the person asked from: new files go there; one they may edit), then either `chat-id`?, `text`, `images`? (`[{media-type, data}]`, up to 5 png/jpeg/gif/webp of 5 MB, base64), `model`? — or `chat-id`, `confirmation: {id, approve, always?, timeout?}` — or `messages` (`[{role: user\|assistant, content}]`, up to 40; not saved) | `{chat-id, message, tool-calls: [{name, input, error?}], stop}`, or `{chat-id, confirm: {confirmation-id, title, items: [{label, kind}], count, confirm-label, explanation?, timeout-seconds}, stop: "confirm"}` while a delete waits for the person (see "AI chat"); editor role or more; 400 for a `model` not in `ai.models`; 404 for someone else's `chat-id`; 409 `confirmation-gone`; 501 `ai-disabled`, 502 `ai-unavailable` |
| `ai.models` | — | `{models: [{id, label}], default}`: the chat's models (`AI_MODELS`) |
| `ai.usage` | `workspace-id` | this month's AI use and credits (see "AI chat") |
| `ai.list-chats` / `ai.get-chat` / `ai.delete-chat` | `workspace-id` / `chat-id` / `chat-id` | the caller's own chats there, newest first `[{chat-id, title, created, updated}]` / `{chat-id, workspace-id, title, messages: [{role, text, images?, tool-calls?, error?}], confirm?}` / `{}`; anyone else's chat is a 404 |
| `emoji.list` / `create` / `delete` | `workspace-id` / `workspace-id, name, asset-id` / `workspace-id, emoji-ids` | `[{emoji-id, name, url, created-by}]` / `{emoji}` (name 2-32 of `a-z0-9_-`; 409 `emoji-name-taken`; the picture is an `assets.presign` upload of up to 512 KB) / `{deleted}` (admins any, members their own) |
| `favorites.list` / `add` / `remove` / `reorder` | `workspace-id` / `+ item-id` / `+ item-id` / `+ item-id, before-id?` | `{items: [{item-id, idx}]}`: the caller's own pinlist, in order |
| `workspace.request-role-change` | `workspace-id`, `role`? (`editor`) | `{}`: a viewer asks the admins for editor access (400 `already-editor`); `workspace.get-role-request` → `{requested}`; admins: `workspace.list-role-requests` → `[{user-id, name, email, role, created}]` and `workspace.resolve-role-request {workspace-id, user-id, approve}` |
| `items.get-access-info` / `request-access` / `list-access-requests` / `resolve-access-request` | `item-id` / `item-id, message?` (250 chars) / `item-id` / `request-id, approve, role?` | `{has-access, owners, requested}` / `{}` / `[{request-id, user-id, name, email, message, created}]` / `{}` (approving shares the item with the person) |
| `items.get-public-access` | `item-id` | `{access (disabled\|view\|comment\|readwrite), password?, allow-visitor-updates, url, links-allowed?, can-change?, inherited-from?}` (anyone who can open it; never the password) |
| `items.set-public-access` | `item-id`, `access`?, `password`? (8+ characters; null or "" takes it off), `allow-visitor-updates`? | the same three; editors of the item, a board, doc or folder; 403 `public-links-disabled` / `external-sharing-disabled` to turn it on where the workspace doesn't allow it. A new password asks everyone again |
| `items.open-public` | `item-id`, `password`? | `{item-id, workspace-id, member?}`: opens it by its public access; 423 `password-required` / `wrong-password` until entered (once per person; 10 tries per person, 100 in all per 10 minutes, then 429); 404 when it has none |
| `account.get-avatar` | `user-id`? | `{user-id, name, first-name, last-name, email}` of someone who shares a workspace with you (404 otherwise) |
| `account.create-api-token` / `list-api-tokens` / `revoke-api-token` | `name`, `workspace-id`? / — / `token-id` | `{token-id, token}` / `[...]` / `{}` |
| `account.create-customer-portal-session` | `workspace-id` | `{url}` |
| `workspace.create` / `update` / `delete` | `name` / `workspace-id, name` / `workspace-id` | `{workspace-id}` / `{}` |
| `workspace.list-members` / `get-member-stats` | `workspace-id` | `[{user-id, email, name, role}]` / `{members, editors}` |
| `workspace.invite` (`create-invitation`) | `workspace-id, email, role?` | `{invite-url}` |
| `workspace.get-pending-invitations` / `revoke-invitation` / `accept-invitation` | `workspace-id` / `invitation-id` / `token` | |
| `workspace.update-member` / `remove-member` | `workspace-id, user-id, role` / `workspace-id, user-id` | `{}` |
| `workspace.get-plan-info` | `workspace-id` | `{billing, plan, status, comped, members, max-members, plans, limits, plan-features}` |
| `workspace.checkout` | `workspace-id, plan` (`solo`/`teams`) | `{url}` (Stripe Checkout) |
| `workspace.create-domain` / `verify-domain` / `delete-domain` / `get-domain-info` | `workspace-id, domain, kind?` / `domain` | TXT record to add / `{verified}` |
| `workspace.list-domain-joinable` / `join-by-domain` | — / `workspace-id` | |
| `team.create` | `workspace-id, name, icon?, color?, private?` (a private team needs the Teams plan) | `{team-id, section-id}` |
| `team.get-workspace-teams` / `get-team` | `workspace-id` / `team-id` | `[{team-id, name, member-count, icon, color, private?, section-id, member?, admin?}]` (a team also has `members`) |
| `team.update` / `delete` | `team-id, name?, icon?, color?, private?` / `team-id` | `{}` (team admins and workspace admins) |
| `team.join` | `team-id` | `{}` (an open team) |
| `team.add-members` / `update-member` / `remove-member` | `team-id, user-ids` / `team-id, user-id, role` | |
| `items.sync` | `workspace-id, since?, items?, connection?, snapshot??` | `{stag, items: [item]}` (first load with `snapshot?`: `{stag, snapshot, items}`) |
| `items.share` | `item-id` and `email` / `team-id`, `role` (`viewer`/`commenter`/`editor`) | `{share-id}` (400 with neither: anyone with the link is the item's public access) |
| `notifications.list` | `workspace-id`, `limit`? (1-200, default 100), `cursor`? (the `created` ms of the last one seen) | `{notifications: [{notification-id, notification-reason (mention, reply, comment, assignment), actors: [{user-id, name}], item-id, item-type, title, board-id, board-title, comment-id, thread-id, excerpt, created (ms), read, removed}], total-count, unread-count, has-more?, cursor}`, newest first, the caller's own |
| `notifications.get` | `workspace-id`, `notification-ids` | the same, for those |
| `notifications.set-read` | `workspace-id`, `notification-ids` or `all?`, `flag`? (false: unread) | `{total-count, unread-count}` |
| `notifications.delete` / `undelete` | `workspace-id`, `notification-ids` (`delete` also `all?`) | `{total-count, unread-count}` |
| `notifications.follow-board` / `get-followed-boards` | `board-id`, `flag`? / `workspace-id` | `{board-id, following?}` / `{board-ids}`: a followed board tells the person of every new comment |
| `items.comments.recipients` | `item-id` (an object, a task, a page or a comment of a thread) | `{members: [{kind: user, user-id, name, email}], teams: [{kind: team, team-id, name, member-count}], participant-ids, notified-ids}`: who can be mentioned (a guest sees only the thread's people) and who a new comment there tells |
| `items.list-mention-suggestions` | `item-id`, `search-text`, `limit`? (default 20), `self-first?` | `{suggestions: [member or team, as above]}`, those whose name or email matches, the best first (a prefix, then the thread's people) |
| `items.list-shares` / `unshare` | `item-id` / `share-id` | |
| `items.list-shared-with-me` / `items.sync-shared` | — / `item-id, since?, snapshot??` | items shared with a guest / `{role, stag, items}` (the subtree; with `since`, what in it changed; with `snapshot?`, `{role, stag, snapshot, items: []}`) |
| `assets.presign` (`bucket.presign`, `imager.presign-object-request`) | `workspace-id, content-type, item-id?` | `{asset-id, upload-url, url}`: PUT the file to `upload-url` (once), show it from `url` |
| `attachment.initiate-upload` | `workspace-id, attachment-id, content-type, file-name, file-size, num-of-parts` | `{attachment-id, parts: [{part-number, url}]}`: PUT each part (up to 10 MiB) to its `url`; 413 `attachment-size-limit` when the file is over the plan's limit, 402 `attachment-storage-limit` when the workspace's storage is full |
| `attachment.complete-upload` | `attachment-id` | `{}`: joins the parts into the file (400 when one is missing) |
| `assets.get-link-access` / `assets.set-link-access` | `asset-id` or `asset-ids` (up to 20) / the same and `on` | `{link-access}` (see "Uploaded files") |
| `attachment.download` | `attachment-id` | `{url, file-name}`: the file is at `GET /assets/{attachment-id}` (served sandboxed, never as a page) |
| `items.get-last-stag` / `items.get` / `items.list` | `workspace-id` / `item-id` / `parent-id` | |
| `workspace.export` | `item-id` (a board or folder) or `workspace-id` (in the body's params or the query) | the `.boards` file (`application/zip`, with a file name) |
| `workspace.import` | query `workspace-id` and/or `parent-id` (a folder); the request body is the file | `{title, items, assets, parent-id, roots: [{item-id, item-type, title}]}` |

### `.boards` files: `workspace.export` and `workspace.import`

The format is in docs/EDITIONS.md ("Portability"); the server writes exactly
what the client's codec (`src/cljs/local/boards_file.cljs`) writes and reads.

- **Export** (any member, or a guest the item is shared with): a board or
  folder with everything in it, or the whole workspace (everything under its
  sections). Deleted and trashed items are left out. The uploads the items
  refer to go in `assets/<asset-id>`.
- **Import** (members): a `.boards` file or a legacy `boards-backup-v1`
  backup, as the request body (up to 1 GB). Only content is imported:
  folders, boards, objects, comments, task containers and templates. Every
  item id and asset id gets a fresh one, inside item data too (connector
  ends, task containers…), so importing twice makes two copies. Uploads are
  stored again for this workspace, and any URL of them (`https://other-server/assets/<id>`,
  the desktop's `/local/assets/<id>`) is rewritten to this server's
  `/assets/<new-id>`. The copies go at the end of `parent-id` (default: the
  workspace's My boards) and reach open clients over live sync.
- Errors: 400 with a message (`Not a .boards file`, `Unsupported .boards
  format …`, `The file has no boards`), 403 without access, 402 when the
  workspace is read-only.

An item on the wire is `{item-id, workspace-id, parent-id, item-type, data,
title, stag, created, updated, deleted}`, where `data` is the client's
transit-JSON for the item's `:data` and `title` is a plain copy of its name
for search. Writes send `{item-id, parent-id, item-type, data, title?,
deleted?}`.

### Account events

Besides items, the socket carries `{"type":"account","event","workspace-id"?}`:
`user` (your profile or settings changed), `workspaces` (you joined, left or
changed role in a workspace, or one was renamed or changed plan), `members`
(a workspace's members or roles changed) and `workspace` (its name, plan or
status changed), `teams` (a team was made, changed or deleted: the sidebar reads
them again) and `team-access` (see "Teams and their sections"). The client reads `account.get-user` again (and the members).
A socket whose user was removed from its workspace is closed after the event.

### Plans and limits

With `BILLING=off` nothing is limited. With billing on, every plan has every
feature and unlimited boards and objects (`limits` is `{}`):

- Storage: the trial has 5 GB, Solo 10 GB, and Team 10 GB per purchased seat
  (see "Billing (Stripe)").

`plan-features` lists what the plan restricts (the client's local library has
everything).

### History retention

The change log (`item_log`) grows with every edit, so the server forgets old
history: every `ITEM_LOG_RETENTION_DAYS` (default 90; `0` keeps everything)
it deletes, hourly, the changes older than that which a newer change of the
same item has replaced, and the old tombstones of deleted items. The newest
version of every live item is always kept, so a board's time machine can still
show it as it was at the start of the window (older changes simply are not
there). Only history is forgotten, never an item.

### Voting

One session runs at a time per board (tables `voting_sessions`, `votes`).
A session answers `{session-id, started-by, votes-per-person, started, ends-at
(ms, the timer, or null), running?, mine: {object-id: n}, votes-left}`; once it
has ended (by `voting.end` or its timer) it also has `votes: {object-id:
total}` and `votes-by-user: {user-id: {object-id: n}}`. Until then people see
only their own votes. A start or an end is sent to everyone on the board as
`{"type":"voting","board-id","session-id"}` and clients read the session again.
In the page, the Voting panel starts a session, a bar over the board votes
for the selected object, bubbles show the votes, and the results list the top
five; card stacks sort by the last ended session's votes.

### Comments, mentions and notifications

Comments are `comment` items of a board (or doc page): `:content` (blocks of
text), `:user-id`, `:attached-to-id` (an object, a task, the page, or the first
comment of the thread for a reply), `:pos` (a free comment), `:resolved`. A
**mention** is an element `[:ref {:user-id id} "@Name"]` (or `{:team-id id}`)
in the content. As items are written (`items::write`, then
`notifications::after_write`) the server makes notifications: each person
named, or each member of a team named, is told of a **mention** (a person
already told of a comment hears of a later edit only for a mention it adds);
the first comment, and everyone who wrote in the thread, hear of a **reply**;
the people following a task (`:follower-ids`) or a board (`board_follows`) hear
of a **comment**; a person a task is assigned to (`:assigned-to`) hears of an
**assignment**. Never the author, never twice for one comment, only members
of the workspace. Everyone told hears `{"type":"account","event":
"notifications","workspace-id"}` on their account channel and reads the inbox
again.

In the page: the inbox is the navbar's Inbox row (with the unread count) and
`/inbox`: the notifications beside the open item, each saying who did what and
where; opening one marks it read and shows the thread (a comment link,
`/<board-slug>-comment-<id>`, opens the board with its thread focused); the
header's menu marks all read or deletes all, and a row marks one unread or
deletes it (with an Undo). The comments panel (the command "Show comments
panel", or the Comments button of a doc page) lists the threads and has the
user's settings for the board: show comments on the board, show resolved
comments, and notifications for all comments. A card's page and a doc page have
a discussion: threads written in place. Comments can be undone with the
board's undo.

### Sharing in the client

`/?item=<id>` (where share emails lead), or a board's own address for someone
outside its workspace (`items.open-public`), opens the shared
board or folder. A member of its workspace gets it in their workspace; anyone
else is a guest: the page reads it with `items.sync-shared`, follows it on
`/api/events.sub?item-id=`, and shows a "Shared with you" workspace whose tree
is the shared item, read-only for a viewer and editable for an editor (a
role change applies on the next load). A reload while a guest stays there
until the user switches workspace. Boards and folders have a Share button
(people by email, workspace teams, anyone with the link, remove) and the navbar lists what
other workspaces shared with the user (`items.list-shared-with-me`).

### Public access, anonymous visitors and embeds

As in the original (`[:policy :public {:access :password
:allow-visitor-updates}]`), an item's own address opens for anyone when its
**public access** is on (the Share dialog's "Anyone with a link": no access,
can view, can comment, can edit; the nearest item up the tree with a setting
decides). There are no secret link tokens: the item's id is its address, and
the setting is the whole of who may open it. Someone not signed in who opens
it gets a visitor session from `POST /api/account.get-visitor-token
{item-id}` (a uuid or the labeled URL's short id; 404 and no session for an
item nobody may open) and becomes an anonymous **visitor** (`visitors.rs`): a `users` row flagged
`visitor` with a session in the `boards_visitor` cookie (`SameSite=None;
Secure; Partitioned` over HTTPS, so it works in an embed; at most 30 new
visitors per address an hour; forgotten 30 days after their session ends).
A visitor is a guest of the shared item and nothing more:

- only public access reaches them, and only as viewers unless it allows
  visitor updates (`items.set-public-access {…, allow-visitor-updates}`,
  editors of the item; the original's "Allow anonymous comments (and
  edits)", off by default); signed-in people get its access either way;
- the API answers a visitor only `visitors::ACTIONS` (reading what is
  shared, opening it, mention suggestions, the user's own settings);
  everything else is 403 `sign-in-required` (also reports: only accounts
  report); MCP, invitations and API tokens are for accounts; writes go
  through the guest socket with the role above;
- `account.get-user` answers `visitor?: true` and no workspaces;
  `account.get-avatar` names a visitor "Anonymous viewer".

Public access with a password asks for it (`items.open-public`; 10 tries
per person and 100 in all per 10 minutes); members never need it, and the
hash never leaves the server. Turning it off, changing its password or its
visitor updates tells the guests' open sockets, which check their access
again and close when it is gone (the account event `shares` on the
workspace channel). Link shares and their tokens from before migration
`0035` are gone; their old `/share/` addresses no longer open anything.

**Leaving and the workspace's link policy**: a guest gives back what was
shared with them with `guests.leave-item {item-id}` (their own share and
their visit by its public access; "Leave board" in its menus). `workspace.get-link-access
{workspace-id}` (members) and `workspace.set-link-access {workspace-id,
workspace-external-links: allowed|disabled}` (admins; Settings → General,
"Public link access"): disabled, no public access can be turned on and every
item's stops working at once (its guests' sockets close); people and teams
can still be given access. A change to an item's shares tells the guest sockets
of it and of what is inside it (account event `shares:<item-id>`, or `shares`
for the workspace's setting); members' sockets don't pass it on. A visitor's
session also fails closed on the routes that aren't for them: exports and
imports, the task export, `/auth/connect`, MCP and the Platform admin pages.

**Embeds**: the Share dialog's Embed tab (the board menu's Embed…) shows
`<iframe … src="/embed/{short id}?color-mode=light|dark|system[&presentation=1][&vw=…]">`
(the original's address); `GET /embed/{id}` makes a visitor for an item
anyone may open (404 otherwise; a signed-in caller as themselves) and opens
`/?item=<id>&embed=1&…`, where the app shows the board alone
(`board.embed.state`). HTML pages may be framed by any site with `embed=1`
in the address and only by the app itself otherwise (`Content-Security-Policy:
frame-ancestors`).

### AI

Off unless `ANTHROPIC_API_KEY` is set (`account.get-user` says `ai?`). The key
is sent only to the Messages API (`ANTHROPIC_BASE_URL`, default
`https://api.anthropic.com`, points it elsewhere) and never logged. The mind
map context bar's sparkles button asks `ai.generate-ideas` for ideas about the
selected node and adds them as its children; without the key the button stays
disabled. Ideas use Sonnet and cost a credit (see "AI chat", usage and credits).

### Templates

Templates have no server routes: a template is a board copy flagged
`data.template?` in a "Templates" folder of the Private section, so it syncs,
is exported and is trashed like any board. Save as template (board menu and
command palette, server mode) copies the board; the toolbar's Template tool
opens the browser, which inserts a template's objects into the open board or
makes a new board from it.

The browser also lists the **built-in starter set** (about thirty boards the client
carries as data, `template.builtin.data.*`: retrospectives, brainstorm, kanban, story
map, flowchart, org chart, SWOT, lean canvas and so on), made into objects when they
are shown or used; nothing of them is stored on the server. `BUILTIN_TEMPLATES=off`
hides them for everyone (`account.get-user` answers `builtin-templates?: false`);
they are on by default.

### Live sync: `GET /api/events.sub?workspace-id=…` (WebSocket)

- Server → client: `{"type":"hello","connection":uuid}`; `{"type":"items",
  "stag":n,"items":[...],"origin":uuid|null}` for every commit in the
  workspace (a client skips its own `origin`); `{"type":"presences",
  "board-id","presences":[…],"watching"?:n}` every 50 ms (every 100–200 ms
  to viewers of a busy board) while people on its board move, with what
  changed of the others near its view (server/src/presence.rs): an entry
  `{"connection","user-id","state":{…},"full":true}` is a whole state, one
  without `full` only the fields that changed (a removed one null) to merge
  into the last, `{"connection","state":null}` someone gone (from the
  board, or into a crowd); those not near come with their name only (no
  pointer). On a board with more than 25 who can't edit, those aren't
  listed one by one: `watching` is how many they are, when it changes;
  `{"type":"left",
  "connection"}`; `{"type":"voting","board-id","session-id"}` (a voting
  session started or ended); `{"type":"account","event","workspace-id"}` (see
  "Account events"); `{"type":"resync"}` (fell behind: call `items.sync` from
  the last stag).
- Client → server: `{"type":"write","items":[...]}` (answered
  `{"type":"written","stag","limits"}` or `{"type":"error","message","code"?}`);
  `{"type":"presence","board-id","state":{...}}`; `{"type":"ping"}`.

A guest (shared with, not a member) subscribes with `?item-id=` instead of
`?workspace-id=` and hears and writes only inside that item.

**Rooms per board** (`&rooms=1`, what the web client does; server/src/hub.rs):
the socket says which boards and docs it has open, `{"type":"rooms",
"board-ids":[…]}` (at most 8; again whenever that changes), and is answered
`{"type":"opened","board-ids":[those it may see],"at":{id: stag}}`. It then
hears the objects of those boards (`items` with `"board-id"`) and their
presence, and the rest of the workspace as before (the tree, docs' blocks,
comments, tasks; an object moved between boards, with `"moved"`). Of other
boards' objects it hears only `{"type":"changed","stag","board-ids"}` (at
most every 250 ms a board, and once until it sends `rooms` again), and reads
them (`items.sync` from `stag` − 1) when it next opens a board, at once when
the board is open already. `resync` carries `since`: read from there. A
socket without `rooms=1` hears everything, as above.

First loads of a workspace (`items.sync` from 0) are kept in parts, one per
board's objects and one for the rest (server/src/loads.rs): when the
workspace changed, only the changes since are read and the boards whose
objects changed are read again; any other change reads it all again.

### AI chat

`ai.chat` (the app's agent panel, `defmod-.`) is Claude (Messages API with the same `ANTHROPIC_API_KEY` as the ideas)
with the MCP endpoint's tools, run as the caller. The server sends the conversation and the tools, runs the tool calls the
model asks for (up to 8 rounds) and answers the final text with the calls it made. It can read and edit boards and docs,
draw flowcharts and sequence diagrams from Mermaid, comments, voting and templates; it never invites, shares, imports or
exports. Without the key `account.get-user` says `ai?: false` and the panel shows as unavailable.

- **Saved chats.** The panel names a chat (`chat-id`) and sends each turn as `text` (with `images`); the server keeps
  the turns in `ai_chats` (each person's own, per workspace), so `ai.list-chats` / `ai.get-chat` restore them on any
  device. Earlier turns go back to the model as text; the 10 newest images go as image blocks before their text.
- **Deleting asks first.** In a saved chat the model also has `delete_objects` and `delete_item` (with a `reason`).
  When it calls one, the server keeps the turn (`pending`) and answers `confirm` ("Delete items?", the items it would
  delete, of those the caller may edit); the panel shows Deny / Always Allow / "Delete N items" and answers with
  `confirmation`. Deny is told to the model as "Cancelled by user.", no answer in 20 s (`timeout`, or an approval that
  arrives later) as "Cancelled: confirmation timed out …"; Always Allow stops asking in that chat. A turn sent while a
  confirmation waits ends the waiting turn. Without `chat-id` (`messages`) nothing is deleted.
- **Models.** `AI_MODELS` lists the models the panel offers (`id=Label` pairs, comma separated, the first the
  default; default `claude-sonnet-5-5=Sonnet 5.5,claude-opus-5-5=Opus 5.5,claude-haiku-4-5=Haiku 4.5`: Sonnet by
  default, Opus to pick). Other models are refused.
- **Prompt caching.** The tools render first, then the system prompt in two blocks: the fixed instructions (the same
  for every chat, with a `cache_control` breakpoint, so tools and instructions are cached for everyone) and the chat's
  scope (workspace, open board, folder). The request's top-level `cache_control` (automatic caching) puts a second
  breakpoint at the end of the conversation, so each round reads the history before it from the cache.
- **Usage and credits** (`ai_usage.rs`, migration `0036`). Every request is recorded in `ai_usage`: user, workspace,
  `kind` (chat, ideas), model, input, output, cache read and write tokens, and credits. A credit is one Sonnet turn:
  a turn (a message to the agent, however many rounds, or one "generate ideas") costs Sonnet 1, Opus 2, Haiku 0.5,
  counted on its first request; requests on someone's own key (`source` `byo`) cost none. With billing on, the
  monthly allowance and bought credits are `ai_credits.rs`' (`billing::ai_credits_left`), and a new turn without credits left answers
  402 `ai-credits-exhausted` ("AI credits are exhausted for this workspace."); the panel shows the original's
  "You’ve used all of your AI credits." with Buy more credits and the MCP route (Settings → Developers). With
  billing off nothing is metered. `ai.usage {workspace-id}` (members): `{metered, period-start, credits-used,
  credits-left, allowance, mine, by-model: [{model, requests, credits, input-tokens, output-tokens,
  cache-read-tokens, cache-write-tokens}]}`; `ai_usage::credits_used(db, workspace, since)` for billing.
- Not done: the original streams a turn live to the person's other open devices; here another device sees a turn
  once it is saved (when it opens the chat).

### Bring your own AI

A workspace (its admins, Settings → AI) or a person (Settings → My AI, for every workspace that allows it) can use
their own key instead of the server's (`ai_keys.rs`, `ai_provider.rs`, migration `0037`). Providers: Anthropic,
OpenRouter, OpenAI, Google Gemini, xAI, Mistral, and any OpenAI-compatible base URL (Ollama, LM Studio and other
local servers; the key is optional there). Each key has its model, picked from the provider's model list API
(`ai.list-provider-models`) or typed by id; "Test connection" sends one tiny request (`ai.test-connection`).

- **Which key a turn uses:** the person's own, unless the workspace's admins require the workspace's
  (`ai.set-policy {workspace-id, allow-personal}`); else the workspace's; else the server's `ANTHROPIC_API_KEY`
  (metered by credits); else 501 `ai-no-key`, and the agent panel and the ideas button say how to add one.
  `account.get-user` answers `ai?` (AI shows: a server key, or keys can be added) and `ai-server-key?`;
  `ai.models {workspace-id}` the models of the key in use (`setup?` without any).
- **Provider layer:** the agent's conversation stays in the Messages API's shape; for OpenAI-style providers
  `ai_provider.rs` maps messages (system, text, images as data URLs), tools (functions), tool calls and results
  (`tool_calls` / `tool` messages) and stop reasons both ways, and reads their usage (cached prompt tokens as
  cache reads). Anthropic keeps its prompt caching breakpoints; OpenAI-style providers cache on their own. Turns
  are whole requests (no streaming), as the agent's always were. Recorded fixtures of each provider's tool call
  answer (`server/tests/fixtures/ai/`) are read in `cargo test`, so a mapping change can't silently break one.
- **Billing:** turns on someone's own key spend no credits; their usage is recorded with `source` `byo`.
- **Keys** are encrypted at rest with AES-256-GCM (`AI_KEYS_SECRET`: 32 bytes as base64 or 64 hex characters; each
  key bound to its workspace or person), never answered back after saving (only `key-last4`; members see the
  workspace's provider and model, not even that), never logged (a provider's error is passed on with the key taken
  out), and aren't part of exports or the app's state (so not of bug-report snapshots). Without `AI_KEYS_SECRET`
  keys can't be added (`ai-keys-off`); `scripts/dev-server.sh` sets a development one.
- **OpenAI-compatible addresses** must be http(s) and, on a server with billing on, public (no private, local or
  link-local address, checked when saved and when called, without redirects); a self-hosted server (billing off)
  or `AI_ALLOW_PRIVATE_URLS=1` allows local ones such as `http://localhost:11434/v1`.
- Actions: `ai.providers`, `ai.get-settings {workspace-id}` (`{byo?, server-key?, allow-personal?, admin?,
  workspace, personal, using}`), `ai.set-key {workspace-id, scope: workspace|personal, provider, key?, model?,
  base-url?}` (workspace: admins; no `key` keeps the saved one for the same provider), `ai.remove-key
  {workspace-id, scope}`, `ai.set-policy`, `ai.list-provider-models`, `ai.test-connection` (`{ok, model, error?}`;
  the workspace's key: admins only). A saved key is only ever sent to the address it was saved for: another
  address needs the key given again.

### Other routes

`GET /api/task-export.fetch?workspace-id=&project-id=&include-comments=` answers a board's tasks as a CSV file (read access to the
board is enough): `Title, Status, Assignee, Due date, Tags, Followers, Created, Updated, Link`, plus `Comments` with
`include-comments=true`.

`GET /auth/login?next=&org=`, `GET /auth/callback`, `POST /auth/logout`,
`GET /invite/{token}` (joins, then opens `/?workspace=<id>`),
`GET /embed/{id}` (an item's embed), `POST /api/account.get-visitor-token`, `GET /app-config`,
`POST /stripe/webhook`, `GET /internal/tls-allowed?domain=` (Caddy),
`POST /mcp`, `GET /healthz`, `GET /admin` (Platform admin), `GET /setup`
(the sign-in page). With `DEV_AUTH=1` only:
`GET /auth/dev-login?email=&name=&next=` logs in as `email` without Zitadel
(the same user `x-dev-user: email` acts as).

### Local editions: `/auth/connect`, CORS and the version handshake

The standalone web app and the desktop app sign in to a server to sync
boards with it (docs/DISTRIBUTION.md, `server/src/connect.rs`):

- `GET /auth/connect?origin=&state=&client=` sends the signed-out to sign in,
  then asks "Allow Boards at `origin` to use your account?" (`origin` is the
  app's own: `https://…`, `http://…` or the desktop's `boards://app`).
  `POST /auth/connect` (that form: Allow or Cancel) creates an API token for the
  account named `<client> (<origin>)` and redirects to
  `/auth/connect/done#token=&state=&origin=&server=`, whose page hands the
  fragment to `window.opener` with `postMessage` to `origin` only (the desktop
  reads the URL itself).
- `POST /auth/connect/revoke` with `Authorization: Bearer <token>` revokes that
  token (the app's Sign out).
- Live sync takes the token too: a browser can't give a WebSocket headers, so
  `/api/events.sub` also reads it from `Sec-WebSocket-Protocol: boards,
  bearer.<token>` and answers the `boards` protocol.
- Every route answers CORS for any origin without credentials, so a page
  elsewhere can call `/api/*` with a bearer token but never with the session.
- `GET /app-config` also answers `version` (the release), `protocol` and
  `min-client-protocol` (`server/src/version.rs`, `app.version`) and
  `connect: true`.

## The client against the server

The client (`src/cljs`) runs in one of two modes, chosen at boot
(`app.main/boot`):

- **Local** (no server; parity runs with `?parity` always): the single-user
  library in the browser, exactly as before.
- **Server**: `GET /app-config` answers JSON. Then:
  - `app.api/request` is `POST /api/<action>` with `{"params"}` and the
    session cookie; a 401 goes to `login-url` with `next` set to the current
    page.
  - `app.server/load!` reads `account.get-user`, picks the workspace
    (`?workspace=`, the custom domain's, the last one used, else the first)
    and loads its items with `items.sync` from 0 into the item store
    (`items.sync.wire` converts the wire format; objects without `:gfx` are
    rendered).
  - `items.realtime.state` keeps the store in sync: every change to the store
    is compared with what the server has and written over
    `/api/events.sub` in batches; others' commits merge in; `resync` and
    every (re)connect fetch `items.sync` from the last stag. Writes are
    tracked until acknowledged so an answer that crossed them can't undo
    newer local edits.
  - Presence: the pointer and selection on the open board go out ~20 times a
    second; others' cursors and selections are drawn over the canvas
    (`board.multiplayer.views`).
  - The sidebar header shows the workspace menu (switch, create, invite,
    settings, log out) and `workspace.settings.views` holds members and
    invitations, teams, billing, domains and general settings.
  - Preferences and settings are kept by the server per user
    (`account.update-user-data`); the last board is kept per user and
    workspace in `localStorage`.
  - **Account events**: the socket tells the page when the account changed
    (a role, a plan, the members, the settings), and it reads the account again
    (`account.state.events`). A role change turns the open workspace read-only
    or editable at once.
  - **Plans and limits**: a trial or plan's seats and storage (billing on
    only). A workspace whose trial ended or whose subscription lapsed is
    read-only, with a "Choose a plan" bar.
  - **Images and files**: the File and Image tools, paste and drop upload
    through `attachment.*`; images are `:attachment` objects. **Crop** works on
    the object alone (`:crop`, fractions of the picture): the context bar's
    Crop shows the whole picture with a rect to drag (Freeform or Square,
    Reset crop, Done), and the board is saved like any change.
  - **Sharing and guests**: `/?item=<id>` opens a shared item (see "Sharing
    in the client"); boards and folders have a Share dialog.
  - **History mode** (the time machine): the page reads `items.list-log` a
    page at a time and shows the board as it was at any change.
  - **Comments and the inbox**: the comment tool, badges and their clusters,
    the comments panel, discussions on cards and pages, mentions (the
    search for them is `items.list-mention-suggestions`) and the Inbox (see
    "Comments, mentions and notifications"); a commenter gets all of it with
    the board read-only.
  - **Voting**: the Voting panel starts a session (`voting.*`); while it runs
    hovering an object shows a bubble to vote with, and a bar shows the votes
    left and the clock and ends it; the results list the top five.
  - **Links**: a link object asks `link.enrich` for its page's title and icon
    (and picture: a link with a picture is a card); the editor's link menu
    lists a typed address's page title.
  - **Templates** (a flagged copy of a board, see "Templates") and **AI ideas**
    (the mind map's sparkles button, see "AI") are server mode only.

## Development

```
docker compose --env-file deploy/dev.env -f docker-compose.yml -f deploy/docker-compose.dev.yml up -d db zitadel
cd server && DATABASE_URL=postgres://boards:devpassword@127.0.0.1:5434/boards \
  ZITADEL_ISSUER=http://localhost:8081 ZITADEL_SERVICE_TOKEN_FILE=<pat.txt copied from the zitadel container> \
  PUBLIC_URL=http://localhost:8099 BIND=127.0.0.1:8099 CLIENT_DIR=../target/next cargo run
```

Browser tests: `BOARDS_URL=http://localhost:8099 npm run test:server` runs
against that server (`DEV_AUTH=1`); `npm run test:server:builtin` against a
server with `AUTH=builtin` and `PLATFORM_ADMINS=owner@example.com` (it
creates that owner on a fresh database), e.g. the container.

`DEV_AUTH=1` additionally accepts an `x-dev-user: <email>` header in place of
a login, and enables `/auth/dev-login` (tests only; never in production).

`scripts/dev-server.sh` does the above with the client: it assembles the
built client (`npm run next:build`, then `scripts/client-dir.mjs` links
`index.html`, `target/next/js`, `public/s` and `public/fonts` into
`target/server-client`), copies the service token out of the Zitadel
container and runs the server on http://localhost:8099 (`PORT`,
`DATABASE_URL`, `BILLING` override). Log in through Zitadel
(admin@boards.test / Admin-pass-123!, skip the 2FA setup) or with
`/auth/dev-login?email=you@test.dev`.

Browser tests of the client in server mode (Playwright, against a running
server with `DEV_AUTH=1`; `BOARDS_URL` defaults to http://localhost:8099):

```
node tests/server/collab.mjs         # two users: live edits, presence, reconnects, MCP edits
node tests/server/mcp.mjs            # an agent builds a board with every object type, then it opens in the browser
node tests/server/notifications.mjs  # mentions, replies, assignments, the inbox actions, commenters, recipients and mention search
node tests/server/comments.mjs       # the comment tool, clusters, the inbox, comment links, the comments panel, discussions
node tests/server/mcp-shapes.mjs     # MCP writes the same data as the app, object type by object type
node tests/server/asset-access.mjs    # who reads an uploaded file: members, public access, private teams, anyone with the link; agent lookups of hidden ids
node tests/server/team-sections.mjs   # team sections, icons, private teams hidden from non-members (items, socket, reads)
node tests/server/team-sections-ui.mjs # the sidebar's Teams, the team page, the icon picker, Join team
node tests/server/workspace.mjs      # invites, members, teams, domains, workspaces, logout (BILLING=off)
node tests/server/billing.mjs        # with billing on and Stripe sandbox prices
node tests/server/zitadel-login.mjs  # the real login through Zitadel
```

Uploads in a bucket: the dev compose has MinIO (`docker compose --env-file
deploy/dev.env -f docker-compose.yml -f deploy/docker-compose.dev.yml up -d
minio`); `STORAGE=s3 scripts/dev-server.sh` points the server at it (bucket
`boards`, made at start). `cargo test storage` signs a request like AWS's own
example and, with `S3_TEST_ENDPOINT=http://127.0.0.1:9000 S3_TEST_BUCKET=boards-test
S3_TEST_ACCESS_KEY_ID=boardsdev S3_TEST_SECRET_ACCESS_KEY=devpassword`, stores,
reads and deletes in it; the browser tests that upload (`asset-access`,
`attachments`, `imager`, `portability`, `reports`) run against either storage.

## Configuration

Settings come from environment variables; `.env.example` lists them all:
`MODE` (`selfhost`, the default: no billing, usage, reports, platform admin or custom domains, every
feature on; `platform`: all of those; docs/SELF-HOSTING.md),
`DATABASE_URL`, `PUBLIC_URL`, `BIND`, `AUTH` (`builtin`/`zitadel`),
`ZITADEL_ISSUER`, `ZITADEL_INTERNAL_URL`, `ZITADEL_CLIENT_ID`,
`ZITADEL_CLIENT_SECRET`, `ZITADEL_SERVICE_TOKEN(_FILE)`, `SMTP_URL`,
`SMTP_FROM`, `PLATFORM_ADMINS`, `STRIPE_SECRET_KEY`,
`STRIPE_WEBHOOK_SECRET`, `STRIPE_PRICE_SOLO_ANNUAL`, `STRIPE_PRICE_TEAM`,
`STRIPE_PRICE_TEAM_PACK`, `STRIPE_PRICE_AI_CREDITS`, `STRIPE_PRICE_STORAGE`,
`STRIPE_API_BASE`, `BILLING_CONTACT_URL`,
`BILLING` (`on`/`off`), `STORAGE_DIR` (uploads; default `data/assets`),
`S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`, `S3_REGION`, `S3_ENDPOINT`,
`S3_PREFIX`, `S3_CREATE_BUCKET` (uploads in an S3-compatible bucket; see "Uploaded files"),
`ANTHROPIC_API_KEY`, `ANTHROPIC_BASE_URL` and `AI_MODELS` (AI ideas and the agent chat),
`TRUSTED_PROXIES` (the proxies whose `X-Forwarded-For` counts for per-address limits; none by default),
`AI_KEYS_SECRET` (encrypts the AI keys people bring) and `AI_ALLOW_PRIVATE_URLS` (local OpenAI-compatible servers with billing on),
`ITEM_LOG_RETENTION_DAYS` (history kept; default 90),
`HUB_BUS` (`postgres`: live updates cross between several server processes sharing the database, through `LISTEN/NOTIFY`; see docs/PLATFORM.md, Scaling),
`LINK_ENRICH_ALLOW_PRIVATE` (tests only: link.enrich and link.snapshot may fetch private addresses),
`CHROMIUM_PATH` (the browser for page snapshots; else `chromium`, `chromium-browser` or `google-chrome` on the PATH).

## Page snapshots

A link's bar has a Take snapshot menu (Thumbnail, Desktop head, Desktop full, Mobile head, Mobile full): each is a
`link.snapshot` call, and the picture becomes the link card's picture. The server loads the page in a headless
Chromium (`server/src/snapshot.rs`), driven over the DevTools protocol, one at a time per two browsers.

The server loads whatever address a user typed, so the browser is kept from the inside network: it starts in an
empty profile, behind a proxy of the server's own (`--proxy-server`, with loopback no longer exempt from it) which
resolves each host itself, refuses any with a non-public address (the rule of `link.enrich`) and connects to the
address it checked. A page's own requests, redirects and rebinding names go through the same check; HTTPS is
tunnelled (CONNECT), not opened. The browser is killed when the picture is taken or after 45 s.

Snapshots are off unless the deployment opts in, because the browser renders strangers' pages and runs
without Chromium's sandbox (a container lacks the privileges it needs): set `CHROMIUM_PATH`, or `SNAPSHOTS=1` to
use the first Chromium on `PATH`. Otherwise the action answers 501 `snapshots-unavailable` and the link bar tells
the person that the snapshot failed. Each person may take 10 a minute (429 `rate-limited`), at most two run at
once, and WebRTC's UDP (which a proxy can't see) is turned off. `cargo test` runs the proxy's tests and, when a
browser is configured, takes real snapshots of a local page.

## The container

The image (`Dockerfile`) runs `deploy/entrypoint.sh`, which makes one
container a whole Personal or Team server; everything it keeps is under
`/data` (`DATA_DIR`):

- Without `DATABASE_URL` it starts Postgres inside the container
  (`/data/postgres`, created on first start, reachable only through a socket
  inside the container) and stops it cleanly on `docker stop`.
- Uploads go to `/data/assets`, or to an S3-compatible bucket with
  `S3_BUCKET` (see "Uploaded files").
- `DOMAIN=boards.example.com` (with ports 80 and 443 published) runs Caddy
  inside the container for an automatic certificate; `PUBLIC_URL` then
  defaults to `https://$DOMAIN`.
- Without `ZITADEL_ISSUER` sign-in is built in, and the first visit asks for
  the owner account.
- `boards-server healthcheck` is the image's `HEALTHCHECK`.

Backups of a single container: the database with
`docker exec <container> runuser -u postgres -- pg_dump -h /run/postgresql -U boards boards > boards.sql`
(or `pg_dump` against `DATABASE_URL` when it's external), and the uploads in
`/data/assets` (`docker cp <container>:/data/assets ./assets`). Restoring is
the reverse into a fresh `/data` volume, before the first start.

`docker-compose.yml` runs that container alone by default. Its `platform`
profile adds Postgres, Zitadel and Caddy (custom domains with on-demand
TLS); `.env.example`'s Platform section points the container at them and
holds the Stripe keys. Targeting services by name (`up -d db zitadel`, as in
Development above) enables them without the profile.

## Phases

1. Workspace scaffold, config, Postgres and migrations, health checks, docker-compose.
2. Items store, `items.*` actions, and sync over HTTP and WebSocket.
3. Zitadel login, sessions, workspaces/teams/members/invitations.
4. Permissions and sharing.
5. Stripe billing and entitlements.
6. Custom domains (Caddy on-demand TLS).
7. MCP endpoint and API tokens.
8. Client: `app.api` against the server, the login flow, live sync and presence
   (done: see "The client against the server").
9. Accounts in the page: settings sync, account events, plan limits, attachments
   (done).
10. Shares and guests, templates, AI ideas, link titles, history and its
    retention, voting (done: see their sections above).

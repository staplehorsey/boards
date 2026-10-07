# Running the Boards Platform

The Platform edition hosts many customers' workspaces on one deployment:
each workspace is a Zitadel organization (its own SSO and MFA), may have its
own custom domain (automatic HTTPS), and pays for a plan through Stripe. The
people in `PLATFORM_ADMINS` run it from `/admin`. docs/EDITIONS.md compares
the editions; docs/SERVER.md documents the server and every setting.

## What runs

`deploy/platform.yml` (docker compose):

| Service | Image | Does | Volume |
|---|---|---|---|
| `boards` | `boards:<version>` (`npm run dist:server`) | the server and the client | `assets` (uploads, unless they're in a bucket) |
| `db` | `postgres:16-alpine` | Boards' database and Zitadel's | `db` |
| `zitadel` | `ghcr.io/zitadel/zitadel` | sign-in, organizations, SSO, MFA | `zitadel-secrets` (the server's service token) |
| `caddy` | `caddy:2-alpine` | HTTPS for `BOARDS_DOMAIN`, `AUTH_DOMAIN` and verified custom domains | `caddy` (certificates) |

Only Caddy listens publicly (80 and 443).

## First start

1. A machine with Docker, 2 CPUs and 4 GB of memory or more, and two DNS
   names pointing at it: `BOARDS_DOMAIN` (the app) and `AUTH_DOMAIN` (the
   sign-in pages).
2. Build or pull the image: `npm run dist:server` builds `boards:<version>`
   and `boards:latest` from this repository.
3. Settings: `cp deploy/platform.env.example deploy/platform.env` and fill it
   in: the domains, the admin account, `PLATFORM_ADMINS`, the two secrets,
   Stripe and SMTP.
4. Start: `docker compose -f deploy/platform.yml --env-file deploy/platform.env up -d`.
   Zitadel sets itself up on its first start (a minute or two); the Boards
   server waits for it and then creates its sign-in app in Zitadel.
5. Billing: with the Stripe keys set,
   `docker compose -f deploy/platform.yml --env-file deploy/platform.env run --rm boards boards-server stripe-setup`
   creates the Solo and Teams prices; put the printed ids in
   `STRIPE_PRICE_SOLO_ANNUAL`, `STRIPE_PRICE_TEAM`, `STRIPE_PRICE_TEAM_PACK`, `STRIPE_PRICE_AI_CREDITS`, `STRIPE_PRICE_STORAGE`, add a Stripe webhook to
   `https://BOARDS_DOMAIN/stripe/webhook` (its signing secret is
   `STRIPE_WEBHOOK_SECRET`), and `up -d` again.
6. Open `https://BOARDS_DOMAIN`, sign in as `ADMIN_EMAIL` (you'll change the
   password), and open **/admin**.

## Multi-tenant settings

| Setting | What it does |
|---|---|
| `PLATFORM_ADMINS` | emails that get `/admin`: every workspace with owner, plan, members, boards, last activity; comp a plan; suspend |
| `BILLING`, `STRIPE_*` | plans: without a paid plan a workspace has the free limits (objects per month, upload size, storage) |
| `SMTP_URL`, `SMTP_FROM` | invitations, password resets, notifications |
| `ITEM_LOG_RETENTION_DAYS` | how much board history every workspace keeps |
| `HUB_BUS` | `postgres` when several `boards` containers share the database (see Scaling) |
| `GROUP_COMMIT` | on by default: a workspace's writes that arrive together are committed together, one transaction for all (`server/src/commit.rs`; none is acknowledged before the commit, one that fails is retried alone); `off` commits each on its own |
| `ANTHROPIC_API_KEY` | AI ideas, for every workspace |
| custom domains | customers add and verify them in Settings → Domains; Caddy asks the server (`/internal/tls-allowed`) before getting a certificate, so only verified domains get one |

Customers manage their own members, teams, SSO, domains and billing in their
workspace's Settings.

## Desktop and web users

People using the standalone web app or the desktop app sign in to the
platform with **Sync with a server…** (docs/DISTRIBUTION.md): the platform's
address, then its usual sign-in, then **Allow**. That creates an API token for
their account (listed with their other tokens) and syncs the boards they pick
into their workspace.

## Upgrades

1. Back up (below).
2. Build or pull the new image, set `BOARDS_IMAGE`, and
   `docker compose … up -d`. The server applies its database migrations on
   start. Clients served by the server update on the next page load; desktop
   and web apps that sync with it keep working as long as their protocol is
   supported (`/app-config` answers `version`, `protocol` and
   `min-client-protocol`), and are told to update otherwise.

## Backups

- Database: `docker compose … exec -T db pg_dumpall -U boards > boards-$(date +%F).sql`
  (both databases, Boards' and Zitadel's).
- Uploads: the `assets` volume (`/data/assets` in the `boards` container), or
  the bucket when `S3_BUCKET` is set.
- `deploy/platform.env` (the secrets; without `ZITADEL_MASTERKEY` Zitadel's
  data can't be read).

## Scaling

One `boards` container serves a few thousand active workspaces on a modest
machine: live sync is in memory, and Postgres does the rest.

- **Postgres** is the first limit: give it memory (`POSTGRES_SHARED_BUFFERS`
  about a quarter of the machine's) and fast disk, or move it to a managed
  Postgres (set `DATABASE_URL` in platform.yml and drop the `db` service; Zitadel
  needs its own database there too). The server opens up to 20 connections.
- **Uploads in a bucket.** Set `S3_BUCKET` and its keys in platform.env
  (any S3-compatible service: AWS S3, Cloudflare R2, Backblaze B2, MinIO; see
  docs/SERVER.md, "Uploaded files") so the files don't live on one
  container's volume. Reads still go through the server's access checks; the
  bucket stays private. Back the bucket up (or turn on its versioning) with
  the database.
- **Several `boards` containers** share the load with `HUB_BUS=postgres`
  on each: live updates cross between them through Postgres
  `LISTEN/NOTIFY` (`server/src/bus.rs`). Item changes are notified inside the
  write's transaction, so every container hears a workspace's changes in
  commit order; an event too large for a notification goes through the
  `hub_events` table. Put any load balancer in front (round robin is fine:
  no sticky sessions are needed, a WebSocket stays on the container it
  opened on). Each container needs:
  - the same `DATABASE_URL`, and `HUB_BUS=postgres` (without it, people on
    different containers only see each other's changes on their next sync);
  - uploads in a bucket (above): files on one container's volume aren't
    seen by the others;
  - its share of Postgres connections: each opens up to
    `DATABASE_POOL_SIZE` (default 20), plus one for listening; keep
    containers × (pool + 1) under the database's `max_connections` (100 by
    default) with room for Zitadel and maintenance.
  Sign-in rate limits are per container. A container that loses its
  database connection for a while tells its clients to resync when it is
  back. `perf/cluster.sh` runs three behind a small TCP proxy
  (`perf/proxy.mjs`) for trying it; perf/README.md has what it does under
  load.
- **Zitadel** scales separately (it's stateless next to its database).
- Page snapshots (`SNAPSHOTS=1`) run a Chromium per snapshot, at most two at
  a time: give the container 1 GB more memory if you turn them on.

# Self-hosting Boards

How to run Boards on your own server for yourself or a team. This page is written so that a
person or an agent can follow it from start to finish. Every step says how to check that it
worked. Where the page says "stop and ask", the agent should ask its operator before going on.

## What you get

`MODE=selfhost` is the default. It runs everything people need to work together:

- boards, docs and tasks, edited live by many people at once;
- workspaces, members, roles, teams and private sections, and invitations by email or link;
- sign-in with built-in accounts (passwords, optional two-factor), plus Google, Microsoft or any
  OpenID Connect provider if you add them in Settings → Sign-in;
- sharing with guests and public links, comments, mentions, notifications, history, voting,
  templates, and `.boards` export and import;
- the agent connection (MCP and API tokens);
- AI features, if you give it a key.

Every workspace has every feature. A self-hosted server has none of the hosting business:

- no billing, plans, seats or Stripe;
- no usage metering, AI credits or cost accounting;
- no platform admin page, and no bug or abuse reports sent to one;
- no workspaces served on their own custom domains (letting people join by email domain still
  works).

Those are `MODE=platform` (docs/PLATFORM.md). A self-hosted server refuses to start if it is
given billing settings.

One container holds everything: the server, the web app, Postgres and, optionally, Caddy for
HTTPS. Its data lives in one Docker volume.

## 1. Check the host

Needs:

- Linux on x86-64 or ARM64;
- Docker Engine with Compose v2.24 or newer;
- at least 4 GB of RAM and 15 GB of free disk for the first build (the Rust and ClojureScript
  builds need it); running needs about 1 GB of RAM;
- git, and access to the repository.

```sh
docker --version
docker compose version     # v2.24.0 or newer
free -g; df -h /
```

Pass: Docker answers, Compose is v2.24 or newer, and there is enough memory and disk. If Docker
is missing, install it from docs.docker.com/engine/install for the host's distribution.

## 2. Decide how people reach it (stop and ask)

The agent needs two answers from its operator:

1. **The address.** Pick one:
   - **A domain with built-in HTTPS.** A DNS name (e.g. `boards.example.com`) points at this
     server, and ports 80 and 443 are free and open to the internet. Boards gets its own
     certificate. This is the simplest option.
   - **Behind a reverse proxy that is already there** (nginx, Traefik, Caddy). The proxy keeps
     HTTPS, and Boards listens on a local port.
   - **Plain HTTP on a private network or VPN** (e.g. `http://10.0.0.5:8080`). Use this only
     where it can't be reached from the internet.
2. **Email (optional).** An SMTP URL lets Boards send invitations, password resets and
   notifications. Without one, invitations are shared as links and nobody can reset a password
   by email.

Check for the domain option:

```sh
dig +short boards.example.com   # shows this server's public address
sudo ss -ltnp | grep -E ':(80|443)\b' || echo "80 and 443 are free"
```

## 3. Get the code

```sh
git clone https://github.com/staplehorsey/boards.git
cd boards
```

The repository may be private. If the clone asks for credentials, use a GitHub token with read
access to it, or an SSH deploy key.

## 4. Configure

```sh
cp .env.example .env
```

Edit `.env`. Every line in it reaches the server. For each choice:

**Built-in HTTPS:**

```sh
MODE=selfhost
DOMAIN=boards.example.com
PUBLIC_URL=https://boards.example.com
```

**Behind your own reverse proxy** (the proxy forwards to `127.0.0.1:8080`):

```sh
MODE=selfhost
PUBLIC_URL=https://boards.example.com
BOARDS_PORT=127.0.0.1:8080
# The proxy reaches the container from Docker's networks; trust it for visitors' addresses.
TRUSTED_PROXIES=172.16.0.0/12
```

The proxy must pass WebSocket upgrades: live editing runs on `/api/events.sub`. It also needs
to allow uploads of at least 64 MB, and up to 1 GB for workspace imports. For nginx:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 3600s;
    client_max_body_size 1g;
}
```

**Plain HTTP on a private network:**

```sh
MODE=selfhost
PUBLIC_URL=http://10.0.0.5:8080
```

**Optional settings, for any choice:**

```sh
# Email
SMTP_URL=smtps://user:password@smtp.example.com
SMTP_FROM=Boards <boards@example.com>

# AI ideas and the agent chat, with the server's key:
ANTHROPIC_API_KEY=sk-ant-...
# Lets people add their own AI keys; keep this value forever: keys saved under it can't be read
# with another one.
AI_KEYS_SECRET=          # openssl rand -base64 32

# Uploads in an S3-compatible bucket instead of the volume:
# S3_BUCKET=  S3_ACCESS_KEY_ID=  S3_SECRET_ACCESS_KEY=  S3_REGION=  S3_ENDPOINT=

# Page snapshots for links (runs a headless browser on strangers' pages; off by default):
# SNAPSHOTS=1
```

Rules:

- `PUBLIC_URL` must be exactly the address people type. Invitation and reset links use it.
- Leave `BILLING` and the `STRIPE_*` settings unset. A self-hosted server refuses them.
- Don't set `DATABASE_URL`. Without it, Postgres runs inside the container.

Check:

```sh
grep -E '^(MODE|PUBLIC_URL|DOMAIN|BOARDS_PORT)=' .env
```

## 5. Build and start

The image isn't published yet, so build it on the server. The first build takes about 15–40
minutes:

```sh
docker compose build
```

Then start it. With `DOMAIN`, include the file that publishes ports 80 and 443:

```sh
# Built-in HTTPS:
docker compose -f docker-compose.yml -f deploy/compose.domain.yml up -d
# Otherwise:
docker compose up -d
```

Check. Within about a minute the container is `healthy`:

```sh
docker compose ps
docker compose logs --tail 50 boards
```

The log ends with `boards-server listening ... mode="selfhost" billing=false auth="builtin"`.

If the build fails, read the first error in the output. The image has not been built end to end
in CI yet, so a first build on a new machine can turn up a real problem in the Dockerfile. Stop
and report the error with its step (`client`, `server` or the final stage); don't edit the
Dockerfile to get past it. Running out of memory during `cargo build` shows up as
`signal: 9, SIGKILL`; add swap or use a bigger machine.

## 6. Check it from outside

```sh
curl -fsS "$PUBLIC_URL/healthz"        # ok
curl -fsS "$PUBLIC_URL/app-config"     # ..."mode":"selfhost"... "billing":false ... "setup-needed":true
```

With `DOMAIN`, the first HTTPS request can take a few seconds while the certificate is issued.
If it fails, check that DNS points here and that 80 and 443 are reachable from the internet
(`docker compose logs boards | grep -i acme`).

## 7. Create the owner account (stop and ask)

While `setup-needed` is `true`, **the first person to open the site becomes its owner**, so do
this straight away. Either the operator opens `PUBLIC_URL` in a browser and fills in the form,
or the agent does it with credentials the operator gives it:

```sh
curl -fsS -X POST "$PUBLIC_URL/auth/setup" -H 'content-type: application/json' \
  -d '{"email":"owner@example.com","name":"Owner Name","password":"at-least-8-characters","workspace-name":"Our team"}'
curl -fsS "$PUBLIC_URL/app-config" | grep -o '"setup-needed":[a-z]*'   # "setup-needed":false
```

Never invent the owner's email or password. Ask for them, and give them only to the operator.

## 8. Hand over

Tell the operator:

- the address, and that they can sign in with the owner account;
- how to invite people: Settings → Members → Invite. With email set up, invitations are emailed;
  without it, copy the invitation link;
- optionally, Settings → Sign-in, to add Google, Microsoft or OIDC sign-in or to require
  two-factor sign-in;
- where backups go (next section), if you set them up.

## Day-to-day operations

**Logs:** `docker compose logs -f boards`

**Backups.** Back up the database and the uploads, daily is sensible:

```sh
mkdir -p backups
docker compose exec -T boards runuser -u postgres -- pg_dump -h /run/postgresql -U boards boards \
  | gzip > backups/boards-$(date +%F).sql.gz
docker compose cp boards:/data/assets backups/assets-$(date +%F)
```

Uploads in S3 are backed up by the bucket instead. To keep a `.boards` copy of a workspace as
well, use Settings → Export & import.

**Restoring.** Start the container (step 5), then replace its database with the backup and put
the uploads back:

```sh
docker compose exec -T boards runuser -u postgres -- psql -h /run/postgresql -U boards -d postgres \
  -c 'DROP DATABASE boards WITH (FORCE)' -c 'CREATE DATABASE boards'
gunzip -c backups/boards-DATE.sql.gz | docker compose exec -T boards runuser -u postgres -- psql -q -h /run/postgresql -U boards boards
docker compose cp backups/assets-DATE/. boards:/data/assets
docker compose restart boards
```

**Upgrading.** Database migrations run by themselves on start. Back up first:

```sh
git pull
docker compose build
docker compose up -d        # add -f deploy/compose.domain.yml with DOMAIN
docker compose logs --tail 20 boards
```

**Stopping:** `docker compose down`. This keeps the data in the `boards` volume.
`docker compose down -v` **deletes it**, so never run that unless the operator asks.

## Settings reference

`.env.example` lists every setting with a comment. For self-hosting:

| Setting | Default | What it does |
|---|---|---|
| `MODE` | `selfhost` | `selfhost` or `platform` (the hosting business: billing, usage, admin) |
| `PUBLIC_URL` | `http://localhost:8080` | The address people use; used in links |
| `DOMAIN` | — | Built-in HTTPS for this name (needs ports 80 and 443) |
| `BOARDS_PORT` | `8080` | The host port, or `127.0.0.1:8080` behind a proxy |
| `TRUSTED_PROXIES` | none | Proxies whose `X-Forwarded-For` counts (addresses or CIDRs) |
| `SMTP_URL`, `SMTP_FROM` | off | Email for invitations, resets and notifications |
| `ANTHROPIC_API_KEY`, `AI_MODELS` | off | The server's AI key and model choice |
| `AI_KEYS_SECRET` | — | Lets people bring their own AI keys (32 bytes, base64 or hex) |
| `S3_*` | volume | Uploads in an S3-compatible bucket |
| `ITEM_LOG_RETENTION_DAYS` | `90` | How long change history is kept (`0` keeps all of it) |
| `BUILTIN_TEMPLATES` | on | `off` hides the starter templates |
| `SNAPSHOTS` | off | `1` turns on link page snapshots (headless Chromium) |
| `DATABASE_URL` | inside | An external Postgres instead of the one in the container |

docs/SERVER.md describes every setting and how the server works.

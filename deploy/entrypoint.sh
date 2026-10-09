#!/bin/bash
# The Boards container (docs/EDITIONS.md): Personal and Team in one container.
#
#   docker run -d -p 8080:8080 -v boards:/data ghcr.io/staplehorsey/boards
#
# - Without DATABASE_URL, Postgres runs inside the container, its data in
#   /data/postgres (reachable only through a socket inside the container).
# - Uploads go to /data/assets (STORAGE_DIR).
# - With DOMAIN=boards.example.com (and ports 80 and 443 published), Caddy
#   inside the container gets a certificate for it and serves Boards over
#   HTTPS; PUBLIC_URL defaults to https://$DOMAIN.
# - Without ZITADEL_ISSUER, sign-in uses the built-in accounts: the first
#   visit asks for the owner account.
set -euo pipefail

DATA_DIR="${DATA_DIR:-/data}"
mkdir -p "$DATA_DIR"
export STORAGE_DIR="${STORAGE_DIR:-$DATA_DIR/assets}"
pg_bin=""
caddy_pid=""

log() { echo "boards: $*" >&2; }

stop_postgres() {
  if [ -n "$pg_bin" ]; then
    runuser -u postgres -- "$pg_bin/pg_ctl" -D "$DATA_DIR/postgres" -m fast -w stop >/dev/null 2>&1 || true
  fi
}

if [ -z "${DATABASE_URL:-}" ]; then
  pg_bin="$(ls -d /usr/lib/postgresql/*/bin | sort -V | tail -n 1)"
  pgdata="$DATA_DIR/postgres"
  mkdir -p "$pgdata" /run/postgresql
  chown postgres:postgres "$pgdata" /run/postgresql
  chmod 700 "$pgdata"
  if [ ! -s "$pgdata/PG_VERSION" ]; then
    log "creating the database in $pgdata"
    runuser -u postgres -- "$pg_bin/initdb" -D "$pgdata" -U boards --auth=trust --encoding=UTF8 --locale=C.UTF-8 >/dev/null
  fi
  # A crash may leave a stale pid file behind.
  if [ -f "$pgdata/postmaster.pid" ] && ! runuser -u postgres -- "$pg_bin/pg_ctl" -D "$pgdata" status >/dev/null 2>&1; then
    rm -f "$pgdata/postmaster.pid"
  fi
  touch "$DATA_DIR/postgres.log"
  chown postgres:postgres "$DATA_DIR/postgres.log"
  runuser -u postgres -- "$pg_bin/pg_ctl" -D "$pgdata" -w -t 60 -l "$DATA_DIR/postgres.log" \
    -o "-c listen_addresses='' -c unix_socket_directories=/run/postgresql" start >/dev/null
  if ! runuser -u postgres -- "$pg_bin/psql" -h /run/postgresql -U boards -d postgres -tAc \
       "SELECT 1 FROM pg_database WHERE datname = 'boards'" | grep -q 1; then
    runuser -u postgres -- "$pg_bin/createdb" -h /run/postgresql -U boards boards
  fi
  export DATABASE_URL="postgres://boards@localhost/boards?host=/run/postgresql"
  trap stop_postgres EXIT
fi

if [ -n "${DOMAIN:-}" ]; then
  export PUBLIC_URL="${PUBLIC_URL:-https://$DOMAIN}"
  # The bundled Caddy, on this host, says who each client is.
  export TRUSTED_PROXIES="${TRUSTED_PROXIES:-127.0.0.1,::1}"
  export XDG_DATA_HOME="$DATA_DIR/caddy" XDG_CONFIG_HOME="$DATA_DIR/caddy"
  caddy reverse-proxy --from "$DOMAIN" --to "127.0.0.1:${BIND##*:}" &
  caddy_pid=$!
fi

"$@" &
server=$!
stopping=0
trap 'stopping=1; kill -TERM "$server" 2>/dev/null || true' TERM INT
status=0
wait "$server" || status=$?
# `docker stop` interrupts that wait: wait for the server to finish.
if [ "$stopping" = 1 ]; then
  status=0
  wait "$server" || status=$?
fi
if [ -n "$caddy_pid" ]; then
  kill -TERM "$caddy_pid" 2>/dev/null || true
  wait "$caddy_pid" 2>/dev/null || true
fi
exit "$status"

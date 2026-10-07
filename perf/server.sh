#!/usr/bin/env bash
# Runs the release server for the load tests: port 8190 (PORT), database
# lane_q (PERF_DB), built-in accounts (no Zitadel), DEV_AUTH=1 for
# /auth/dev-login, billing off. Its pid goes to perf/.cache/server.pid.
#
#   perf/server.sh            # builds (cargo build --release) and runs
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
port="${PORT:-8190}"
db="${PERF_DB:-lane_q}"
docker exec boards-db-1 psql -U boards -tc "SELECT 1 FROM pg_database WHERE datname = '$db'" | grep -q 1 \
  || docker exec boards-db-1 psql -U boards -c "CREATE DATABASE $db" || true
(cd "$root/server" && cargo build --release -q)
mkdir -p "$root/perf/.cache"
export DATABASE_URL="postgres://boards:devpassword@127.0.0.1:5434/$db"
export BIND="127.0.0.1:$port" PUBLIC_URL="http://127.0.0.1:$port" DEV_AUTH=1 BILLING=off AUTH=builtin
export RUST_LOG="${RUST_LOG:-warn}"
unset ZITADEL_ISSUER CLIENT_DIR
"$root/server/target/release/boards-server" &
echo $! > "$root/perf/.cache/server.pid"
wait

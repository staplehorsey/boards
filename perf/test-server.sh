#!/usr/bin/env bash
# The server the realtime browser suites (tests/server/*.mjs) run against for
# this lane: the release build, port 8191, database lane_q_t, serving this
# checkout's client build (target/next).
#
#   perf/test-server.sh & BOARDS_URL=http://localhost:8191 node tests/server/collab.mjs
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
port="${PORT:-8191}"
db="${TEST_DB:-lane_q_t}"
docker exec boards-db-1 psql -U boards -tc "SELECT 1 FROM pg_database WHERE datname = '$db'" | grep -q 1 \
  || docker exec boards-db-1 psql -U boards -c "CREATE DATABASE $db" || true
client="$(node "$root/scripts/client-dir.mjs")"
export DATABASE_URL="postgres://boards:devpassword@127.0.0.1:5434/$db"
export BIND="127.0.0.1:$port" PUBLIC_URL="http://localhost:$port" CLIENT_DIR="$client" DEV_AUTH=1 BILLING="${BILLING:-off}"
export RUST_LOG="${RUST_LOG:-warn}"
"${BIN:-$root/server/target/release/boards-server}" &
echo $! > "$root/perf/.cache/test-server.pid"
wait

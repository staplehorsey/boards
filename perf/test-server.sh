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
bin="${BIN:-$root/server/target/release/boards-server}"
if [ -n "${CLUSTER:-}" ]; then
  # CLUSTER=N: N processes sharing live updates (HUB_BUS=postgres) on the
  # next ports, behind perf/proxy.mjs on $port.
  export HUB_BUS=postgres
  : > "$root/perf/.cache/test-server.pid"
  backends=()
  for i in $(seq 1 "$CLUSTER"); do
    p=$((port + i))
    BIND="127.0.0.1:$p" "$bin" > "$root/perf/.cache/test-server-$i.log" 2>&1 &
    echo $! >> "$root/perf/.cache/test-server.pid"
    backends+=("127.0.0.1:$p")
    for t in $(seq 1 120); do curl -sf "http://127.0.0.1:$p/healthz" >/dev/null && break; sleep 0.5; done
  done
  node "$root/perf/proxy.mjs" "$port" "${backends[@]}" &
  echo $! >> "$root/perf/.cache/test-server.pid"
  wait
fi
"$bin" &
echo $! > "$root/perf/.cache/test-server.pid"
wait

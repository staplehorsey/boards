#!/usr/bin/env bash
# The multi-process mode: N server processes (default 3) on ports 8201…,
# sharing the database and each other's live updates (HUB_BUS=postgres, see
# server/src/bus.rs), with perf/proxy.mjs in front on :8200 (round robin).
# Their pids go to perf/.cache/cluster.pids (the proxy's last), for
# load.mjs (--pids) and for stopping them:
#
#   perf/cluster.sh [N]              # start (stops a previous cluster first); STORAGE=s3 for uploads in MinIO
#   perf/cluster.sh stop
#   node perf/load.mjs --base http://127.0.0.1:8200 --pids perf/.cache/cluster.pids …
#   node perf/load.mjs --bases http://127.0.0.1:8201,http://127.0.0.1:8202,… (clients spread without the proxy)
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
pids="$root/perf/.cache/cluster.pids"
mkdir -p "$root/perf/.cache"
if [ -f "$pids" ]; then
  kill $(cat "$pids") 2>/dev/null || true
  rm -f "$pids"
  sleep 1
fi
[ "${1:-}" = "stop" ] && exit 0
n="${1:-3}"
db="${PERF_DB:-lane_q}"
bin="${BIN:-$root/server/target/release/boards-server}"
export DATABASE_URL="postgres://boards:devpassword@127.0.0.1:5434/$db"
export DEV_AUTH=1 BILLING=off AUTH=builtin HUB_BUS=postgres RUST_LOG="${RUST_LOG:-warn}"
# The processes share the database's connections (100 here, with other users).
export DATABASE_POOL_SIZE="${DATABASE_POOL_SIZE:-10}"
unset ZITADEL_ISSUER CLIENT_DIR
# STORAGE=s3: uploads in the bucket of a MinIO on :9000 (deploy/docker-compose.dev.yml), shared by the processes.
if [ "${STORAGE:-}" = "s3" ]; then
  export S3_ENDPOINT=http://localhost:9000 S3_BUCKET=boards S3_ACCESS_KEY_ID=boardsdev S3_SECRET_ACCESS_KEY=devpassword S3_CREATE_BUCKET=1
fi
backends=()
for i in $(seq 1 "$n"); do
  port=$((8200 + i))
  BIND="127.0.0.1:$port" PUBLIC_URL="http://127.0.0.1:8200" nohup "$bin" > "$root/perf/.cache/cluster-$i.log" 2>&1 &
  echo $! >> "$pids"
  backends+=("127.0.0.1:$port")
  # (One at a time: the first runs the migrations.)
  for t in $(seq 1 120); do curl -sf "http://127.0.0.1:$port/healthz" >/dev/null && break; sleep 0.5; done
  curl -sf "http://127.0.0.1:$port/healthz" >/dev/null || { echo "process $i didn't start: perf/.cache/cluster-$i.log" >&2; exit 1; }
done
nohup node "$root/perf/proxy.mjs" 8200 "${backends[@]}" > "$root/perf/.cache/cluster-proxy.log" 2>&1 &
echo $! >> "$pids"
sleep 0.5
curl -sf http://127.0.0.1:8200/healthz >/dev/null && echo "cluster: $n processes behind :8200"

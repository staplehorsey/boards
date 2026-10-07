#!/usr/bin/env bash
# Restarts the load-test server (perf/server.sh) on the freshly built binary,
# or on BIN if given (e.g. perf/.cache/boards-server-baseline).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
pidf="$root/perf/.cache/server.pid"
[ -f "$pidf" ] && kill "$(cat "$pidf")" 2>/dev/null || true
rm -f "$pidf"
sleep 1
if [ -n "${BIN:-}" ]; then
  export DATABASE_URL="postgres://boards:devpassword@127.0.0.1:5434/${PERF_DB:-lane_q}"
  export BIND="127.0.0.1:${PORT:-8190}" PUBLIC_URL="http://127.0.0.1:${PORT:-8190}" DEV_AUTH=1 BILLING=off AUTH=builtin RUST_LOG=warn
  unset ZITADEL_ISSUER CLIENT_DIR
  if [ "${STORAGE:-}" = "s3" ]; then
    export S3_ENDPOINT=http://localhost:9000 S3_BUCKET=boards S3_ACCESS_KEY_ID=boardsdev S3_SECRET_ACCESS_KEY=devpassword S3_CREATE_BUCKET=1
  fi
  nohup "$BIN" > "$root/perf/.cache/server.log" 2>&1 &
  echo $! > "$pidf"
else
  nohup "$root/perf/server.sh" > "$root/perf/.cache/server.log" 2>&1 &
fi
# (Healthy, and ours: another process on the port would answer too.)
for i in $(seq 1 60); do
  [ -f "$pidf" ] || { sleep 1; continue; }   # (perf/server.sh writes it once built)
  kill -0 "$(cat "$pidf")" 2>/dev/null || { echo "server exited" >&2; tail -5 "$root/perf/.cache/server.log" >&2; exit 1; }
  curl -sf "http://127.0.0.1:${PORT:-8190}/healthz" >/dev/null && sleep 1 && kill -0 "$(cat "$pidf")" 2>/dev/null && exit 0
  sleep 1
done
echo "server did not start" >&2; cat "$root/perf/.cache/server.log" >&2; exit 1

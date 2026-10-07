#!/usr/bin/env bash
# First loads while a board is busy (perf/loads-bench.mjs) against several
# server binaries, interleaved, REPS times:
#   perf/campaign-loads.sh "<name>=<binary> …" [loads-bench options]
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
bins="$1"; shift
for rep in $(seq 1 "${REPS:-2}"); do
  for nb in $bins; do
    name="${nb%%=*}"; bin="${nb#*=}"
    BIN="$bin" "$root/perf/restart.sh" || exit 1
    timeout 900 node "$root/perf/loads-bench.mjs" --label "$name" "$@"
  done
done
[ -f "$root/perf/.cache/server.pid" ] && kill "$(cat "$root/perf/.cache/server.pid")" 2>/dev/null
echo "campaign done"

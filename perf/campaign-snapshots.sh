#!/usr/bin/env bash
# First loads inline against first loads as snapshot URLs (the server serving
# them itself, no CDN), on one server, interleaved, REPS times.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
BIN="${BIN:-$root/server/target/release/boards-server}" "$root/perf/restart.sh" || exit 1
for rep in $(seq 1 "${REPS:-2}"); do
  for s in "$@"; do
    read -r e v <<<"$s"
    for mode in 0 1; do
      label=$([ "$mode" = 1 ] && echo snapshot || echo inline)
      echo "=== $label e$e v$v rep $rep"
      timeout 1800 node "$root/perf/load.mjs" --editors "$e" --viewers "$v" --snapshots "$mode" --label "$label-e$e-v$v" ${OPTS:-} 2>&1 | grep -E '^\[.*(connected|wrote)'
    done
  done
done
echo "campaign done"

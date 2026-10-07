#!/usr/bin/env bash
# Runs a list of scenarios against the running load-test server:
#   perf/ramp.sh <label-prefix> "E V" ["E V" …]   (extra load.mjs options in OPTS)
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
prefix="$1"; shift
for s in "$@"; do
  read -r e v <<<"$s"
  echo "=== $prefix e$e v$v"
  timeout 1800 node "$root/perf/load.mjs" --editors "$e" --viewers "$v" --label "$prefix-e$e-v$v" ${OPTS:-} 2>&1 | grep -v '^ \|^{\|^}'
done
echo "ramp done"

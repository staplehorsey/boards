#!/usr/bin/env bash
# Runs the same scenarios against several server binaries, REPS times each,
# interleaved (so the machine's other load falls on all of them alike):
#   perf/compare.sh "<name>=<binary> …" "E V" ["E V" …]
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
bins="$1"; shift
for rep in $(seq 1 "${REPS:-2}"); do
  for s in "$@"; do
    read -r e v <<<"$s"
    for nb in $bins; do
      name="${nb%%=*}"; bin="${nb#*=}"
      BIN="$bin" "$root/perf/restart.sh" || exit 1
      echo "=== $name e$e v$v rep $rep"
      timeout 1800 node "$root/perf/load.mjs" --editors "$e" --viewers "$v" --label "$name-e$e-v$v" ${OPTS:-} 2>&1 | grep -E '^\[.*(connected|wrote)'
    done
  done
done
"$root/perf/restart.sh"
echo "compare done"

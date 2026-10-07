#!/usr/bin/env bash
# Runs the same scenarios against several server binaries, REPS times each,
# interleaved (so the machine's other load falls on all of them alike):
#   perf/compare.sh "<name>=<binary>[:<database>] …" "E V" ["E V" …]
# (A binary from before a migration it doesn't know needs a database of its own.)
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
bins="$1"; shift
for rep in $(seq 1 "${REPS:-2}"); do
  for s in "$@"; do
    read -r e v <<<"$s"
    for nb in $bins; do
      name="${nb%%=*}"; spec="${nb#*=}"; bin="${spec%%:*}"; db="lane_q"
      [ "$spec" != "$bin" ] && db="${spec#*:}"
      docker exec boards-db-1 psql -U boards -tc "SELECT 1 FROM pg_database WHERE datname = '$db'" | grep -q 1 \
        || docker exec boards-db-1 psql -U boards -c "CREATE DATABASE $db" >/dev/null || true
      PERF_DB="$db" BIN="$bin" "$root/perf/restart.sh" || exit 1
      echo "=== $name e$e v$v rep $rep ($db)"
      timeout 1800 node "$root/perf/load.mjs" --db "$db" --editors "$e" --viewers "$v" --label "$name-e$e-v$v" ${OPTS:-} 2>&1 | grep -E '^\[.*(connected|wrote)'
    done
  done
done
"$root/perf/restart.sh"
echo "compare done"

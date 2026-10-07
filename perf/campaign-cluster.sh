#!/usr/bin/env bash
# One server process against three sharing live updates (perf/cluster.sh),
# interleaved, REPS times: the runs behind perf/README.md's multi-process
# table. Clients are spread over the three processes directly (as a load
# balancer would); one run goes through perf/proxy.mjs to show it works.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
c="$root/perf/.cache"
B="http://127.0.0.1:8201,http://127.0.0.1:8202,http://127.0.0.1:8203"
for rep in $(seq 1 "${REPS:-2}"); do
  for s in "$@"; do
    read -r e v <<<"$s"
    "$root/perf/cluster.sh" stop
    BIN="${BIN:-$root/server/target/release/boards-server}" "$root/perf/restart.sh" || exit 1
    echo "=== single e$e v$v rep $rep"
    timeout 1800 node "$root/perf/load.mjs" --editors "$e" --viewers "$v" --label "single-e$e-v$v" ${OPTS:-} 2>&1 | grep -E '^\[.*(connected|wrote)'
    kill "$(cat "$c/server.pid")" 2>/dev/null; sleep 1
    BIN="${BIN:-$root/server/target/release/boards-server}" "$root/perf/cluster.sh" 3 || exit 1
    echo "=== cluster3 e$e v$v rep $rep"
    timeout 1800 node "$root/perf/load.mjs" --bases "$B" --pids "$c/cluster.pids" --editors "$e" --viewers "$v" --label "cluster3-e$e-v$v" ${OPTS:-} 2>&1 | grep -E '^\[.*(connected|wrote)'
  done
done
"$root/perf/cluster.sh" stop
echo "campaign done"

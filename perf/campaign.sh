#!/usr/bin/env bash
# The runs behind perf/README.md's tables: the baseline and the final server,
# interleaved, at each scale (and the last fix on its own). Binaries in
# perf/.cache: boards-server-baseline (before this work), bin-fixE (fixes
# A–E), bin-final (all of them). The older ones run on a database of their
# own (lane_q_pre): main's newer migrations are applied on lane_q.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
c="$root/perf/.cache"
BASE="base2=$c/boards-server-baseline:lane_q_pre"
E="fixE=$c/bin-fixE:lane_q_pre"
FINAL="final=$c/bin-final"
REPS=2 "$root/perf/compare.sh" "$E $FINAL" "50 2000" "50 5000"
REPS=2 "$root/perf/compare.sh" "$BASE $FINAL" "1 10" "10 10" "50 10" "100 10" "10 500" "50 500"
REPS=1 "$root/perf/compare.sh" "$BASE $FINAL" "10 2000" "50 2000"
REPS=1 "$root/perf/compare.sh" "$FINAL" "10 5000"
OPTS="--mode member" REPS=1 "$root/perf/compare.sh" "base2m=$c/boards-server-baseline:lane_q_pre finalm=$c/bin-final" "10 500" "10 2000"
echo "campaign done"

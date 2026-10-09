#!/usr/bin/env bash
# The realtime server suites, against perf/test-server.sh (BOARDS_URL, default :8191).
#   perf/gates.sh                  # all of them;  SUITES="collab access" perf/gates.sh
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
export BOARDS_URL="${BOARDS_URL:-http://localhost:8191}"
mkdir -p "$root/target/server-tests" "$root/perf/.cache"
fail=0
for t in ${SUITES:-collab remote-moves remote-edit-in-editor viewers-ui history-flows sharing access first-loads board-rooms group-commit tables-sync no-undelete}; do
  if (cd "$root" && timeout 600 node "tests/server/$t.mjs") > "$root/perf/.cache/gate-$t.log" 2>&1; then
    echo "ok   $t"
  else
    cp "$root/perf/.cache/gate-$t.log" "$root/perf/.cache/gate-$t.failed-$(date +%s).log"
    echo "FAIL $t"; grep -E "FAILED|✓" "$root/perf/.cache/gate-$t.log"; fail=1
  fi
done
exit $fail

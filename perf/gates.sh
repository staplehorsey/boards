#!/usr/bin/env bash
# The realtime server suites, against perf/test-server.sh (BOARDS_URL, default :8191).
#   perf/gates.sh                  # all of them;  SUITES="collab access" perf/gates.sh
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
export BOARDS_URL="${BOARDS_URL:-http://localhost:8191}"
mkdir -p "$root/target/server-tests" "$root/perf/.cache"
fail=0
for t in ${SUITES:-collab remote-moves remote-edit-in-editor viewers-ui history-flows sharing access}; do
  if (cd "$root" && timeout 600 node "tests/server/$t.mjs") > "$root/perf/.cache/gate-$t.log" 2>&1; then
    echo "ok   $t"
  else
    echo "FAIL $t"; tail -15 "$root/perf/.cache/gate-$t.log"; fail=1
  fi
done
exit $fail

#!/bin/sh
# Chromium at a higher scheduling priority, for measurements on a shared,
# busy machine: CHROME_PATH=parity/perf/chrome-nice.sh (needs root; PERF_NICE, -10).
exec nice -n "${PERF_NICE:--10}" "${PERF_CHROME:-/opt/pw-browsers/chromium}" "$@"

#!/bin/sh
# Repairs sort keys stored as keywords in the database at DATABASE_URL. See README.md.
set -eu
: "${DATABASE_URL:?set DATABASE_URL to the server's database}"
dir=$(cd "$(dirname "$0")" && pwd)
fixed=$(mktemp)
trap 'rm -f "$fixed"' EXIT
psql "$DATABASE_URL" -AtX -v ON_ERROR_STOP=1 -f "$dir/select.sql" \
  | cargo run -q --release --manifest-path "$dir/Cargo.toml" > "$fixed"
if [ "${DRY_RUN:-}" = 1 ]; then
  cat "$fixed"
  exit 0
fi
[ -s "$fixed" ] || { echo "nothing to repair"; exit 0; }
psql "$DATABASE_URL" -X -q -f "$dir/apply.sql" < "$fixed"
echo "repaired"

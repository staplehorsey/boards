#!/usr/bin/env bash
# Runs the Boards server against the development stack (docs/SERVER.md,
# "Development"), serving the built client (scripts/client-dir.mjs).
#
#   scripts/dev-server.sh            # http://localhost:8099
#
# Environment overrides: PORT, DATABASE_URL, PAT_FILE (the service token
# copied from the Zitadel container), DEV_AUTH (1 by default: enables
# /auth/dev-login and the x-dev-user header, for tests).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
port="${PORT:-8099}"
pat="${PAT_FILE:-$root/target/pat.txt}"
if [ ! -f "$pat" ]; then
  mkdir -p "$(dirname "$pat")"
  docker cp boards-zitadel-1:/zitadel-secrets/pat.txt "$pat"
fi
client="$(node "$root/scripts/client-dir.mjs")"
cd "$root/server"
export DATABASE_URL="${DATABASE_URL:-postgres://boards:devpassword@127.0.0.1:5434/boards}"
export ZITADEL_ISSUER="${ZITADEL_ISSUER:-http://localhost:8081}"
export ZITADEL_SERVICE_TOKEN_FILE="$pat"
export PUBLIC_URL="${PUBLIC_URL:-http://localhost:$port}"
export BIND="127.0.0.1:$port"
export CLIENT_DIR="$client"
export DEV_AUTH="${DEV_AUTH:-1}"
# A development server gates nothing by plan unless asked (BILLING=on, for
# tests/server/plans.mjs and billing.mjs): the server itself turns billing on
# whenever Stripe keys are in the environment.
export BILLING="${BILLING:-off}"
exec cargo run -q

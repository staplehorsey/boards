#!/bin/bash
# Prepares a Claude Code on the web session: npm deps, the reference build used
# by the parity harness, and the shadow-cljs Maven dependencies.
set -euo pipefail

if [ "${CLAUDE_CODE_REMOTE:-}" != "true" ]; then
  exit 0
fi

cd "$CLAUDE_PROJECT_DIR"

# repo1.maven.org rate-limits (HTTP 429) the cloud environment, and the Maven
# resolver then caches the error body as a checksum or hangs. Resolve Maven
# Central through Google's mirror instead (user-level config, not the project's).
mkdir -p "$HOME/.shadow-cljs"
cat > "$HOME/.shadow-cljs/config.edn" <<'EDN'
{:maven {:repositories {"central" {:url "https://maven-central.storage-download.googleapis.com/maven2/"}}}}
EDN

npm install --no-audit --no-fund

# The parity harness compares against the reference build in dist/.
npm run build:reference >/dev/null

# Drops partial downloads and error pages cached in place of artifacts.
clean_m2() {
  [ -d "$HOME/.m2" ] || return 0
  find "$HOME/.m2" \( -name '*.part' -o -name '*.lastUpdated' \) -delete
  grep -rlE --include='*.sha1' --include='*.pom' --include='*.jar' 'Your request|Too Many Requests' "$HOME/.m2" 2>/dev/null \
    | xargs -r rm -f
}

# Downloads the shadow-cljs dependencies and compiles once, so the session
# starts with a warm build cache. Retries transient network failures.
for attempt in 1 2 3; do
  clean_m2
  if timeout 900 npx shadow-cljs compile app; then
    exit 0
  fi
  echo "shadow-cljs compile failed (attempt $attempt), retrying" >&2
  sleep 10
done
echo "shadow-cljs dependencies could not be fetched; see the output above" >&2
exit 1

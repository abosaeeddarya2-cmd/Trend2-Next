#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORKER_DIR="$ROOT/apps/worker"
WRANGLER="${WRANGLER_BIN:-wrangler}"

fail() { echo "ERROR: $*" >&2; exit 1; }
info() { echo "==> $*"; }

command -v "$WRANGLER" >/dev/null 2>&1 || fail "Wrangler not found. Install Node.js 22+ and run: npm install --global wrangler"
command -v node >/dev/null 2>&1 || fail "Node.js 22+ is required."
node -e 'const [major]=process.versions.node.split(".").map(Number); if(major<22) process.exit(1)' || fail "Node.js 22 or newer is required."

grep -q 'REPLACE_WITH_STAGING_D1_ID' "$WORKER_DIR/wrangler.toml" && fail "Set the real D1 database_id in apps/worker/wrangler.toml first."
grep -Eq 'database_id = "[0-9a-fA-F-]{20,}"' "$WORKER_DIR/wrangler.toml" || fail "wrangler.toml does not contain a valid-looking D1 database ID."

cd "$WORKER_DIR"

info "Checking Cloudflare authentication"
"$WRANGLER" whoami >/dev/null 2>&1 || fail "Not logged in. Run: wrangler login"

info "Applying the Trend2 Next D1 migration to the dedicated database"
"$WRANGLER" d1 execute trend2-next-staging --remote --file=migrations/0001_initial.sql

info "Uploading required Worker secrets. Wrangler prompts securely for each value."
for secret in TELEGRAM_BOT_TOKEN TELEGRAM_WEBHOOK_SECRET OWNER_TELEGRAM_IDS MINI_APP_URL; do
  echo
  echo "Enter value for $secret when Wrangler prompts."
  "$WRANGLER" secret put "$secret"
done

info "Deploying the control-plane Worker and Telegram Mini App assets"
"$WRANGLER" deploy

info "Deployment command completed. Verify /health and /telegram/webhook before using the app."

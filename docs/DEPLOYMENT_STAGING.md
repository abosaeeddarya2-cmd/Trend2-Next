# Staging deployment — Trend2 Next

This runbook deploys the control plane only. It does **not** deploy a store scanner. The API deliberately reports `scannerConfigured: false` and refuses scan commands until a reviewed runner is implemented and bound.

## Prerequisites

- A new Cloudflare account/project controlled by the owner.
- Node.js 22+, npm, and Wrangler (`npm install --global wrangler`).
- A Telegram bot created through BotFather.
- The Telegram numeric owner ID (not username).
- A public HTTPS domain for the Worker / Mini App.

Do not use the old Trendyol Hunter Worker's D1 database, KV, secrets, or production bindings.

## 1. Create a dedicated staging D1 database

From the repository root:

```bash
cd apps/worker
wrangler login
wrangler d1 create trend2-next-staging
```

Copy the returned database ID into `apps/worker/wrangler.toml` at `[[d1_databases]].database_id`. Keep the database name `trend2-next-staging`. Create the delivery queue configured in `wrangler.toml` before deployment:

```bash
wrangler queues create trend2-next-telegram-delivery
```

Inspect the migration before applying it:

```bash
wrangler d1 execute trend2-next-staging --file=migrations/0001_initial.sql --remote
```

This command is destructive only if you alter the migration; the supplied initial migration creates tables and indexes. Never apply it to the old project's database.

## 2. Configure Worker secrets and variables

```bash
wrangler secret put TELEGRAM_BOT_TOKEN
wrangler secret put TELEGRAM_WEBHOOK_SECRET
wrangler secret put OWNER_TELEGRAM_IDS
wrangler secret put MINI_APP_URL
```

`OWNER_TELEGRAM_IDS` is a comma-separated list of numeric Telegram IDs. `MINI_APP_URL` must be a deployed HTTPS URL served by this Worker. Secrets must not be committed or embedded in Android assets.

Deploy the control plane:

```bash
wrangler deploy
```

Verify `/health`. Expected result: `status=ok`, `databaseConfigured=true`, `scannerConfigured=false`.

## 3. Configure Telegram webhook

Use a random secret made of URL-safe characters (for example `openssl rand -hex 32`) and enter the exact same value as `TELEGRAM_WEBHOOK_SECRET` in the Worker secret store. Set the webhook using the Telegram Bot API from a secure shell; do not save the bot token in shell history:

```bash
curl -X POST "https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}/setWebhook" \
  -d "url=${WORKER_URL}/telegram/webhook" \
  -d "secret_token=${TELEGRAM_WEBHOOK_SECRET}" \
  -d 'allowed_updates=["message","edited_message"]'
```

The webhook accepts only the configured secret and owner allowlist. The bot supports `/start`, `/help`, `/menu`, `/status`, and `/pair` in this foundation. Telegram send outcomes that cannot be confirmed are stored as `uncertain`; webhook updates are deduplicated by `update_id`.

Configure the Mini App URL through BotFather (Menu Button / Web App) and make sure it exactly matches `MINI_APP_URL`.

## 4. Pair Android

1. Open the Bot in a private chat and send `/pair`.
2. Copy the one-time code (five-minute expiry).
3. Install the APK built from the new project, enter the Worker HTTPS URL and code.
4. The Android app stores only a hashed-token counterpart on the server; the raw device token is encrypted in Android Keystore.
5. Confirm that custom store profiles and settings load from the Worker.
6. Use the native “تحديث قائمة المتاجر والإعدادات” control after adding or archiving a store in Telegram Mini App.
7. Revoke the device from the Mini App to invalidate its server session.

## 5. Add or remove a store profile

In the Mini App, add a store ID, name, and HTTPS origins. It is created as `BROWSE_ONLY`, disabled, with its own versioned schema/settings. It can be archived and restored. Archive preserves historical records and never re-enables scanning.

Changing a store profile or its settings is server-driven and does not require a new APK. The native app refreshes the registry after pairing. A new executable adapter still requires a reviewed adapter release; a profile alone is not a scraper.

## 6. Production gate

Do not connect a scan queue until each store has:

- a permitted and documented data source for each route;
- route allowlist and policy review;
- parser fixtures for numeric formats, seller, variant, condition, and price basis;
- parser degradation / rate-limit circuit breaker;
- end-to-end evidence from a permitted test page;
- resource budget and rollback procedure;
- delivery/outbox and uncertain-reconciliation tests.

The current source does not implement these store adapters or a live delivery worker. A successful Worker deployment proves only that the control plane is online.

## 7. Android application updates

The app includes a user-confirmed update checker that uses the Worker endpoint `/app-updates/android/stable`. It validates package identity, increasing version code, HTTPS APK URL and SHA-256 before opening Android's package installer. See `docs/ANDROID_UPDATES.md` for the complete release contract.

After publishing a signed release through `.github/workflows/android-release.yml`, configure the `ANDROID_UPDATE_*` Worker variables with that release's APK URL and exact SHA-256. Keep the same release keystore for every release. The app's package name is fixed as `com.trend2.app`; changing it creates a different Android app and will not upgrade the installed one.

# Trend2 Next

A clean-room rebuild of Trend2: Android native browser shell, native floating controls, a shared multi-store domain core, a Cloudflare Worker API, and a Telegram Mini App. The legacy project is a behavioral reference only; no legacy runtime or database is used.

## Current delivery status

The source tree, Cloudflare server package and an Android **debug APK** have been built through GitHub Actions. The latest CI run passed the source/contract test suite, built the Android debug APK, verified package identity and debug APK signature, generated SHA-256, and created source/server ZIP artifacts.

This is **not yet a production price-monitoring release**. There are no production retailer scanner adapters, no approved/live price sources, no Cloudflare deployment, no live Telegram webhook and no physical-device test. The debug APK is for testing; it is not a persistent-key signed production release.

## Seven-section control center

The Android overlay and Telegram Mini App are being aligned around the same seven sections: Control, Links, Offers, Monitoring, More, Backup and Stores. Both clients use the shared Worker APIs for per-store links, saved listings, D1 monitoring counters, owner-scoped event history and encrypted backup export/restore. See [docs/CONTROL_CENTER_PARITY.md](docs/CONTROL_CENTER_PARITY.md) for the contract and limitations.

The current UI does not imply an operational scanner: retailer adapters, approved source routes, a scan runner/queue and a production image worker are still not implemented. Scan controls remain closed. "Keep screen on" only applies while the Android activity is visible; it is not a 24/7 background guarantee.

## Dynamic store administration

The Android shell and Mini App read store definitions and setting fields from a versioned registry/schema. Every store gets an independent settings profile and can be configured, disabled, or archived without rebuilding the Android shell. A new store can be added as a `BROWSE_ONLY` profile from the Telegram Mini App. Android can refresh the registry without reinstalling.

Built-in retailer profiles: Trendyol, Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt Türkiye. All remain disabled and not `SCAN_READY`. Automatic scanning requires a dedicated adapter, documented and permitted data source/routes, parser fixtures, end-to-end tests and a measured resource/rollback plan.

## Downloads and build workflows

- Full clean source ZIP: produced by CI as artifact `trend2-next-source`.
- Cloudflare Worker server ZIP: produced by CI as artifact `trend2-next-server`.
- Android debug APK: produced by CI as artifact `trend2-next-debug-apk`.
- A signed Android release workflow is available at `.github/workflows/android-release.yml`; it requires the owner's persistent release keystore and GitHub Actions secrets.

See `docs/IMPLEMENTATION_STATUS.md`, `docs/TEST_RESULTS.md`, `docs/SERVER_DEPLOY_AR.md` and `docs/ANDROID_UPDATES.md`.

## Verification

Latest GitHub Actions CI:
- Node tests: **45/45 PASS**.
- Android static integration contracts: **28/28 PASS**.
- SQLite migration smoke test: PASS.
- Operations config/deployment script checks: PASS.
- Android Gradle debug APK build: PASS.
- Package ID / debug signature / SHA-256 / APK artifact: PASS.
- Source and server ZIP packaging: PASS.

These automated checks do not prove live Cloudflare D1 deployment, Telegram delivery, retailer scanning, physical Android touch/lifecycle behavior, battery/Doze operation, or 24/7 uptime.

## Server deployment

Read `docs/SERVER_DEPLOY_AR.md`. The server package deploys the control plane only to Cloudflare Workers + D1. The owner must create the dedicated D1 database and delivery Queue, set its database ID, authenticate Wrangler, and enter Telegram secrets. The Worker intentionally reports `scannerConfigured=false` until an approved scan runner exists.

## Local verification

Requirements: Node.js 22+ and Python 3.12+.

```bash
npm run verify
```

After installing Android SDK platform 35 and Gradle 8.9:

```bash
./tools/build_android.sh debug 0.1.0 1
```

## Non-negotiable safety gates

- No CAPTCHA/challenge/rate-limit bypass.
- No automatic scanning for a store unless the specific adapter and route have passed approval and tests.
- Unknown or conflicting price evidence never creates an alert.
- No product-image fetch before qualification and durable persistence.
- Telegram `uncertain` deliveries are not blindly resent.
- Android background execution is best-effort, not a 24/7 guarantee.

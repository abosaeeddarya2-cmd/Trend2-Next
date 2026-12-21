# Trend2 Next

## Canonical project

**Canonical repository and development branch:** `abosaeeddarya2-cmd/Trend2-Next` — `main`.  
**Consolidation merge:** PR [#7](https://github.com/abosaeeddarya2-cmd/Trend2-Next/pull/7), commit `22f652d8d4adde4eefa9203e3bcd634ee5978199`.  
**Verified CI:** [run 50863521075](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50863521075) — all three jobs passed.

The canonical `main` branch contains the visible-page scanner foundation, development #2 (saved-link retries/cycle safety), development #3 (Room offers/history/images/notifications/backup), and the selected legacy matched-image gate. The older `Trendyol-Hunter` `trend2` branch is a read-only migration reference until its unique data/runtime features are reconciled. Keep the old repository, Room database, APKs and backups; do not delete them yet. See [docs/PROJECT_CONSOLIDATION.md](docs/PROJECT_CONSOLIDATION.md).


A clean-room rebuild of Trend2: Android native browser shell, native floating controls, a shared multi-store domain core, a Cloudflare Worker API, and a Telegram Mini App. The legacy project is a behavioral reference only; no legacy runtime or database is used.

## Current delivery status

The source tree, Cloudflare server package and an Android **debug APK** have been built through GitHub Actions. The latest CI run passed the source/contract test suite, built the Android debug APK, verified package identity and debug APK signature, generated SHA-256, and created source/server ZIP artifacts.

This is **not yet a production price-monitoring release**. The current branch includes a **manual, visible-page Trendyol scanner** inside Android WebView. It deduplicates repeated product anchors, searches multiple card boundaries and price selectors, retries cards that load late, records extraction failures, preserves batches until acknowledgement, saves locally first, and submits bounded batches to the Worker when the store is enabled and the device is paired. Telegram can send start/pause/resume/stop commands to the paired foreground Android app and read per-device extraction diagnostics. The saved-link cursor now advances from the currently open search URL. At a confirmed page end, the Android foreground scanner can continue through saved links in once or continuous mode; continuous mode observes the configured interval between full cycles. This remains foreground-only, not a server scheduler. There is still no approved/live production source, Cloudflare deployment, live Telegram webhook, real-store end-to-end test, or physical-device test. The debug APK is for testing; it is not a persistent-key signed production release.

## Personal product library and Android home-screen widget

The Android Offers section contains owner-scoped active products, favorites and an archive. Product cards distinguish current price, previous confirmed price and reference/original price, show first discovery and last observation times, and expose the product's price history. Archiving removes an item from the active list without deleting listings, price observations or alert history; it also disables notifications until explicitly re-enabled.

Telegram repeat notices are cycle-based: after the first qualifying alert, the system waits for a confirmed rise (default 2%) and then a new qualifying confirmed fall (default 2% from the new peak). A repeated scan or retry cannot send the same product cycle twice. The Android home-screen widget shows up to three active, confirmed items from a bounded local snapshot. It refreshes when the app loads or the product list is refreshed; it is not a store scanner and does not provide background/24×7 monitoring.

## Seven-section control center

The Android overlay and Telegram Mini App are being aligned around the same seven sections: Control, Links, Offers, Monitoring, More, Backup and Stores. Both clients use the shared Worker APIs for per-store links, saved listings, D1 monitoring counters, owner-scoped event history and encrypted backup export/restore. See [docs/CONTROL_CENTER_PARITY.md](docs/CONTROL_CENTER_PARITY.md) for the contract and limitations. Diagnostic export, Trendyol scan counters, card-rejection analysis and 70–99% badge qualification are explained in [docs/TRENDYOL_SCAN_DIAGNOSTICS_AR.md](docs/TRENDYOL_SCAN_DIAGNOSTICS_AR.md).

The Android visible-page scanner is deliberately separate from a server-side scan runner. The server health field scannerConfigured=false means that no cloud or scheduled runner is configured; it does not mean the Android scanner is absent. Remote foreground controls and manual saved-link cursor advancement are implemented. Server-side interval scheduling, background/24×7 scanning, image fetching and adapters for other retailers remain unimplemented. Confirmed price-history drop alerts are supported only in the manually started Trendyol flow, not as a scheduled or all-store service. Keep screen on only applies while the Android activity is visible; it is not a 24/7 background guarantee.

## Dynamic store administration

The Android shell and Mini App read store definitions and setting fields from a versioned registry/schema. Every store gets an independent settings profile and can be configured, disabled, or archived without rebuilding the Android shell. A new store can be added as a `BROWSE_ONLY` profile from the Telegram Mini App. Android can refresh the registry without reinstalling.

Built-in retailer profiles: Trendyol, Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt Türkiye. Profiles remain disabled by default and not SCAN_READY for production automation. Trendyol has a manual visible-page Android path; production/scheduled automation requires a dedicated approved adapter, documented permitted sources/routes, fixtures, live checks and a measured resource/rollback plan.

## Downloads and build workflows

- Full clean source ZIP: produced by CI as artifact `trend2-next-source`.
- Cloudflare Worker server ZIP: produced by CI as artifact `trend2-next-server`.
- Android debug APK: produced by CI as artifact `trend2-next-debug-apk`.
- A signed Android release workflow is available at `.github/workflows/android-release.yml`; it requires the owner's persistent release keystore and GitHub Actions secrets.

See `docs/IMPLEMENTATION_STATUS.md`, `docs/TEST_RESULTS.md`, `docs/SERVER_DEPLOY_AR.md` and `docs/ANDROID_UPDATES.md`.

## Verification

Latest feature-branch GitHub Actions CI (#136, commit eb86edd641659a44dfc50c90984c564672f32dca):
- Node + Worker tests: 68/68 PASS.
- SQLite migration validation: PASS, including session quotas, duplicate-batch replay and session expiry.
- Android static contracts: 83/83 PASS.
- Cross-client Control Center contracts: 77/77 PASS.
- Operations checks: PASS.
- Android Gradle debug APK build: PASS (com.trend2.app, versionName 0.2.0, versionCode 2).
- APK debug signature verification (v2): PASS; SHA-256 sidecar generated and uploaded with the APK.
- Source ZIP and Cloudflare Worker server ZIP packaging: PASS.

The feature-branch CI result verifies compilation and automated contracts only. It does not verify physical-device behavior or live services.

These automated checks do not prove live Cloudflare D1 deployment, Telegram delivery, retailer scanning, physical Android touch/lifecycle behavior, battery/Doze operation, or 24/7 uptime.

## Server deployment

Read `docs/SERVER_DEPLOY_AR.md`. The server package deploys the control plane only to Cloudflare Workers + D1. The owner must create the dedicated D1 database and delivery Queue, set its database ID, authenticate Wrangler, and enter Telegram secrets. The Worker intentionally reports scannerConfigured=false until an approved server-side/scheduled runner exists. Its separate androidVisiblePageScanner capability reports the manual Android WebView path.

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

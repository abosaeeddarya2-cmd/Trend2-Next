# Continuation log — Trend2 Next

## 2026-12-20 — Initial rebuild foundation

- Created a new local project directory `Trend2-Next`; no changes were made to the legacy `Trendyol-Hunter` repository or its `trend2` branch.
- Verified the legacy branch head still matched pinned reference `dc90e880941dc87a86c5d55381a74f14ac4b37bd` before beginning.
- Implemented shared store catalog/schema, per-store settings validation/versioning, safe route recognition, pricing/evidence qualification, durable outbox contracts, sequential cycle coordinator, and in-memory fencing lease tests.
- Implemented Cloudflare Worker control-plane API, D1 migration, device pairing/revocation, Telegram Mini App HMAC/owner validation, webhook dedupe/basic commands, delivery queue consumer and idempotent outbox.
- Implemented Arabic RTL Telegram Mini App with dynamic store settings, per-store link management, add/archive/restore store profiles and device controls. All stores can select the shared configuration modes independently; display labels are localized. Android has an explicit remote registry/settings refresh control.
- Implemented Android Compose browser shell with native floating overlay, HTTPS navigation, schema-driven settings, Keystore-backed device token, settings sync and explicit store-registry refresh. Dragging is limited to the panel handle.
- All built-in stores deliberately remain disabled and not SCAN_READY. No scanner adapter or live source approval is claimed.
- Corrected Telegram Mini App HMAC derivation after checking the official documentation: HMAC key `WebAppData`, message bot token. Added an independent known test vector. Fixed a Mini App control bug that had disabled both common monitoring-mode choices because it referenced active scanner modes instead of allowed configuration modes.
- Automated result: `npm run verify` — JavaScript syntax PASS; Node tests 43/43 PASS; SQLite migration validation PASS.
- Added baseline price reference to common settings for all stores and verified each built-in store accepts independent updates to shared price, seller, condition, speed, interval and cycle controls. Android store catalog generation/check: PASS.
- Kotlin syntax-only parser: no syntax diagnostics; full Android/Compose compilation still NOT RUN.
- Android Gradle build and physical-device verification: NOT RUN; Android SDK/Gradle unavailable in this environment.
- Cloudflare Worker/D1/queue deployment and Telegram live E2E: NOT RUN; no connected staging credentials or live bot config.
- Production scanners, image worker, backup/restore and 24/7 runner: NOT IMPLEMENTED.
- Next exact work: create a private `Trend2-Next` GitHub repository (new project only), push this local source, set CI; obtain a build host/Android SDK; verify APK and device pairing; then approve and implement one store adapter at a time beginning with evidence fixtures and route/source review.


## Final packaging check — 20 Dec 2026

- Common price-reference policy added to every built-in retailer schema and validator. Added an automated test that updates the shared settings independently for all five built-in store profiles.
- Final automated suite: 43/43 Node tests PASS; JavaScript syntax and Android catalog parity PASS; SQLite migration smoke test PASS.
- Android Kotlin syntax-only parser produced no syntax diagnostics; full Android/Compose type-check/build is NOT RUN because Android SDK, Gradle and AndroidX/Compose classpath are unavailable.
- A build report was added at `docs/BUILD_REPORT_2026-12-20.md`. No scanner adapter, deployment, APK, device test, image worker, backup/restore or continuous scanning is claimed.


## Android update and release packaging — 20 Dec 2026

- Added `AppUpdater.kt`: public Worker manifest check, package identity and monotonic version validation, APK URL HTTPS validation, bounded HTTPS redirects, maximum APK size, SHA-256 verification, APK package/version inspection, app-private download storage, FileProvider and Android Package Installer handoff with user confirmation.
- Added public Worker endpoint `/app-updates/android/stable`; it returns a manifest only when complete valid Worker variables are configured. Added mocked tests for published/absent/invalid manifests.
- Added `REQUEST_INSTALL_PACKAGES`, FileProvider metadata/paths, explicit AndroidX core dependency, gradle-property versionCode/versionName, and release signing configuration. Package identity remains `com.trend2.app`.
- Added `.github/workflows/android-release.yml` for signed release/debug builds, persistent keystore secrets, monotonic release versionCode check, package/signature verification, SHA-256, and GitHub Release publication. Added `tools/build_android.sh` and `docs/ANDROID_UPDATES.md`.
- Verification rerun: Node tests **45/45 PASS**; SQLite migration validation PASS; Android static contract checks **28/28 PASS**; JavaScript syntax and generated Android catalog parity PASS. Kotlin parser scan has no syntax diagnostics, but compiler exit is expected from unresolved Android/AndroidX symbols because the platform classpath is unavailable.
- Build blocker reconfirmed: no `gradle`, no Android SDK/android.jar/build-tools, no `adb`, no cached Gradle Android dependencies; outbound DNS to Gradle and Google Android repository hosts fails. APK/AAB build and signing remain NOT RUN. No placeholder APK is included.
- No Cloudflare deployment, live Telegram integration, real store scanner, or phone verification was performed.
- Next exact step: push this new project to its own GitHub repository, configure the four persistent Android signing secrets, run the `Android release` workflow, install its signed APK on a test phone, configure Worker `ANDROID_UPDATE_*` variables from the published release URL/checksum, then test an in-place upgrade and verify app data/pairing preservation.


## Android overlay usability correction — 20 Dec 2026

- Reworked the Android floating panel to migrate the former 260dp narrow saved width to a 320dp default, cap width to the available viewport, bound its height above the browser controls, and permit vertical scrolling.
- Reflowed long action labels into two columns plus a full-width scan-status action so Arabic text no longer wraps character-by-character in narrow controls.
- Added persistent controls for keeping the screen awake while the activity is visible and requesting desktop-site mode. Desktop mode uses the current WebView Chrome version in a desktop user-agent, wide viewport and overview mode; changing it reloads the current page.
- Reduced the bottom browser toolbar to a compact single-line HTTPS field and smaller navigation icons.
- Added a visible store list sheet, an explicit product-image section that accurately reports the image worker is not implemented, and a persistent local browser navigation/error log capped at 100 events. These are not product-search lists or scan-result logs.
- Added static regression checks for responsive panel geometry, persistent screen settings, desktop mode, compact browser controls, list/image entry points, and log persistence.
- Physical-device layout, touch, desktop-site compatibility, keep-awake behavior and Android lifecycle still require verification on the user's phone. Scanner adapters and product image processing remain unimplemented; no live product history or product images are claimed.

# Trend2 Next — Build Report

**Date:** 2026-12-20 (Europe/Istanbul)  
**Baseline:** Clean-room rebuild; legacy repository `abosaeeddaryaa-tech/Trendyol-Hunter`, branch `trend2`, commit `dc90e880941dc87a86c5d55381a74f14ac4b37bd` was inspected as a reference only. No changes were made to the legacy repository.

## Delivered in this source baseline

- Shared multi-store catalog and schema-driven settings for Trendyol, Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt Türkiye.
- Common settings on every store profile: advertised discount / historical price-drop mode, discount threshold, percentage and absolute drop thresholds, history window, reference-price policy, seller policy, condition policy, speed, scan interval, once/continuous cycle, notification and quiet-hours controls, link/page limits, and fixed after-match image policy.
- Independent versioned settings per store; stale writes are rejected.
- Dynamic store profile add, archive and restore through the Telegram Mini App/API. New profiles start disabled and `BROWSE_ONLY`; archived profiles preserve historical records. Android can refresh the remote registry/settings without an APK rebuild.
- Independent search-link management per store: add, enable/disable, reorder and delete, with HTTPS origin validation.
- Shared price/evidence qualification, exact listing identity, image-job-after-persistence contract, outbox state machine, sequential scan coordination and fencing leases.
- Cloudflare Worker control-plane source, D1 migration, device pairing/revocation, Telegram webhook, owner allowlist and Mini App `initData` HMAC validation.
- Telegram delivery queue consumer that records `sent` only after a Telegram receipt and keeps unknown network outcomes `uncertain` rather than blindly retrying.
- Arabic RTL Telegram Mini App and native Android Compose browser/overlay source with dynamic settings schema and device-token storage using Android Keystore.
- Product requirements, store matrix, settings catalog, architecture, adapter contract, data model, API contract, command lifecycle, security model, resource budget, test strategy, deployment guide and runbook.

## Verification performed

- `npm run verify`: PASS.
- JavaScript syntax checks: PASS.
- Android XML, release workflow YAML, and local build-script syntax: PASS.
- Android store-catalog generated asset consistency: PASS.
- Node tests: **45/45 PASS**.
- Android static integration contracts: **28/28 PASS**.
- SQLite migration smoke test: PASS for schema, foreign keys, unique links, leases/fencing, outbox claim and Telegram update deduplication.
- Kotlin source syntax-only parser: no syntax diagnostics. This is not a full Kotlin type-check or Android build because Android/AndroidX/Compose dependencies are unavailable in this environment.
- Source secret scan: no Telegram bot-token/private-key/bearer-token pattern found.

## Not implemented or not verified — do not mark PASS

- No production scanner adapter is implemented for any of the five stores. Trendyol remains `FIXTURES_REQUIRED`; other stores remain `SOURCE_APPROVAL_REQUIRED`. All scanning is disabled. The `scan_start` API fails closed until a store is `SCAN_READY` and a real scan queue exists.
- No approved live data source, route policy, product parser fixtures or store live-page tests have been completed.
- No live Cloudflare D1 database, Worker, queue, Telegram webhook or BotFather Mini App registration was deployed.
- Android source now includes an in-app update checker/downloader. It accepts only a newer version of the same package, validates SHA-256 and APK package/version before passing it to Android Package Installer, and uses HTTPS-only bounded redirects.
- Added a release workflow requiring a persistent keystore, versionCode monotonic check, signed APK verification, SHA-256 and GitHub Release publication.
- No APK/AAB was built or signed in this container. No physical Android device / WebView / overlay / touch / lifecycle / Doze / upgrade-preservation test was run.
- No production image downloader/SSRF worker, encrypted backup/restore or unattended 24/7 scan scheduler has been implemented.
- No actual 24-hour resource/battery/cost measurement was performed.

## Dynamic-store behavior and its boundary

Adding a store profile or changing its settings does not require a new APK: add it in the Mini App, save it as `BROWSE_ONLY`, then refresh the Android store registry. Archiving removes it from active use while preserving history and permits later restore. Adding executable scan behavior for a new retailer still requires a separately reviewed adapter implementation and server release; arbitrary remote JavaScript is intentionally not downloaded and executed by the Android app.

## APK delivery blocker

The local container has Java 21 and Kotlin parser tools but no Gradle executable, Android SDK/platforms/build-tools, AndroidX/Compose dependency cache or `adb`. DNS/network access to install Gradle and Android command-line tools failed. Consequently no valid APK can be created here. `release/APK_NOT_INCLUDED.txt` is intentionally included instead of a fake APK. Use `.github/workflows/android-release.yml` with the long-lived signing keystore secrets to build and publish a real signed release from a configured GitHub repository.

## Current quality statement

This is a tested **control-plane and shared-core foundation**, not a completed price-monitoring product and not a production release. The 45 passing tests cover implemented deterministic logic and mocked Worker behavior; they do not prove live retailer scanning, Telegram delivery, Android build or 24/7 operation.

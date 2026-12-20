# Trend2 Next

A clean-room rebuild of Trend2: Android native browser shell, native floating controls, a shared multi-store domain core, a Worker API, and a Telegram Mini App. The legacy project is a behavioral reference only; no legacy source files are copied into this repository.

## Important status

This is the implementation foundation (`0.1.0`), not a production price-monitoring release. The common store registry, versioned per-store settings, route router, pricing/evidence qualification, outbox state machine, Worker API, and responsive Mini App are implemented with automated tests. Android source now includes an HTTPS/SHA-256 checked, user-confirmed in-app update flow and a signed-release CI workflow. No APK is included because this build environment has no Android SDK/Gradle installation or network access to install them. No live store scanner, Telegram bot token, Worker deployment, or physical-device test is claimed.

## Dynamic store administration

The app and Mini App read store definitions and setting fields from a versioned registry/schema. Every store gets an independent settings profile and can be enabled, disabled, reset, or archived without changing the Android application. A new store can be added as a `BROWSE_ONLY` profile immediately from the Telegram Mini App, then the Android panel can refresh the registry without reinstalling the app. Automatic scanning becomes available only after a dedicated adapter is implemented, its allowed data source and routes are approved, fixtures pass, and end-to-end tests pass. Updating a profile or setting does not require an APK rebuild; adding executable adapter logic may require a server-side adapter release, but does not require rebuilding the Android shell when the adapter is server-hosted.

## Verification status

See [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md) and [`docs/TEST_RESULTS.md`](docs/TEST_RESULTS.md). The latest local run reports 45/45 Node tests, 28/28 Android static contract checks, and SQLite migration validation passing. See [Build Report](docs/BUILD_REPORT_2026-12-20.md), [Android update contract](docs/ANDROID_UPDATES.md), and `release/APK_NOT_INCLUDED.txt` for exact scope and blockers. Android compilation, live Cloudflare deployment, live Telegram delivery and store scanning remain unverified or unimplemented.

## Local checks

Requirements: Node.js 22 or newer.

```bash
npm test
npm run verify

# After installing Android SDK platform 35 and Gradle 8.9:
./tools/build_android.sh debug 0.1.0 1
```

## Project map

- `packages/core`: shared domain contracts and deterministic logic.
- `apps/worker`: Cloudflare Worker API, D1 schema and deployment configuration.
- `apps/miniapp`: responsive Arabic-first Telegram Mini App.
- `apps/android`: native Android browser shell, floating controls, and signed-app upgrade flow.
- `docs`: requirements, architecture, data model, security, resources, test strategy and continuation records.

## Non-negotiable safety gates

- No CAPTCHA/challenge/rate-limit bypass.
- No automatic scanning for a store unless the specific adapter and route have passed approval and tests.
- Unknown or conflicting price evidence never creates an alert.
- No product-image fetch before qualification and durable persistence.
- Telegram `uncertain` deliveries are not blindly resent.
- Android background execution is best-effort, not a 24/7 guarantee.

## Build APK (Arabic guide)

See [`docs/BUILD_ANDROID_AR.md`](docs/BUILD_ANDROID_AR.md) for the phone-friendly GitHub Actions route, local Windows/Linux commands, and persistent release signing setup.

## Android upgrades

See [`docs/ANDROID_UPDATES.md`](docs/ANDROID_UPDATES.md). Every release must retain `com.trend2.app`, reuse the same release keystore, and increment `versionCode`. Updates are downloaded over HTTPS, checked against SHA-256 and package/version metadata, then installed through Android Package Installer with user confirmation.

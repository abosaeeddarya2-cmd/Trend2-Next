# Test results — 2026-12-20 (Europe/Istanbul)

## Latest GitHub Actions run

Repository: `abosaeeddarya2-cmd/Trend2-Next`  
Snapshot commit: `1689ed9c6c4309541acf16efe07b671ba44832ee`  
Workflow run: `50568748625` — completed successfully.

- Complete source/contract verification job: PASS.
- JavaScript syntax and Android store-catalog parity: PASS.
- Node core + Worker tests: **45/45 PASS**.
- SQLite migration/schema/constraints/lease/outbox checks: PASS. This runs against SQLite compatibility tooling, not a remote Cloudflare D1 database.
- Android static integration contracts: **28/28 PASS**.
- Operations configuration checks (Wrangler config, D1 placeholder guard, queue bindings, local vars template, deployment script shell syntax, Android package identity): PASS as part of `npm run verify`.
- Android SDK platform 35 and build-tools 35.0.0 setup: PASS.
- Gradle 8.9 setup: PASS.
- Android Gradle debug APK compilation: PASS.
- APK package identity check for `com.trend2.app`: PASS.
- APK signature verification for the debug build: PASS.
- APK SHA-256 generation and Actions artifact upload: PASS.
- Clean source ZIP and Cloudflare server ZIP packaging: PASS.

Debug APK SHA-256:
`36a9a5821fab3dba447a6ed3eea1ecef4a2a3bd8bb8cf23de353aa6be877bde6`

The generated artifact is a **debug-signed test APK**, not a release-signed production APK.

## Not run / not implemented

- Physical Android installation, overlay interaction, orientation, renderer-death, pairing round-trip, update/upgrade preservation, battery/Doze and long-run tests: NOT RUN.
- Cloudflare account deployment, remote D1 migration, Worker route validation, queue operation and secret configuration: NOT RUN; the D1 ID remains a placeholder until configured by the owner.
- Live Telegram webhook registration, live Mini App auth and real Telegram delivery: NOT RUN.
- Live retailer pages, permitted source verification, parser fixtures and price comparison tests: NOT RUN.
- Production scanner adapters and scan queue/runner for Trendyol, Amazon TR, Hepsiburada, Teknosa and MediaMarkt: NOT IMPLEMENTED. All built-in stores remain disabled and not `SCAN_READY`.
- Production image retrieval worker with SSRF/redirect/DNS protections: NOT IMPLEMENTED.
- Encrypted backup/restore and unattended scanner scheduler: NOT IMPLEMENTED.
- 24-hour battery/resource/cost test: NOT RUN.

No PASS status is claimed for any item in the second section. The successful debug APK build proves compilation and package/signature checks in GitHub's runner; it does not prove installation or correct behavior on a physical phone or production readiness.

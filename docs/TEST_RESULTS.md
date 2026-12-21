# Test results — 2026-12-21 (Europe/Istanbul)

## Latest stacked PR build — run 50843491741

- Branch/PR layering: PR #2 `fix/saved-link-scan-retry-cycle` → PR #3 `fix/2026-12-21-offers-history-images-notifications`.
- Tested merge commit: `2223c4159a6a6a8481c67da297b638718d175d61`; parents are PR #2 head `075792aedba3ae54c65446827cca71080b54ef8c` and PR #3 head `b1f8b273fd37b988c25260da9f30f7431dbf6116`.
- Node + Worker tests: 116/116 PASS, 0 failures.
- SQLite migration/constraint verification: PASS, including v7→v8→v9 and personal product/history, alert, quota, cursor, device-command/status, lease, outbox and Telegram dedupe checks.
- Android static contracts: 190/190 PASS.
- Control Center contracts: 91/91 PASS.
- Operations/deployment configuration check: PASS.
- Android Gradle `:app:testDebugUnitTest :app:assembleDebug`: BUILD SUCCESSFUL.
- APK: `com.trend2.app`, versionName `0.2.2`, versionCode `4`; APK Signature Scheme v2 PASS; SHA-256 generated.
- APK SHA-256: `06e40780098acc29bc28e4efb759f932003c06fe5bf0e07651a33e7e846a2f53`.
- Workflow: https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50843491741 — all three jobs succeeded.
- Artifacts: APK `17456372025`; source `17457095101`; Worker/server `17455607519`.

### External gates still NOT RUN

- Physical handset installation, UI/touch, overlay, rotation, renderer recovery, WebView live Trendyol DOM, pairing round-trip, document-picker backup/restore, battery/Doze and long-run tests.
- Cloudflare Staging deploy, remote D1 migration, queue operation and secret/binding configuration.
- Live Telegram WebApp authentication, webhook registration, pairing, commands and delivery.
- Production retailer crawling, scheduled/24×7 background scan and additional store adapters.

The APK is a CI Debug build, not a persistent release-signed production APK. Android build/signature success does not prove physical-device behavior or live service operation. Do not remove an existing `com.trend2.app` installation until its local data is exported; a CI-generated debug key may differ from the existing install's key.

---

## Latest feature-branch GitHub Actions run

Repository: abosaeeddarya2-cmd/Trend2-Next
Branch: feat/budgeted-trendyol-runner
Commit: eb86edd641659a44dfc50c90984c564672f32dca
Workflow run: https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50596631760 — completed successfully.

- Node + Worker unit tests: 68/68 PASS.
- SQLite migration/constraint validation: PASS. Covers upgrade of existing D1 scan sessions, no cumulative product/batch ceiling, 10-product per-batch guard, 180-second session age, duplicate-batch idempotency, content-hash conflict checks, incomplete reservation retry and session expiry.
- Android static scanner/integration contracts: 83/83 PASS.
- Cross-client Control Center contracts: 77/77 PASS.
- Operations/deployment configuration checks: PASS.
- Android Gradle 8.9 debug APK build: PASS (BUILD SUCCESSFUL).
- APK package identity: PASS — com.trend2.app, versionName 0.1.0, versionCode 1.
- APK debug signature: PASS — APK Signature Scheme v2 verified.
- APK SHA-256 sidecar generation: PASS — app-debug.apk.sha256 is included in the APK artifact.
- APK artifact upload: PASS — trend2-next-debug-apk (16,114,636 bytes zipped; expires 2027-01-03).
- Source artifact: PASS — trend2-next-source.
- Cloudflare Worker package artifact: PASS — trend2-next-server.

The APK can be retrieved from the workflow's Artifacts section. The debug APK is a test build, not a production release signed with the owner's permanent keystore.

## What the passing tests cover

- Guarded Turkish/Arabic price parsing and rejection of coupon, shipping, installment, ambiguous and unit-price contexts.
- Strict comparison between the actual current/reference price pair and advertised discount badge.
- Visible-page Trendyol batch ingestion, paired-device authentication, HTTPS host validation, timestamp checks and bounded request size.
- D1 scan-session quota enforcement, duplicate-batch content hashing, safe retry after a failed persistence operation, and conflict rejection.
- Listing and price-observation persistence, six-hour suppression of repeated unchanged-price snapshots, and separate Telegram outbox events.
- Price-history drop notifications using only confirmed observations with matching store/product/seller/variant/condition/currency/price-basis identity.
- Bounded history query returning only the last and highest confirmed observation per listing.
- Android WebView runner start/stop, page visibility/challenge checks, lazy-card retries, one in-flight 10-item batch and stop on navigation/throttling contracts.
- Existing Control Center and server packaging contracts.

## Not run / not implemented

- Physical Android installation, screen taps, overlay interaction, orientation, renderer-death, pairing round-trip, WebView DOM compatibility on a live Trendyol page, battery/Doze and long-run tests: NOT RUN.
- Cloudflare account deployment, remote D1 migration, Worker bindings/secrets, Queue operation and production budget checks: NOT RUN.
- Live Telegram webhook registration, live Mini App authentication and real Telegram delivery receipt: NOT RUN.
- Legacy Room v4 / encrypted .thbackup import into Trend2 Next: NOT IMPLEMENTED. The old app/database/backups remain untouched.
- Saved-link rotation, per-store durable cycle scheduler and remote Telegram start/pause/stop of the Android scanner: NOT IMPLEMENTED.
- Production scanner adapters for Trendyol scheduled mode, Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt: NOT READY. The current Trendyol function is a manually started visible-page proof of concept only.
- Production product-image retrieval worker with SSRF/redirect/DNS protections: NOT IMPLEMENTED.
- 24-hour battery/resource/cost test: NOT RUN.

No PASS status is claimed for any item in the second section. The successful debug APK build proves compilation and automated contract verification only; it does not prove physical device behavior, live services or production readiness.

## 2026-12-20 — Final CI build check (commit a84dc41)

| Check | Result |
|---|---|
| Node Worker/service tests and source contracts | PASS |
| SQLite schema/migration verification including new device cursor/commands/status | PASS |
| Android contract checks (foreground polling, UI controls, pause/resume, panel movement/font size) | PASS |
| Source and server package creation | PASS |
| Gradle Android debug APK build | PASS |
| APK package metadata | PASS — `com.trend2.app`, 0.1.0 (1) |
| APK Signature Scheme v2 | PASS |
| APK SHA-256 | PASS — `95abd8bb97a6a6c557e1692db290cb1a84d37c966ff27d9589a1f5b2a75ca1a9` |
| Physical handset tests | NOT RUN |
| Cloudflare Staging + remote D1 migration | NOT DEPLOYED |
| Live Telegram webhook/delivery | NOT RUN |

CI workflow: `50601060170` — all three jobs succeeded. APK artifact `17355464046`; source artifact `17356265262`; server artifact `17355892182`.

This is a debug-signed build only. It has not been field-tested on a physical Android handset.


## 2026-12-20 — Integration repair CI results (run 50646672497)

| Check | Result |
|---|---|
| Worker/service tests and source contracts | PASS |
| Android static contract checks | PASS |
| Saved-link parser and safe host validation JVM tests | PASS |
| BackupCrypto encrypt/decrypt tests | PASS |
| Trend2 night-mode script JVM tests | PASS |
| Android `:app:testDebugUnitTest` | PASS |
| Android `:app:assembleDebug` | PASS |
| APK package metadata (`com.trend2.app`, 0.1.0 / 1) | PASS |
| APK Signature Scheme v2 | PASS |
| APK SHA-256 generation and artifact upload | PASS |
| Real Android device/UI/WebView tests | NOT RUN |
| Android document picker backup/restore on handset | NOT RUN |
| Cloudflare Staging and remote D1 migration | NOT DEPLOYED |
| Live Telegram pairing/webhook E2E | NOT RUN |

APK SHA-256: `31754fbc6c4ea514f21137976b76eeb7d614e24359fe94d2ca3cc1271f1799e2`.


## 2026-12-20 — Scanner extraction and diagnostics hardening (CI pending)

- Fixed duplicate-anchor retries: one product ID is attempted once per DOM pass even when the card contains separate image/title/brand links.
- Added ancestor-card selection that requires a single product ID and scores price/title/image/card evidence; added currency-bearing leaf-node price fallback for changed CSS class names.
- Late-loading cards receive up to five bounded backoff retries; failures retain a reason and a bounded sample list.
- Batch buffers are removed only after native acknowledgement; upload failures remain counted as unsaved and stop further navigation.
- Worker now records explicit rejection details even when zero products pass validation. Device scan status migration 0006 stores extraction diagnostics for Telegram.
- Added regression tests/contracts for all-rejected batches, structured per-device diagnostics, icon resources, compact UI and Android package identity.
- Android/Telegram CSS and Android launcher icon resources were added. Package ID remains com.trend2.app, separate from the legacy com.trendyolhunter.app.
- CI for the final branch head, APK packaging and live handset scan remain pending. Do not interpret source commits as a verified build or live fix.


- Additional source update: once/continuous saved-link progression now uses the currently open search URL to avoid reopening the same link; once stops on wrap and continuous waits the configured interval before restarting. Worker and Android static contracts were added. Final CI/build verification pending.

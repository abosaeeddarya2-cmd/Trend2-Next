# Test results — 2026-12-22 (Europe/Istanbul)

## 2026-12-22 — PR #15 offers UI and isolated multi-store adapters

- Repository: `abosaeeddarya2-cmd/Trend2-Next`.
- Branch: `fix/image-diagnostics-persistent-new-offers-2026-12-22`; tested commit: `257cdbf5f9737279fea9bff77de4a3a83ce2274c`.
- PR [#15](https://github.com/abosaeeddarya2-cmd/Trend2-Next/pull/15) targets `main`, is OPEN and is not merged.
- Exact-head GitHub Actions run [51029287205](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/51029287205): all three jobs completed successfully.
- Source and contract verification: PASS; Android static contracts **257/257**.
- Node + Worker tests: **130/130 PASS**.
- SQLite migration/constraint verification: **PASS**.
- Control Center contracts: **91/91 PASS**.
- Operations configuration: **PASS**.
- Android `:app:testDebugUnitTest`, debug APK assembly, package metadata and APK Signature Scheme v2 verification: **PASS**.
- APK identity: `com.trend2.app`, versionName `0.2.11`, versionCode `13`, Debug.
- APK SHA-256: `e1759c74315dff1e2dac8b7aeffc224a89a46e8646f667fd0b49047ae849d621`.
- Workflow artifacts: APK `17533633269`; source `17534323735`; Worker/server `17533179102`.
- APK artifact ZIP SHA-256: `e7bd5ebcba2738c3d2d4d4be594dd27b8687216b71a522ea30f6b9bcefb45c92`.
- Source artifact ZIP SHA-256: `e6e9c7a4e2ef13c9bb884acb2a918d1cb61a5dd748f0cd9944e8868e76ed2449`.
- The APK artifact ZIP was downloaded and extracted; the contained APK digest matched the sidecar and the digest above.
- Local `npm run verify` against the extracted source archive: PASS; 130 Node tests passed, SQLite migration check passed, Android contracts 257/257, Control Center 91/91, operations and syntax/catalog checks passed.

### PR #15 implementation and test scope

- Offers-list pinch zoom uses a graphics-layer transform during the gesture and commits the scale once after the gesture; offer-mode tabs are compact and color-coded.
- Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt Türkiye have separate exact-host JavaScript adapters, routed only to the matching site.
- New-retailer results are persisted locally in Room with `localOnly=true`, `serverSyncEligible=false`, and `SOURCE_APPROVAL_REQUIRED`. These adapters do not create Trendyol outbox batches, call the Worker ingest path, or send remote Telegram alerts.
- Tests validate adapter registration, URL-pattern configuration, lookalike-host rejection, generic visible-DOM extraction, local-only payload labeling, native-save acknowledgement behavior and challenge stopping.
- Test limitation: this fixture coverage is not a live-DOM test of all retailer selectors. Current live page structure, correct product title/current/reference prices, seller identity and images remain unverified on Amazon Türkiye, Hepsiburada, Teknosa and MediaMarkt Türkiye.

### External gates still NOT RUN

- Pinch-to-zoom smoothness, long-list scrolling, offer filter layout and touch behavior on the actual Android phone.
- Live search and product pages on the four additional stores, comparing extracted title, current price, reference price, seller, URL and image with what the page displays.
- Store-specific image host qualification and image display.
- Real Android install/update, saved-link cycle navigation and stop behavior on device.
- Cloudflare Worker deployment, remote D1 migration, Queue/bindings/secrets and production health verification.
- Live Telegram WebApp authentication, webhook pairing, scan command round-trip and message delivery.
- Persistent release signing. This is a Debug APK; a different signing certificate may prevent in-place update of an already installed build. Export app data/backup before replacing an installation.

Do not treat a successful CI build or mock fixture as proof of live retailer extraction, a production deployment, or physical-device behavior.

---

## Latest canonical mainline build — PR #7 merged

- Canonical branch: `main`; merge commit: `22f652d8d4adde4eefa9203e3bcd634ee5978199`.
- Consolidated PR: [#7](https://github.com/abosaeeddarya2-cmd/Trend2-Next/pull/7). Tested PR head: `843c5258a771928f7464708862aadabb845088d8`.
- Exact-head workflow: [run 50863521075](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50863521075) — all three jobs completed successfully.
- Node + Worker tests: **120/120 PASS**.
- SQLite migration/constraint verification: PASS, including v7→v8→v9, product/history/alert cycles, quotas/cursors, device commands/status, leases, outbox and Telegram dedupe.
- Android static integration contracts: **194/194 PASS**.
- Control Center contracts: **91/91 PASS**.
- Operations/deployment configuration checks: PASS.
- Android Gradle `:app:testDebugUnitTest :app:assembleDebug`: **BUILD SUCCESSFUL**.
- APK metadata: `com.trend2.app`, versionName `0.2.2`, versionCode `4`; APK Signature Scheme v2 verified; SHA-256 generated.
- APK SHA-256: `32482844ce3b06b4c2012eb4a9c0d960318fb5daa0c0de106b0137e24bbd696a`.
- Artifacts: APK `17465042115`; source `17465815322`; Worker/server `17463129846`.

### External gates still NOT RUN

- Physical handset install/touch/UI/WebView live Trendyol DOM/image-gate tests, battery/Doze and long-duration scans.
- Legacy Room v4 / encrypted `.thbackup` import and count/history/link/outbox reconciliation.
- Cloudflare production deployment, remote D1 migration, Queue operation and secret/binding configuration.
- Live Telegram WebApp authentication, webhook registration, pairing, commands and real delivery receipts.
- Production retailer crawling, scheduled/24×7 background scanning and additional store adapters.

The APK is a CI Debug build, not a persistent release-signed production APK, and this CI run did not install it on a physical handset. Debug signing may not match an existing installation; export local app data before reinstalling. Worker packaging passed, but production Worker deployment did not occur.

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

## 2026-12-23 — Android background Trendyol scan CI (PR #15, 0.2.23)

- Runtime test added: a background-mode parser session continues and saves a batch while the test document is hidden; batch mode is `background_periodic`, `pageVisible=false`, and the declared interval is preserved.
- Worker test added: paired-device background batch ingestion succeeds for a supported interval and rejects an unsupported interval.
- Android contracts verify the dedicated WebView worker, shared Trendyol runner, Room outbox persistence, immediate local discovery notifications, foreground notification, supported schedule intervals and the retained visible-scan path.
- GitHub Actions run `51301656193`: source/contract verification PASS; source + server package PASS; Android debug build PASS; package metadata and APK v2 signature PASS; checksum and upload PASS.
- APK `0.2.23` / versionCode `25`, package `com.trend2.app`; SHA-256 `ebb09fca2dcaa075a0841d0738d59f07738e5b768466b9c102891df8cecb7f20`.
- Physical device, live Trendyol closed-app scan, Android Doze/battery behavior, Cloudflare deployment/D1 and live Telegram delivery remain NOT RUN.

## Not run / not implemented

- Physical Android installation, screen taps, overlay interaction, orientation, renderer-death, pairing round-trip, WebView DOM compatibility on a live Trendyol page, battery/Doze and long-run tests: NOT RUN.
- Cloudflare account deployment, remote D1 migration, Worker bindings/secrets, Queue operation and production budget checks: NOT RUN.
- Live Telegram webhook registration, live Mini App authentication and real Telegram delivery receipt: NOT RUN.
- Legacy Room v4 / encrypted .thbackup import into Trend2 Next: NOT IMPLEMENTED. The old app/database/backups remain untouched.
- Saved-link once/continuous progression and paired Telegram start/pause/resume/stop command handling are implemented in the foreground Android flow and source contracts; live phone/Telegram end-to-end validation remains NOT RUN. A server-side retailer scan scheduler/runner is not implemented.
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

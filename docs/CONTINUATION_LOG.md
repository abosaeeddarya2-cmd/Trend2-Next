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


## Seven-section control center and shared server data — 20 Dec 2026

- Retrieved and reviewed the legacy Trend2 branch handoff and Telegram control-center parity documentation. Used its seven section contract as the behavioral/UI reference only; no legacy code or database was imported into the Next runtime.
- Rebuilt the Telegram Mini App into seven matching sections: Control, Links, Offers, Monitoring, More, Backup and Stores. Added bulk per-store link entry, listings and worker status views, owner event feed, and encrypted backup export/import UI.
- Added Worker repository reads for D1 monitoring summary, saved listings with latest price evidence, and owner-scoped event history. Added authenticated APIs for summary/listings/events and persisted audit events for settings/store/link mutations.
- Added bounded backup snapshot export and validated merge restore. Restore checks format/version, known stores, exact origin ownership, current store-settings schema, link/listing host ownership and observation fields. Restored store settings are forced disabled. Backup excludes device tokens, pair codes, Telegram secrets, command leases and delivery outbox to prevent credential leakage or duplicate old notifications.
- Android overlay now has the same seven top-level tabs and uses the same Worker endpoints for links/listings/monitoring/events. It includes bulk link management, Android display controls (keep-screen-on while foreground, desktop viewport and page zoom), device/update diagnostics, and Android Storage Access Framework backup export/import.
- Android and Mini App backup use the same versioned envelope: PBKDF2-SHA256 (310,000 iterations) + AES-256-GCM. Physical file I/O remains on Android SAF; browser file download/upload is used by the Telegram Mini App.
- Automatic scanning remains deliberately disabled. This integration does not add an approved retailer adapter, a scan runner/queue, an image-fetch worker, or 24/7 background operation. Offers are empty unless genuine listing observations exist in D1. No fake products or images are generated.
- Added cross-client regression contract checks and expanded Android static integration checks. GitHub Actions must run against the final commit before this delivery is considered build-verified; physical-device layout, touch, backup restore and live Telegram/Cloudflare tests remain outstanding.


## Versioned Telegram remote preferences for each Android device — 20 Dec 2026

- Added D1 migration `0002_device_preferences.sql`, linked to `devices` with cascade deletion. Preferences are independent per paired device, not per store.
- Added validated preference schema: panel expanded/collapsed, active tab (strict allowlist of seven sections), panel width (260–420 dp), keep-screen-on, desktop mode, website night mode, page zoom (50–200%), product-card scale (80–140%), and one-shot panel-position reset marker.
- Added owner-scoped `GET/PUT /api/v1/devices/{deviceId}/preferences` and paired-device `GET/PUT /api/v1/device/preferences`. Writes require expected revision and reject stale updates or unsupported values.
- Telegram Mini App now renders preference controls per paired Android device, including active dashboard section, and writes with optimistic concurrency. It displays conflict guidance rather than silently overwriting.
- Android reads per-device preferences on pairing/startup; on first sync it uploads current local values as the initial profile. It exposes explicit pull-from-Telegram and push-to-Telegram actions and applies panel/tab/display/screen settings.
- The current deployment script now applies all pending numbered D1 migrations via Wrangler's migration runner, so existing staging D1 databases receive migration 0002 without re-running 0001 manually.
- Added Worker tests for owner scoping, paired-device auth, revision conflicts, invalid ranges and invalid active tabs; SQLite migration verification now applies every migration in order and checks the device-preferences foreign key and revision update semantics.
- Keep-screen-on remains foreground-only. This is remote UI preference control, not an Android background service, scanner runner, Doze exemption or 24/7 guarantee.
- Final CI build, remote Cloudflare deployment, real Telegram account round-trip and physical Android test are still required before production use.


## Final seven-section control-center CI verification — 20 Dec 2026

- GitHub Actions run `50573314025` for source commit `b901eafd691371b971d4059888ffd1556fa98f2c` completed with overall **SUCCESS**.
- Node and Worker tests: **48/48 PASS**.
- SQLite compatibility check for both D1 migrations, including device-preference foreign key and revision behavior: **PASS**.
- Android static integration contracts: **58/58 PASS**.
- Cross-client Android / Telegram Mini App / Worker contracts: **64/64 PASS**.
- Operations configuration and deployment-script checks: **PASS**.
- Android Gradle debug APK build, application ID/signature validation, SHA-256 generation and artifact upload: **PASS**.
- Source ZIP and Cloudflare Worker server ZIP packaging: **PASS**.
- APK SHA-256: `521e88bce3374efec07b32dc8d80f809938c9523e1ed7a552da171e83a78ba54`.
- The result does not mean Cloudflare has been deployed, scanners are production-ready, background 24/7 scanning exists, or the phone has been physically tested. These remain explicit release gates.


## Partial bulk-link save recovery — 20 Dec 2026

- Found a UI data-loss defect in Android bulk link entry: after any partial success, the UI cleared the entire input and silently discarded rejected lines, so users could not retry only failed links. Blank lines could also shift labels away from their intended URLs.
- Changed the Android links flow to retain original line indexes, map labels to original input rows, and keep only failed URL/label pairs after a partial save. Fully successful inputs are cleared as before.
- Added two Android static regression assertions for failed-line retention and original line-index mapping. See `docs/CONTROL_CENTER_LINK_PARTIAL_SAVE_FIX_2026-12-20.md`.
- Verification on the exact working source: `npm run verify` — 50/50 Node tests PASS; SQLite migration PASS; Android static contracts 70/70 PASS; Control Center contracts 74/74 PASS; JavaScript syntax, operations configuration and Android store catalog parity PASS.
- This is a source/contract fix; Android physical-device UI verification is still required. Scanner Runner, retailer scanning adapters, image worker and production Cloudflare deployment remain separate incomplete release gates.


## CI build request for partial-link recovery — 20 Dec 2026

- The bulk-link retry fix, regression assertions and incident note are committed to `main`.
- A fresh push-triggered CI run is required for the final source head; the previous run belongs to the pre-fix commit and does not validate this change.
- APK build and artifact status are intentionally left pending until the new run completes.


## Telegram Mini App bulk-link retry parity — 20 Dec 2026

- Found the same partial-save data-loss behavior in Telegram Mini App: one successful URL caused the input list to be cleared even when other lines failed validation or Worker persistence; blank lines could also misalign labels.
- Updated the Mini App to preserve original line indexes, keep failed URL/label pairs after partial success, sort error reporting in original order, and clear both inputs only after all submitted rows are accepted.
- Updated the Control Center regression checks for the new entry model and the failed-row retention behavior.
- Local `npm run verify`: 50/50 Node tests PASS; SQLite migration PASS; Android static contracts 70/70 PASS; Control Center contracts 76/76 PASS; syntax, operations configuration and store-catalog parity PASS.
- The earlier CI/APK run is for the Android-only commit and does not include this Telegram parity change; a new CI build is required for the final combined source.


## Fixed panel with four-corner resize — 20 Dec 2026

- Removed the free-drag handle and the panel-width slider from Android; Telegram no longer exposes a separate width slider or a position-drag reset action.
- The panel remains anchored under the browser toolbar. Four isolated corner grips resize width and height while keeping the opposite corner anchored; pointer gestures are captured only by the grips, not by buttons, tabs, form fields or scrollable content.
- Panel width now ranges from 190dp to 420dp (previous minimum 260dp). Panel height ranges from 220dp to 900dp, bounded by the current viewport. Collapsed mode remains compact and hides resize handles until reopened.
- Width, height and the anchor coordinates created by top/left resizing are saved to Android SharedPreferences on every drag update and restored on next launch. Local custom dimensions are protected from routine startup sync; explicit Telegram pull/push actions can intentionally synchronize the saved dimensions.
- Added `panelHeightDp` to the versioned device-preferences schema and Worker validation; Telegram preserves the dimensions but directs users to resize on Android.
- Added regression assertions for all four grips, removal of free-drag handling, minimum width, bounded/persisted height, remote sync and no overlap with scrollable content. Worker tests cover the new 190dp width and 220–900dp height bounds.
- Physical touch ergonomics, Android composition/layout on a real phone and gesture conflict testing remain required; CI build and contract tests do not substitute for those checks.

- Corrected the Worker synchronization test to assert the new 190dp width/820dp height round-trip, and aligned the Android static assertion with the actual corner-grip pointer modifier.


## Comprehensive comparison audit — legacy Trend2 vs Trend2 Next — 20 Dec 2026

- Added docs/COMPARATIVE_AUDIT_TREND2_VS_TREND2_NEXT_2026-12-20.md, comparing the exact current trend2 legacy branch HEAD dc90e880941dc87a86c5d55381a74f14ac4b37bd with Trend2 Next main HEAD 0aaf354a7fe034eb5cb7cead7f96592ff10fed04.
- The central finding is a functional migration gap: legacy contains the Trendyol Suite scanner/Reporter/Room v4 and foreground-session source; Next has a cleaner Android/Worker/D1/settings/device/Telegram control plane but no production retailer adapter or scanner runner. Therefore seven-section UI parity is not feature parity.
- The report inventories store adapters/readiness, price/discount parsing, scan queues, link rotation and process recovery, image policies, Android controls, Telegram command flow, local/cloud storage, outbox, backup compatibility, test/deployment status, documented legacy fixes, doc inconsistencies, migration hazards and P0–P3 work plan.
- Exact current Next CI evidence: run 50593385155, HEAD 0aaf354a7fe034eb5cb7cead7f96592ff10fed04: 50/50 Node tests, SQLite migration PASS, Android static contracts 76/76, Control Center contracts 77/77, operations checks PASS, Debug APK/package/signature/checksum/artifacts PASS. This is CI/source evidence, not physical device/live Cloudflare/Telegram/retailer verification.
- Legacy evidence is explicitly bounded: the current old branch includes the 3.2.20 / Worker 2.4.22 / Android 1.0.0.10 / Room v4 source line. Its most recent documented global-rotation build attempt failed before a runner started (runner_id=0, no steps); earlier successful CI runs are not treated as verification of the current HEAD. Worker was not deployed and live Telegram/phone tests remain unverified.
- Critical migration warning: old Android package com.trendyolhunter.app and new com.trend2.app differ; old Room v4 and legacy backup format are not automatically imported by Next's D1 backup format. Keep old app and data until a tested importer and count reconciliation exist.
- Recommended next milestone: Trendyol adapter + legacy data importer + durable scan/rotation/delivery lifecycle, then Telegram operational parity and physical-device testing. Amazon remains policy/source gated; other stores remain browse-only until independent adapter approval.


## 2026-12-20 — Visible Trendyol scan and server-side budget enforcement

- Work is isolated on `feat/budgeted-trendyol-runner`; the stable `main` branch and the legacy `Trendyol-Hunter/trend2` source remain unchanged.
- Added `packages/core/src/trendyol-parser.js` and seven parser tests for TRY amounts, Turkish/Arabic digits, decimal/thousands separators, coupon/shipping/installment/unit-price rejection, ambiguous amounts, whole-percent badges and strict badge-vs-price reconciliation.
- Added `apps/android/app/src/main/assets/scanner/trendyol-runner.js`. It is explicitly user-started on a visible Trendyol search/category page in Android WebView. It uses old Trend2's targeted card/link/price selectors, ignores hidden ancestor copies, rejects multi-product card containers, and retries late-hydrated cards up to three attempts.
- Hard client caps: 100 discovered products, 10 scroll steps, 120 seconds, one in-flight upload and batches of 10. Speed 1–10 changes the scroll delay only.
- Added native Android bridge and controls for starting/stopping the visible-page scan. The bridge sends one batch to the authenticated Worker and waits for a Worker response before allowing the scanner to continue. Navigation and main-frame HTTP 403/429/503 stop the client runner; there is no challenge bypass or automatic retry.
- Added `POST /api/v1/scans/trendyol/batches`. The route requires a paired device, visible-page-manual mode, HTTPS Trendyol page/product URLs, valid product IDs, fresh observation timestamps, an enabled Trendyol profile and at most ten records in a request.
- Added D1 persistence for listing identity and idempotent price observations. Outbox persistence still occurs before Queue publication. Alerts require a compatible current/reference price pair plus discount badge; uncertain/missing evidence remains unqualified. Quiet hours use Europe/Istanbul. Images are not fetched.
- Added D1 migration `0004_scan_session_budgets.sql` with trigger-enforced limits of 100 submitted products and 10 unique batches per session, a 180-second session age limit and duplicate-batch idempotency. Old session rows are pruned after seven days during new session reservation.
- Server cost remains bounded: **zero server browser minutes and zero server retailer page fetches**. The Worker does not run Playwright/Puppeteer, a crawler, scheduled retailer jobs or an image proxy. Existing Telegram Queue batch size 5 and concurrency 2 are unchanged.
- Added Worker tests for authenticated visible-page ingestion, host/batch limits, disabled monitoring, evidence rejection, queue publication, per-session product/batch caps, duplicate batches and HTTPS-only host validation. Parser tests and JavaScript syntax checks are included in CI.
- Not yet verified: GitHub Actions on this feature branch, Android Gradle compile/install/physical taps, Android battery/Doze behavior, actual Trendyol live DOM, staging D1 migration, deployed Worker binding configuration or live Telegram receipt. No APK release or deployment is claimed.
- Still pending in separate milestones: legacy Room v4 / encrypted THBK importer with count reconciliation, saved-link rotation/cursors, full Telegram scan start/pause/stop and status controls for visible/manual work, price-history drop alerts, image delivery, Amazon source/policy approval, independent adapters for other retailers, staging/live operations and physical Android test matrix. Preserve old app/database/backups unchanged.


## 2026-12-20 — Feature branch CI #128 result

- Commit: `bce7c6c234616b3030601ed1982ca02a2a259c50`.
- Workflow run: [50596084918](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50596084918).
- Source and contract verification: SUCCESS.
- Android debug APK: SUCCESS; package ID and debug signature verified; SHA-256 generated; artifact uploaded.
- Source and Cloudflare Worker packaging: SUCCESS.
- This is CI verification only. No APK was installed on a physical phone and no staging D1, deployed Worker, Telegram webhook or live Trendyol page was tested.
- Resource budget includes six-hour suppression of unchanged-price observations: price changes are persisted immediately; unchanged snapshots are not written more than once per six hours for the same offer identity.
- README distinguishes the visible-page manual Trendyol proof of concept from the not-yet-configured server-side/scheduled runner. The health field scannerConfigured=false remains intentionally unchanged.
- PR #1 remains DRAFT and is not merged. `main` and legacy Trend2 are unchanged.

## 2026-12-20 — Scan batch retry integrity hardening

- Strengthened `scan_session_batches`: each record now stores a SHA-256 hash of the submitted item payload and a `reserved`/`completed` lifecycle state.
- A repeated completed batch is idempotently acknowledged. A previously reserved but incomplete batch can be safely retried without incrementing the 100-product/10-batch counters again. Reusing the same session/batch ID with different content is rejected.
- The Worker marks a batch completed only after listing/observation persistence and outbox/queue handling. A write failure leaves it retryable. Rows rejected during validation are still finalized once the batch has been fully evaluated.
- Added tests simulating a D1 persistence failure followed by retry and a same-ID/different-content conflict.
- This hardens server retry semantics; the Android runner still does not persist an offline batch queue across process death. Durable client-side retry remains a separate item.

## 2026-12-20 — Confirmed Trendyol price-history drop alerts

- Extended the visible Trendyol batch route to support the configured `price_history_drop` monitor mode in addition to advertised-discount alerts.
- Reuses the existing `evaluatePriceDrop` domain rule. A candidate is compared only against confirmed observations with the exact same offer identity (store/product/seller/variant/condition/currency/price basis).
- Supports the configured baseline policies: highest confirmed price in the history window or previous confirmed price. Both minimum percentage and absolute amount thresholds must be met.
- Added `getPriceHistoryForListings`: one bounded D1 query for the current batch returns only the latest confirmed row and the highest confirmed row per listing (at most 20 rows for ten listings), rather than loading the full history table.
- Price-drop alerts are fingerprinted separately from advertised-discount alerts and use an explicit `PRICE_DROP` alert type in the outbox payload.
- Added Worker tests for matching seller/offer identity, a 20% historical drop alert, and suppression when comparable confirmed history is missing.
- This feature operates only when the owner manually starts the visible-page Trendyol scan. It does not create a scheduled scan or add server retailer fetching.

## 2026-12-20 — CI #136 final result for visible scan + price-drop milestone

- Final verified source commit: eb86edd641659a44dfc50c90984c564672f32dca.
- GitHub Actions run https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50596631760: all three jobs SUCCESS.
- Node + Worker tests: 68/68 PASS; SQLite migration checks PASS; Android static contracts 83/83 PASS; Control Center contracts 77/77 PASS; operations checks PASS.
- Android Gradle build: BUILD SUCCESSFUL. APK metadata verified as com.trend2.app, versionName 0.1.0, versionCode 1. APK Signature Scheme v2 verified; SHA-256 sidecar generated and APK artifact uploaded.
- Uploaded artifacts: trend2-next-debug-apk (expires 2027-01-03), trend2-next-source, and trend2-next-server.
- Latest code includes the manual visible-page Trendyol scanner, retry-safe D1 session batch ledger, price-history drop alerts in manual Trendyol mode, and a bounded history query. Unchanged-price observation writes are suppressed for six hours; true price changes are saved immediately.
- README, docs/TEST_RESULTS.md and docs/IMPLEMENTATION_STATUS.md distinguish the manual Trendyol proof of concept from the missing scheduled/server runner.
- CI does not verify physical Android use, live Trendyol DOM, staging D1/Worker, Telegram delivery, Cloudflare account quotas or production 24/7 operation.
- Draft PR #1 remains unmerged. No change was made to main or the legacy repo/app/data.

## 2026-12-20 — Persistent link cursor, Telegram device control and compact movable panel

- Added migration `0005_device_link_cursors_and_scan_control.sql` for a per-device/per-store saved-link cursor, a bounded command ledger, and owner-scoped latest scan status. All device-owned rows cascade on revoke.
- Added circular cursor operations over enabled saved links. The last link ID and cycle count are saved in D1, so the position survives Android process/app restarts and follows link IDs when the list is reordered. Android exposes “Open next saved link”; Telegram `/link_next` uses the same cursor.
- Added Telegram commands `/scan_start`, `/scan_pause`, `/scan_resume`, `/scan_stop`, and `/scan_status`. Commands target only the latest active paired Android device, permit one outstanding command, and expire after 90 seconds. Android polls every 12 seconds only while the Activity is STARTED, acknowledges acceptance/rejection, and writes scan state/counters to D1.
- The visible Trendyol scanner now has cooperative pause/resume. Stop also releases a paused runner. Existing 100-product / 10-batch / 10-scroll / 120-second caps remain unchanged.
- The Android floating panel has a dedicated drag handle that saves its position, overlay-only font scale 0.86, and retains four-corner resize grips. The Telegram Mini App displays the latest paired-device scan state.
- The general server-side Runner endpoint is still deliberately fail-closed. No Worker-side retailer fetch, headless browser, scheduled job or 24/7 runner was added. Other stores (including Amazon) remain disabled pending independent source approval and adapters.
- GitHub Actions on commit `139faa606df7981bd9e4c0a04f117b6c18de245c` found a Worker route-regex syntax error before tests could import the module. Corrected in follow-up commit `291577fd0495c5372e0a06f5d7bb62bcba5d9f93`; a fresh CI run is required before build delivery. The failure is recorded rather than hidden.
- Physical Android touch/lifecycle/WebView/Doze tests and Cloudflare Staging D1/Worker + real Telegram webhook E2E remain NOT RUN; they require a real handset and the owner's staging credentials/secrets. Do not mark these gates PASS from source tests.


## 2026-12-20 — Telegram Mini App controls now target the paired Android device

- Replaced the Mini App's old generic-cloud-Runner start button (which correctly received `SCAN_RUNNER_NOT_IMPLEMENTED`) with paired-device controls: start Trendyol scan, pause, resume, stop, open next saved link, and refresh scan status.
- Added owner-authenticated `POST /api/v1/device-scan/commands`. It validates the action, limits scan controls to Trendyol, and calls the same D1-backed, single-outstanding-command device queue used by Telegram slash commands.
- Added tests for Mini App command queuing, duplicate-command rejection, unsupported-store blocking and missing-device blocking. Updated Control Center static checks to require working button handlers and the new owner-authenticated route.
- The old server Runner endpoint stays disabled; these buttons only request execution on a paired Android app that remains visible. Amazon and other unapproved engines remain disabled.
- This Mini App parity change is now committed; the next CI run must verify Worker, contract checks, Android APK build and server/source packaging.


## 2026-12-20 — APK build verified; code checkpoint a84dc41

- Fixed the Android Compose density API issue found by the first APK build attempt. The compact floating panel now uses `Density(density.density, fontScale = 0.86f)`; no compile error remains.
- GitHub Actions run `50601060170` on commit `a84dc414ae7f1d87e0e875ece462c203112a86ae` completed successfully:
  - Source and contract verification: PASS.
  - Source and Cloudflare server packages: PASS.
  - Android debug APK build: PASS.
  - APK metadata: package `com.trend2.app`, versionName `0.1.0`, versionCode `1`.
  - APK signature check: APK Signature Scheme v2 PASS.
  - SHA-256 generated and checked against downloaded APK.
- Artifacts: debug APK `17355464046`; source ZIP artifact `17356265262`; Worker/server ZIP artifact `17355892182`. Artifacts expire 2027-01-03 (APK) and 2027-01-19 (source/server).
- Exact APK SHA-256: `95abd8bb97a6a6c557e1692db290cb1a84d37c966ff27d9589a1f5b2a75ca1a9`.
- Delivery is a Debug build, not a production/release-signed APK. Old app package `com.trendyolhunter.app` and old database/backups were not modified. New package `com.trend2.app` installs separately.
- Remaining external gates: physical handset tests are NOT RUN; Cloudflare staging and remote D1 migrations are NOT DEPLOYED; Telegram webhook/live delivery is NOT TESTED. The staging D1 database ID is still a placeholder and real Cloudflare/Telegram secrets are not available through this repository connection. Do not claim these external gates PASS.
- No scheduler, background scan, 24/7 mode, Worker browser, or retailer crawling was added. Amazon and other unapproved stores remain disabled.


## 2026-12-20 — Trend2 reference-based integration repair (APK build verified)

- Used the old `abosaeeddaryaa-tech/Trendyol-Hunter` repository's `trend2` branch as a reference only. The old repository and its data were not modified.
- Pairing repair: `DeviceTokenVault.save` now returns the result of a synchronous `SharedPreferences.commit()`, so the pairing flow can detect persistence failure before showing a successful connection. Added a session token guard to prevent the explicit pairing sync from racing the automatic startup/tab sync. Retry continues to use the saved device token, not the single-use pairing code.
- Saved-link repair: added a store picker directly inside the saved-links panel; selected store persists. One URL per line remains supported, with trusted host validation, safe HTTPS normalization for bare hosts/standard HTTP input, partial-save error retention, and local-first persistence.
- Offline search repair: scanner batches are still durably written to the local outbox before acknowledgement. The Offers panel now displays those local pending products without a server, merges them with remote listings after pairing, avoids duplicate listing IDs, and retains local results if remote refresh fails. Local pending batch read limit is now 10, matching the bounded session maximum.
- Night mode repair: replaced the WebView engine inversion with a scoped `<html>` root class and CSS approach modeled on the working Trend2 browser mode. This applies to SPA-added elements and explicitly preserves product image/video/canvas/SVG colors.
- Encrypted backup repair: export now includes browser preferences and selected store in addition to local links/cursors/batches, store settings, panel settings and browser logs. Restore handles JSON floating-point values (the JSON parser returns `Double` for saved dimensions), restores in-memory panel dimensions and browser toggles, and reloads the saved URL.
- Added/updated regression contracts and JVM tests for the Trend2 night-mode script, link parsing, backup crypto, pairing token durability, sync race prevention, store picker, and offline result visibility.
- Verified code commit: `acaf45d5fe067734aae92edc88714dd98012584d`. GitHub Actions run `50646672497`: source/contract verification PASS; Worker/server package PASS; Android `:app:testDebugUnitTest` PASS; `:app:assembleDebug` PASS; APK package metadata and v2 signature PASS.
- APK artifact `17374193706`; source artifact `17374610824`; server artifact `17374770180`. APK SHA-256: `31754fbc6c4ea514f21137976b76eeb7d614e24359fe94d2ca3cc1271f1799e2`.
- Important install compatibility note: the new APK's debug signing certificate differs from the previous debug APK (`6ae241188d467f71d2f4ff357b3aab21fc3558e7a97c001c7562616e76bdd3bd` vs `0e897521394fdd2c4f5882c4afdfa4c406e613333ad9a67565d894961eec9ce1`). Android will reject an in-place update of the old `com.trend2.app` debug install. Do not uninstall the old app before its data is safely exported. A persistent release keystore is not configured in GitHub secrets.
- NOT RUN: real handset interaction/WebView tests; Android document-picker save/restore on a physical device; Cloudflare Staging deployment and remote D1 migration; real Telegram webhook/device E2E. These require a connected Android device and authorized Cloudflare/Telegram staging credentials. No scheduled or 24/7 scanning was enabled; Amazon and other unapproved stores remain disabled.


## 2026-12-20 — Trendyol scanner extraction hardening, diagnostics and compact branding

- Reworked the visible-page runner to deduplicate product anchors by product ID, select the best product-specific ancestor card, and look for current/original prices through both known selectors and bounded currency-bearing fallback nodes.
- Card extraction now returns explicit reasons. Late-loading cards receive up to five backoff retries across separate DOM passes; final failures include a bounded sample of product IDs and reason codes.
- Fixed batch-loss behavior: product buffers are removed only after the native Android bridge acknowledges local-first persistence. An upload failure halts page navigation and reports unsaved products.
- Worker stores rejection details for batches with zero accepted products and includes bounded rejection examples/parse diagnostics in event history.
- Added D1 migration 0006 and structured per-device scan diagnostics (extracted, card/price failures, unknown discount, duplicate anchors and upload failures). Telegram status view displays these counters.
- Health reporting now distinguishes the visible Android scanner from a server-side runner: androidVisiblePageScanner=true, scannerRunner=false, scannerConfigured=false.
- Reduced Android / Telegram control-center typography and spacing. Added an adaptive Trend2 Next launcher icon; application ID remains com.trend2.app, distinct from legacy com.trendyolhunter.app.
- Latest source branch head is being reconciled with the current main; final CI and APK build status must be refreshed before delivery. Physical device, live Trendyol DOM, Worker/D1 and Telegram E2E verification remain NOT RUN.


## 2026-12-20 — Saved-link once/continuous cycle

- Saved-link advancement now accepts the currently visible search URL, matching saved links while ignoring Trendyol page-number/tracking query noise. This prevents manual or automatic next-link actions from immediately reopening the same saved link.
- After PAGE_END_CONFIRMED and only when all product batches were acknowledged, Android advances to the next enabled saved search URL and restarts the visible-page scanner after navigation.
- Once mode stops when the saved-link cursor wraps. Continuous mode observes scanIntervalMinutes between full cycles. Budget exits, challenge, hidden page, user stop and upload failure do not advance links.
- This is an Android foreground cycle, not a server queue, scheduled Worker or 24/7 background service. Physical-device sequence and pause/stop behavior still require live verification.

## 2026-12-21 — Saved-link advancement requires confirmed page end

- Audited the saved-link cycle against its documented safety rule and found a mismatch: Android advanced the saved-link cursor after `SCROLL_BUDGET_REACHED` and `TIME_BUDGET_REACHED`, even though these exits do not prove that the current page was fully scanned.
- Tightened the advancement gate to `PAGE_END_CONFIRMED` only, while retaining both safeguards: zero unacknowledged uploads and zero pending extraction retries.
- Scroll/time budget exits, hidden pages, challenges, manual/remote stops, host changes and upload failures now leave the saved-link cursor on the current link for a later retry.
- Updated Android and focused scanner contract tests to prevent reintroducing budget-based advancement.
- Physical-device navigation and retry behavior remain NOT RUN; CI must pass on this exact commit before the APK is considered verified.

## 2026-12-21 — Streaming backup CI failures and export-state fix

- Investigated two repeated Android contract failures on the offers/history/images/notifications branch. The checks still expected the pre-Room JSON snapshot API and old pending-envelope variable, while the implementation had moved to Room-backed streaming JSON.
- Updated the contracts to assert the actual streaming path (`LocalFirstStore.writeSnapshotJson(JsonWriter)`), its local-only availability when unpaired, and the new pending metadata cleanup on Storage Access Framework cancellation.
- Found and fixed a real lifecycle issue during the audit: the export callback had not set `backupBusy` for the actual asynchronous stream encryption/write phase. The UI now stays busy while the encrypted file is being written and clears the state in a `finally` block on success or failure, preventing overlapping exports.
- This change is source-level only until the refreshed CI run completes. Room migration/restore and large-backup behavior still require device testing; do not infer physical-device verification from CI.


## 2026-12-21 — Feature integration validation path

- Added the saved-link development branch to the GitHub Actions pull-request base filter so a draft integration PR can validate Room-backed offers/history/images/notifications against the canonical saved-link branch before any integration.
- The feature branch remains separate and PR #3 remains a draft to main. The intended integration target is `fix/saved-link-scan-retry-cycle`; no merge to `main` is authorized by this work.
- Integration stays draft until feature-branch CI, the Android Gradle test/APK build, and the target-branch PR checks complete successfully. Merge conflicts or overlapping scanner changes must be resolved and re-tested before any merge.

## 2026-12-21 — Kotlin compile blocker in MainActivity

- The first Gradle/KSP run exposed a pre-existing unmatched block-comment terminator (`*/`) at the end of the local listing merge helper. The file contained no corresponding block-comment opening.
- Removed the stray terminator on the integration branch. This is a source syntax fix, not yet a successful compile; the integration PR CI must verify KSP, unit tests and APK assembly on the exact resulting commit.

## 2026-12-21 — Room legacy cache migration Kotlin compile fix

- The merged PR #2 + PR #3 Android build exposed a Kotlin compile error in the legacy SharedPreferences cache import loop: `cacheRows` is a Map, but the code invoked `forEachIndexed` on the Map and destructured a pair, which prevented Kotlin from resolving lambda types. Its early-return label also targeted a non-existent `forEach` lambda.
- Changed the loop to iterate explicitly over `cacheRows.entries`, reading `entry.key` and `entry.value`, and corrected the early return to `return@forEachIndexed`.
- Added a static contract for the exact iteration and return-label pattern. Rebuild and the Room migration tests are still required; no APK is approved from this source fix alone.

## 2026-12-21 — PR #2 + PR #3 integrated build verified

- Repository: `abosaeeddarya2-cmd/Trend2-Next`.
- PR #2 remains open against `main`: head `fix/saved-link-scan-retry-cycle` at `075792aedba3ae54c65446827cca71080b54ef8c`.
- PR #3 remains open as Draft against the PR #2 branch: head `fix/2026-12-21-offers-history-images-notifications` at `b1f8b273fd37b988c25260da9f30f7431dbf6116`.
- Compare confirmed PR #3 is not behind PR #2 (`behind_by=0`), and the merge base is exactly the PR #2 head. Neither PR has been merged into `main`.
- GitHub Actions tested merge commit `2223c4159a6a6a8481c67da297b638718d175d61`; its parents are PR #2 head `075792aedba3ae54c65446827cca71080b54ef8c` and PR #3 head `b1f8b273fd37b988c25260da9f30f7431dbf6116`. Its tree `6858da0ab88e6ae5950e67d71d54b1af8a995c0c` equals the PR #3 head tree. This verifies the APK contains both development layers in the intended order.
- Workflow run `50843491741` completed successfully: source/contract verification, Android debug APK build, and source/Cloudflare package creation all succeeded.
- Tests: 116/116 Node tests passed (0 failed); SQLite migration verification passed (v7→v8→v9 plus related data/constraint checks); Android static contracts 190/190 passed; Control Center contracts 91/91 passed; ops/deployment configuration check passed.
- Android Gradle task `:app:testDebugUnitTest :app:assembleDebug` completed with `BUILD SUCCESSFUL`. APK identity is `com.trend2.app`, versionName `0.2.2`, versionCode `4`. APK Signature Scheme v2 verification passed; SHA-256 file generated and uploaded.
- APK artifact ID: `17456372025`; source artifact ID: `17457095101`; Worker/server artifact ID: `17455607519`.
- APK SHA-256: `06e40780098acc29bc28e4efb759f932003c06fe5bf0e07651a33e7e846a2f53`.
- Inner source archive SHA-256: `e1e703ead6fa700c506a3e5f7e401090006b3407ad5df522dc247ec33a81c3f5`.
- Inner Worker package SHA-256: `983e4af8848a8bef0a5fddf3e8fe1c315634871573b9098f669107c9f7817aa6`.
- The APK is a Debug build signed with the CI debug key, not a persistent production/release signature. It may not update an existing `com.trend2.app` install signed with a different key. Export the app's local data before uninstalling/reinstalling. The signed-release workflow requires the owner's persistent keystore and GitHub release secrets; no such secrets were supplied or used.
- Physical handset interaction, live Trendyol DOM, battery/Doze/long-run behavior, Cloudflare Staging deployment and remote D1 migrations, and live Telegram webhook/delivery remain NOT RUN. The Worker remains a control-plane/API foundation; it does not browse stores or run 24/7 retailer scans. Android scanning is foreground/visible-page only; background WorkManager delivers already-extracted outbox batches.
- Do not treat this build as a physical-device or production deployment PASS.



## 2026-12-21 — Canonical consolidation branch and legacy image-gate port

- Created `integration/parent-trend2-next-dev2-dev3-legacy-port-2026-12-21` from the latest PR #3 head `0fc4a3d46700bb51cb91d4db7b8d5c2a7b2d0647`. Since PR #3 is stacked on PR #2, this integration branch carries the #2 → #3 sequence and the earlier visible-page scanner foundation.
- Kept the legacy repository/branch unchanged. `docs/PROJECT_CONSOLIDATION.md` now defines Trend2 Next as the target and records which old capabilities are retained, replaced, gated or still pending.
- Ported a document-start Trendyol image gate to defer HTTPS product images from `dsmcdn.com` until a product passes the configured threshold. The Android runner releases one image per matched card; the gate has a 500-image per-page bound. Non-product hosts are left alone.
- Wired the per-store `imageAfterMatch` setting into manual, auto-cycle and Telegram-started visible scans. If the setting is false, product images remain deferred. The personal-library server image worker remains a separate unpublished feature.
- Added Node runtime coverage for matched-image deferral, release, CDN scope and markup rewriting, plus Android static contract checks.
- CI for this exact integration head and Android Gradle/APK packaging has not yet been run. Device/WebView image behavior, legacy Room v4 import, backup/restore, live Worker/Telegram and other-retailer adapters remain unverified.
- Do not archive/delete the old `trend2` repository or its branches until the legacy importer and phone acceptance gates in `docs/PROJECT_CONSOLIDATION.md` pass.


## 2026-12-21 — Consolidation PR #7 merged into canonical main

- Merged PR #7, `Consolidate Trend2 Next main with development #2/#3 and selected legacy ports`, into `main`.
- Merge commit: `22f652d8d4adde4eefa9203e3bcd634ee5978199`; PR head: `843c5258a771928f7464708862aadabb845088d8`.
- This mainline preserves the intended chain: visible-page scanner foundation → development #2 saved-link retry/cycle safety → development #3 Room products/offers/history/notifications/backup → selected legacy image-gate port.
- Exact-head GitHub Actions run `50863521075` succeeded for all jobs: source/contract verification; Android Gradle unit tests + debug APK assembly + package/signature/checksum verification; source and Cloudflare Worker artifact packaging.
- JavaScript suite: 120/120 passed. Android static contract checks passed. Dedicated matched-image-gate tests passed after fixing cross-test DOM prototype isolation and picture srcset restoration.
- APK artifact `17465042115`; SHA-256 `32482844ce3b06b4c2012eb4a9c0d960318fb5daa0c0de106b0137e24bbd696a`.
- Source artifact `17465815322`; Worker package artifact `17463129846`.
- Old `Trendyol-Hunter` repository and `trend2` branch are retained. No source branch or data was deleted. Legacy Room v4 / `.thbackup` importer, physical-device UI/WebView tests, handset backup/restore, live Cloudflare staging and live Telegram E2E are still NOT RUN.
- Debug APK signing is CI-debug only; no persistent release keystore was used. APK has not been installed on a physical phone as part of CI. Worker ZIP was built but production Worker/D1/Queue was not deployed.
- Continue new work from `abosaeeddarya2-cmd/Trend2-Next` branch `main`. Do not resume feature development on the old repository; consult its `trend2` branch only for legacy behavior/data migration.


## 2026-12-21 — PR #8: recent-offers filter and compact Android offers panel

- User-reported behavior: the Android Offers tab's `الجديدة` list showed all discovered products; filter labels and product actions became unreadable/awkward to tap when the floating panel was narrowed.
- Root cause: `new` requested the same active server page as `active` and relied on a client-only filter after cache/remote/local list merging. It did not constrain the server query or keyset pagination. The 5 filter buttons also shared one narrow row, while the overlay font scale was reduced to 74%.
- Added an optional owner-scoped `discoveredAfter` parameter to `GET /api/v1/my-products`. The Worker validates and normalizes the instant; the D1 query applies `l.first_seen_at >= ?` before pagination. Requests for other list modes omit the optional field, preserving the existing API options contract.
- Android "new" now pins a 24-hour cutoff at filter selection and keeps it through refresh and subsequent cursor pages. Local/cache fallback rows use the same cutoff. The filter accepts ISO UTC/offset and legacy epoch second/millisecond timestamps; missing or malformed timestamps fail closed and are not classified as new.
- Reflowed filter controls into two responsive rows with zero minimum button width, stable touch height and compact single-line labels. Narrow product actions now have bounded touch targets and ellipsized labels. Overlay font scale raised from 74% to 90% of the device font scale. Archive state updates now require an acknowledged successful API result.
- Added Android unit coverage for recent timestamp boundaries and legacy timestamp formats, Worker repository SQL/pagination tests, API route contract tests and Android static UI/filter contracts.
- Merged PR #8: https://github.com/abosaeeddarya2-cmd/Trend2-Next/pull/8
- Merge commit: `a2d6d0d29b2259b168458ed485a871e4aecb7acb`; tested PR head: `9b4c45e406a6450a24e0a699d99d6c0cedf55e69`.
- Exact-head GitHub Actions run `50873928255` succeeded: Node/Worker tests 123/123; Android static contracts 200/200; Control Center contracts 91/91; SQLite migration and ops configuration checks passed; Android Gradle unit tests and debug APK assembly/signature/checksum passed; source and Worker packages were generated.
- APK artifact: `17469668080`; package `com.trend2.app`, version `0.2.2 (4)`; SHA-256 `3bf0d8c7c4a73ef8d2d145fb9b37180c00155ceebce4dba1b4aba8ea5f4b35de`.
- Source artifact: `17469109164`; Worker artifact: `17470201101`.
- The APK remains a CI Debug-signed build. It has not been installed/touched on a physical handset in this run; the compact layout and actions still need phone acceptance. The Worker package was built but not deployed to live D1. The supplied diagnostics had no scanner events; its Trendyol page-fragment errors were not used as proof of this filter/UI defect.

## 2026-12-21 — Android discovery notifications and repeat price-drop offers

- User-reported issues: the Android phone did not notify when a product was first found; the `الجديدة` list also treated ordinary price updates as new activity and did not bring back a previously seen product after its price rose and later fell again.
- Added a durable first-insert signal to the Room scan-batch transaction. `newProducts` contains only products whose canonical local offer key did not exist before that batch; repeated anchors, later price updates and duplicate batches do not create another first-discovery event.
- Added immediate Android notifications after the Room commit. When notification permission or the notification channel is blocked, new discoveries are queued locally and are flushed after permission is granted or the app is opened. Turning notifications off discards queued alerts.
- Added a one-time Worker notification check after a successful server batch upload. The periodic server poll remains a fallback for remote events; it does not run a store scanner and Android may defer it under battery/background policies.
- Removed generic `latestPriceChangedAt` from the phone-notification trigger. Ordinary increases and price edits no longer trigger alerts. Server-poll notifications now require a never-before-seen `firstSeenAt` after the checkpoint or a second-or-later `PRICE_DROP` alert. The checkpoint is not advanced when qualifying events exist but Android notification permission/channel is unavailable, so they can be retried.
- Prevented duplicate phone notices between immediate Room insertion and the server poll by tracking listing keys already notified locally until the poll checkpoint completes. A separate repeat-drop event remains eligible even for the same listing.
- Changed the `الجديدة` list semantics to include either (a) products first discovered within the selected 24-hour window, or (b) older products with a recorded cycle-2+ `PRICE_DROP` event within the same window. A normal price rise/update, first alert cycle, advertised-discount event, or old repeat-drop event does not qualify.
- Worker SQL applies the first-discovery-or-repeat-drop predicate before cursor pagination, and exposes `latestAlertAt`, `latestAlertCycleNumber`, and `latestAlertType` for the Android list. The existing API parameter name `discoveredAfter` is retained for compatibility.
- Existing alert-cycle defaults remain a confirmed 2% rise to re-arm and a further confirmed 2% fall from the peak, subject to the store's configured price-drop qualification. No notification is generated merely because a price changed.
- Android default build version advanced to `0.2.3` / versionCode `5`.
- Local verification on this source snapshot: Node/Worker tests **123/123 PASS**; SQLite/D1 migration validation PASS (v7→v8→v9); Android static contracts **206/206 PASS**; Android store catalog check PASS; ops config PASS; Control Center contracts **91/91 PASS**. Full verification's combined command hit the execution timeout during the Android static-contract phase, which was then run independently and passed.
- GitHub CI must still run on the exact PR head, including Android Gradle unit tests and debug APK build/signature verification. No physical-device notification permission/channel test, Android battery/Doze test, live Cloudflare D1 deployment, or live Telegram/Worker end-to-end delivery is claimed.


## 2026-12-21 — Product images, discount details, launcher widget and fresh-search offers

- User-reported issues: product images were missing from offers and Android notifications; the launcher widget did not show found products; product cards/notifications showed only the new price without an obvious discount badge and old price; the `الجديدة` list carried earlier offers into a later search.
- Added `Trend2ProductImages`, a shared Android image loader used by Compose product cards, launcher widget and phone notifications. It follows only a bounded number of redirects, revalidates every redirected host against HTTPS Trendyol/Dsmcdn allowlists, enforces a 2 MiB response ceiling, accepts Android-decodable JPEG/PNG/WebP and downsamples/caches decoded bitmaps. This replaces the previous offer-thumbnail loader that categorically rejected CDN redirects.
- Increased offer-card product images from 76 dp to 112 dp and changed them to fit the product image without cropping. Product cards now place a prominent discount badge beside the larger image and show the new price plus a prior/reference price where that value is available.
- Expanded the Room first-discovery payload to carry the product image URL, product URL, reference/previous price and calculated/advertised discount fields. Without these fields the notification component had no data from which to render an image or price pair.
- Changed Android discovery notifications to a grouped set: each discovered product has its own notification with discount percentage and old-to-new price; its expanded Big Picture version is updated asynchronously when the product image finishes loading. The group summary retains the discovered-product count and short summaries.
- Updated the launcher widget snapshot to include image URLs, discount percentage, old/reference price and current price. It no longer drops locally found but not-yet-synced products solely because `latestConfirmed` is false. The widget downloads images through the same bounded loader and displays a larger thumbnail, discount badge, current price and prior price. Widget refresh is requested immediately after each locally committed scan batch.
- Fixed stale `الجديدة` results across searches by recording a persistent `new_since_millis` epoch when a new manual scan, Telegram `scan_start`, saved-link cycle, or subsequent continuous cycle begins. The list uses that epoch as its `discoveredAfter`/local filter cutoff; results from earlier scans are excluded, while a second-or-later confirmed `PRICE_DROP` recorded after the new cutoff remains eligible. The epoch is retained across app restarts.
- Added a regression test to `PersonalProductFiltersTest` for switching from one search epoch to the next. Updated Android and Control Center static contracts to verify the new image, notification, widget and scan-epoch behavior rather than the old confirmed-only widget/thumbnail expectations.
- Local verification after these changes: Node/Worker tests **123/123 PASS**; `npm run check` PASS; ops configuration PASS; SQLite migration validation PASS; Android static contracts **210/210 PASS**; Control Center contracts **91/91 PASS**.
- This source snapshot was extracted from canonical `main` at `1e87e043d8e11691ee4d5cfdc12eff1eac67b49f`. The Android Gradle wrapper/build is not available in this local source bundle, so Kotlin compilation, Gradle unit tests and APK assembly have **not** been run locally. These changes must be validated by GitHub Actions on the exact commit before an APK is considered build-approved.
- Physical handset display of CDN images, each notification's Big Picture rendering, widget resize/layout on the launcher, and new-search behavior with live Trendyol scans remain **NOT RUN**. The previous continuity file also records that live Cloudflare Worker/D1 deployment was not completed; this work has not deployed Worker/D1 either.
- Next step: inspect the exact-head CI including Android Gradle unit tests and debug APK assembly, fix any compile/test failures, then provide the generated APK and arrange handset acceptance checks. Do not claim phone or Cloudflare verification without doing it.


- CI follow-up: the PR-focused runner contract had an outdated assertion expecting 10 scroll steps / 120 seconds, while the current scanner and existing requirements intentionally use a bounded maximum of 50 scroll steps / 10 minutes. Updated only that stale contract to assert the actual current bounds; no scanner runtime behavior or total-product cap was changed.

- Offline behavior refinement: after each durable Room scan-batch insert, the `الجديدة` tab now refreshes immediately from local Room rows filtered by the persisted current scan epoch, before any server acknowledgement. Earlier local rows remain excluded. This keeps first discoveries visible even when the phone has no live server connection.

- First Android Gradle validation found one Kotlin compile error: `defaultWeight` was imported as a package-level extension, but in Glance 1.1.1 it is a RowScope member extension. Removed the invalid import; the existing call remains inside the Row content scope. The previous run failed only at this compilation step; APK verification/upload were skipped. A new exact-head CI run is required to validate the correction.

## 2026-12-21 — PR #12 follow-up: New tab refresh paths and CI contract correction

- Fixed additional view refresh paths that could restore the Active list while the New tab was selected: loading more cursor/local pages, toggling favorites, archiving/restoring, initial device pairing sync and retry sync now all apply the persisted owner-first-seen/confirmed-repeat-drop filter.
- New tab clears old Active rows immediately before requesting its own results; if no products qualify it remains empty with an explicit message that Active products belong in the Active tab.
- Reinstated preservation of server-only alert-cycle metadata in local/remote merges so second-cycle PRICE_DROP rows remain eligible and local offline records do not erase server alert state.
- Added static contracts for the pagination and mutation/synchronization refresh paths.

- Final offline fallback audit: both initial pairing and retry pairing previously assigned all local Room active rows before server sync. Those two assignments now also pass through the strict New filter, so a failed server request cannot repopulate the New tab with the Active list.
- Further New-tab view paths audited and corrected: load-more pagination, favorite changes, archive/restore actions, initial pairing and retry pairing. Every resulting list is filtered with the same persisted search epoch before it can replace the screen rows.

- Android CI found three unit tests that used `JSONObject.put()` in the local JVM test process; the Android JSON stub throws `RuntimeException` when its methods are called outside an Android runtime. The price resolver was split into pure numeric functions plus thin JSONObject adapters. The New-list test now verifies the same timestamp predicate using primitive input values, and does not instantiate Android JSON objects. This preserves runtime UI behavior while making the tests deterministic.


## 2026-12-22 — إصلاح دقة السعر وتقليل حمل WebView (0.2.15)

- أضيفت معالجة أكثر تحفظًا لاستخراج الأسعار: محددات السعر الحالي أصبحت أضيق، وعند غياب المحدد الصريح لا يُختار أدنى رقم عشوائيًا؛ تُزال القيم المكررة وتُفضّل إشارات سعر البيع، ويستخدم الوسيط الأدنى عند تعدد القيم غير الموسومة.
- أضيفت أدلة تشخيصية للسعر الحالي والسابق والمرشحين.
- شارة الخصم التي تختلف عن النسبة الحسابية المستخرجة من زوج السعر بأكثر من نقطة مئوية تُرفض، ويُعتمد الحساب من زوج السعر بدل شارة متناقضة مثل 98% مع سعر 149.99/599.99.
- شارات النسب المتعارضة لا تُختار وفق أكبر رقم. وخُفّض عدد عناصر fallback التي يفحصها قارئ الخصم وأزيلت قراءات CSS pseudo-style المتكررة.
- حدود البطاقات تُفحص عبر محددات حاويات معروفة ثم fallback محدود. يعاد استخدام روابط البطاقات المعروفة، وتحذف المراجع بعد اكتمال/رفض المنتج، مع فواصل تعاونية دورية لتقليل احتكار واجهة WebView.
- خُففت سرعة الفحص القصوى لتقليل الضغط الحراري، مع الإبقاء على حدود وقت/تمرير الصفحة وعدم إضافة حد إجمالي صغير لعدد المنتجات.
- WebView لم يعد يحمل صور المنتجات: `loadsImagesAutomatically=false` و`blockNetworkImage=true`، وتمت إزالة حقن image-gate وإعداد imageAfterMatch من مسارات الفحص. ما زالت روابط الصور تُستخرج من خصائص DOM، بينما التحميل الفعلي للصور في لوحة التحكم والعروض يستمر عبر محمّل الصور الأصلي في Android.
- أضيفت/حُدّثت اختبارات الانحدار للأسعار المتعددة، تعارض شارة الخصم مع زوج السعر، النسب المتعارضة، وروابط الصور المؤجلة. عينات اختبارات الخصم القديمة التي كانت تحتوي أزواج أسعار غير متوافقة مع نسب الشارات جرى تصحيحها لتصبح بيانات الاختبار متسقة.
- الإصدار المستهدف: `0.2.15`, versionCode `17`.
- الوثيقة التفصيلية: `docs/PRICE_AND_WEBVIEW_PERFORMANCE_FIX_2026-12-22.md`.
- حالة CI للإصدار الحالي: لا تعتمد APK قبل نجاح workflow على أحدث commit. اختبار الجهاز الفعلي (الحرارة، السلاسة، ظهور الصور في العروض) لم يحدث بعد. PR #15 ما زال مفتوحًا وغير مدمج.


## CI итог — workflow #546 (2026-12-22)

- Run: https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/51132197452
- Head commit: `32852a0a41f3c1797a2f5cb793c0f2a3a1ba0dfa`.
- Source and contract verification: SUCCESS.
- Source and Cloudflare server packages: SUCCESS.
- Android debug APK build: SUCCESS.
- CI verified package `com.trend2.app`, versionCode `17`, versionName `0.2.15`.
- APK signature: APK Signature Scheme v2 verified, one signer.
- APK SHA-256: `0b95393dfae784ea3a2af59f9c6b8059902ac8ea65a3788deded3aa3bcea02b2`.
- APK, complete source archive, and Worker/Server archive artifacts were downloaded and checked for existence.
- Important package boundary: the included Worker delivery manifest explicitly calls the Worker a control-plane foundation and states live store scanning is not implemented. The ZIP contains no API/bot tokens, D1 IDs, or signing keystores. Do not describe this as a full deployed live scanning backend.
- Device-level thermal/smoothness and live Trendyol DOM acceptance remain untested. PR #15 remains open and unmerged.

## 2026-12-22 — تثبيت تبويبات لوحة التحكم وتصنيف تشخيصات WebView (0.2.17)

### إصلاح واجهة لوحة التحكم
- نقل شريط تبويبات لوحة التحكم السبعة (التحكم، الروابط، العروض، المراقبة، المزيد، النسخ، المتاجر) خارج عمود التمرير العمودي.
- بقي شريط التبويبات ثابتًا داخل اللوحة أسفل شريط عنوان Trend2، بينما تتحرك محتويات التبويب المختار فقط.
- عُدّل الفراغ العلوي لمنطقة المحتوى القابلة للتمرير إلى 133dp كي لا تبدأ العناصر خلف شريط التبويبات الثابت.
- لا يزال شريط التبويبات قابلًا للتمرير أفقيًا عند ضيق عرض اللوحة؛ المقصود تثبيته رأسيًا، وليس إلغاء تمريره أفقيًا.
- لم تتغير وظيفة تحريك اللوحة أو تغيير حجمها من الزوايا.

### تحليل سجلات المستخدم (الإصدار المرسل 0.2.16)
- تحذيرات A preload ... not used because image loading is disabled متوقعة لأن WebView يمنع تنزيل صور صفحة Trendyol عمدًا عبر loadsImagesAutomatically=false وblockNetworkImage=true. هذه ليست أخطاء ماسح، ولم يتم تمكين صور صفحة المتجر مجددًا.
- تحذيرات [i18n] ICU format failed ... falling back to simple interpolation صادرة من حزمة Trendyol التركية وتذكر الرجوع إلى تنسيق أبسط؛ لا تشير وحدها إلى فشل استخراج المنتج.
- رسائل WithKBT وMergen getKBT failed: TypeError: Failed to fetch صادرة من اتصال/خدمة خارجية داخل موقع Trendyol. لا يثبت السجل أنها عطلت المسح؛ الصفحة أكملت التحميل وأظهرت أحداث تهيئة الماسح. لا يمكن إصلاح نقطة النهاية الخارجية من كود Trend2.
- رسائل Props of sd-basket-highlight... وweb-navigation-account-menu... تشير إلى أن أجزاء اختيارية من صفحة Trendyol لم تقدم خصائصها في القالب الحالي.
- تحذيرات [Puzzle] Dependency ... not found وMeta Pixel invalid parameter format for currency تخص مكونات/تتبع الموقع الخارجية وليست أخطاء في كود الماسح.
- ضجيج التكرار كان يزداد برسائل كل 100 أو 10 تكرارات خلال دقيقة. تم تعديل BrowserConsoleDeduper لتسجيل الرسالة الأولى فقط خلال نافذة 60 ثانية، ثم إضافة عدد التكرارات عند ظهور الرسالة مجددًا بعد انتهاء النافذة.
- تمت إضافة فلترة للتحذيرات المعروفة الناتجة مباشرة عن حظر صور المتجر وعن fallback الخاص بترجمة Trendyol، مع إبقاء رسائل الموقع الخارجية غير الحرجة في قسم منفصل بدل احتسابها كأخطاء في محرك Trend2.
- أخطاء تحميل المستند الرئيسي، وأخطاء الماسح نفسه، ومشكلات الحفظ والمزامنة تبقى ضمن سجل الأخطاء العادي ولا تُخفى بهذه الفلاتر.

### الإصدار والحالة
- الإصدار المستهدف: 0.2.17, versionCode 19.
- الملفات المعدلة: MainActivity.kt, build.gradle.kts, tools/verify_android_contracts.py.
- CI على أحدث commit مطلوب قبل تسليم APK. لم يتم اختبار تثبيت/لمس/تمرير فعلي على الهاتف.
- PR #15 ما زال الفرع العامل؛ لا يُعد التغيير مدمجًا في main ما لم تؤكد GitHub حالة الدمج.

### تثبيت أدوات تبويب العروض أيضًا
- بعد مطابقة الواجهة مع السجل الذي أرسله المستخدم، نُقلت عناصر «نطاق الخصم» و«فرز العروض» والعدد المعروض من عمود التمرير إلى شريط ثابت خاص بتبويب العروض.
- قائمة المنتجات فقط تبقى قابلة للتمرير. عُدّل هامش بداية محتوى العروض إلى 235dp لإبقاء منطقة النتائج أسفل شريط الفلاتر الثابت.
- نُقلت حالتا القائمة المفلترة والعدد المعروض إلى نطاق تركيب Android مشترك حتى تقرأهما أدوات الفلترة الثابتة وقائمة المنتجات دون تكرار الحالة.

- إضافة لاحقة بعد مراجعة سجلات 0.2.16: يجري الآن استبعاد تحذيرات preload/ICU المعروفة من السجلات القديمة المحفوظة عند تحميلها، ومن شاشة السجلات، ومن ملف JSON المُصدّر. لا تُمسح أخطاء التطبيق الحقيقية أو رسائل فشل الصفحة الرئيسية أو أحداث الماسح.


## 2026-12-23 — تشغيل البحث الفعلي في الخلفية (Android 0.2.23)

- تم استبدال العامل الشكلي `BACKGROUND_SOURCE_NOT_CONFIGURED` بعامل فعلي: `BackgroundSearchWorker.kt`. ينشئ WebView مستقلة في عملية الهاتف على Main Looper، ويظهر إشعار Android مستمرًا أثناء الفحص.
- أعاد استخدام محلل Trendyol نفسه `scanner/trendyol-runner.js`، مع خيار `backgroundMode` لا يوقف جلسة الفحص عندما تكون الصفحة مخفية. شرط الظهور ما زال مفروضًا على جلسات الفحص المرئي العادية.
- يحمّل كل تشغيل رابط Trendyol واحدًا من الروابط المحفوظة المفعّلة؛ ويحفظ موضع آخر رابط للفحص التالي. المدة القصوى 3 دقائق و120 خطوة تمرير لكل تشغيل، والفاصل الدوري 15 أو 30 أو 60 دقيقة عبر WorkManager.
- كل دفعة خلفية تحمل `mode=background_periodic` و`pageVisible=false` والفاصل المختار. Worker يقبل هذا النوع فقط من جهاز مقترن ومصادق عليه، وبفاصل من القيم 15/30/60؛ مسار `visible_page_manual` باقٍ كما كان.
- النتائج تحفظ أولًا باستخدام `LocalFirstStore.enqueueScanBatch` وRoom؛ يتم إصدار إشعار المنتج الجديد بعد الإدراج المحلي، وتُضاف الدفعات إلى مزامنة outbox الحالية نحو Cloudflare. لا يُفقد الاكتشاف المحلي عند انقطاع الخادم.
- تمت إضافة قفل تشغيل لمنع تداخل عاملين، وحالة/تشخيص محفوظ، وإيقاف لمدة ست ساعات بعد اكتشاف challenge/CAPTCHA أو 403/429. لا يوجد تجاوز CAPTCHA أو قيود الموقع.
- CI run `51301656193`: اختبارات المصدر والعقود PASS؛ حزمة المصدر والخادم PASS؛ بناء Android APK PASS؛ فحص metadata وتوقيع APK v2 PASS؛ SHA-256 ورفع artifact PASS.
- الإصدار: `com.trend2.app`، `0.2.23`، versionCode `25`. APK SHA-256: `ebb09fca2dcaa075a0841d0738d59f07738e5b768466b9c102891df8cecb7f20`.
- PR #15 لا يزال مفتوحًا وغير مدمج في main. لم يتم نشر Worker أو تطبيق migration على Cloudflare.
- اختبارات الهاتف الفعلي، فحص صفحة Trendyol الحية والتطبيق مغلق، Doze/البطارية والتشغيل الطويل، وCloudflare D1/Telegram الحي: NOT RUN. WorkManager best-effort وقد يؤخر Android التنفيذ عن توقيت 15/30/60 الدقيق؛ لا تُعد هذه الخدمة ضمان 24/7.



## 2026-12-23 — تصغير بطاقات العروض ذات العمودين والأربعة أعمدة (Android 0.2.24)

- أعيد ترتيب بطاقة العرض في شبكتي منتجين وأربعة منتجات: صورة المنتج تبقى العنصر البصري الرئيسي، ثم يأتي المتجر والخصم في صف واحد، والعنوان في سطرين كحد أقصى.
- جُمِع السعر الحالي والسعر السابق في شريط أفقي واحد، ووُضع تاريخ الاكتشاف وحالة المزامنة في صف موجز؛ أزيل تكرار تاريخ/حالة المنتج أسفل البطاقة.
- خُفّضت الهوامش والمسافات وأحجام خطوط معلومات شبكة العروض، وصُغّرت ارتفاعات أزرار فتح المنتج وسجل الأسعار والمفضلة والأرشفة والتنبيه في وضعي العمودين والأربعة أعمدة.
- بقيت بطاقة القائمة ذات العمود الواحد ومعلوماتها التفصيلية دون تغيير. لم تُحذف وظيفة فتح المنتج أو سجل الأسعار أو المفضلة أو الأرشفة أو التحكم بالتنبيه.
- أضيف تحقق ساكن يثبت وجود تخطيط البيانات المدمج وارتفاعات الأزرار المختصرة. إصدار البناء الافتراضي التالي 0.2.24 / versionCode 26.
- التحقق المحلي: فحوص JavaScript وعمليات الإعداد/قاعدة البيانات مرت بنجاح؛ مجموعة اختبارات Node تجاوزت مهلة التنفيذ الأولية قبل إكمالها، وسيعاد تشغيلها منفصلة. بناء Android الفعلي ومعاينة الواجهة على الهاتف لم يُنفذا محليًا، ويجب اعتماد نتيجة GitHub Actions ثم اختبار الحجم على الهاتف.
 
## 2026-12-23 — إصلاح صور عروض Trendyol والعودة إلى أعلى القائمة (0.2.24)

- السبب المرئي: محلل Trendyol كان يجمع صور `img` الأولى داخل البطاقة ويختار مرشح CDN بحسب عرض `mnresize` فقط؛ لم يكن يميز أصول الحملة مثل شارة `AVANTAJLI ÜRÜN` عن صورة السلعة.
- الإصلاح: حصر المرشحات في صور رابط المنتج أولًا، واستبعاد أصول الشارات/الحملات من بيانات DOM ومسار URL، واستعمال مصادر Image Gate المؤجلة، وترتيب صور المرشح بحسب المساحة ونسبة الأبعاد. تبقى صور CSS خلفية مسارًا احتياطيًا فقط عند عدم وجود صورة منتج من عناصر IMG.
- تمت إضافة رفض احترازي لأسماء ملفات badge/campaign/promo/avantaj/discount في سياسة الصور الأصلية، حتى لا تُحمّل هذه الملفات عند قراءة سجلات قديمة.
- إصلاح الفرز: أصبحت قائمة العروض تستخدم `LazyGridState` مشتركًا، وتعود إلى أول منتج عند فتح أداة الفرز أو عند تغيير الفرز أو نطاق الخصم أو نمط القائمة.
- تمت زيادة إصدار Android الافتراضي إلى `0.2.24` / versionCode `26`، وتحديث إصدار محرك JavaScript إلى `0.2.1` لتفعيل النسخة الجديدة عند إعادة الحقن.
- التحقق المحلي: `node --check` PASS؛ اختبارات محرك Trendyol المركزة `26/26 PASS`؛ فحوص Android الثابتة `298/298 PASS`. محاولة مجموعة Node الكاملة لم تكتمل ضمن مهلة التنفيذ؛ لم يُجرَ بناء Gradle محليًا لغياب Gradle/Android SDK في بيئة الفحص.
- بانتظار GitHub Actions لإثبات بناء APK واختبارات CI. لا يُعد ذلك إثباتًا بديلًا عن اختبار العرض على هاتف فعلي؛ يلزم التأكد من صورة منتج حقيقية من صفحة Trendyol مباشرة ومن عودة الفرز إلى أعلى القائمة.
 
## 2026-12-23 — إصلاح رجوع صور المنتجات في 0.2.25

- أثبت تشخيص الهاتف في 14:25 أن الفشل `NO_VALID_IMAGE_URL` مع `sources=0` و`attempted=0` يقع قبل التنزيل؛ بعض المنتجات (خصوصًا `product-card super-deal`) فقدت جميع مرشحات الصور أثناء الاستخراج.
- سبب التراجع في 0.2.24: فلتر الصور كان يفحص خصائص أربعة أسلاف لكل صورة، ويستبعد كلمات عامة مثل `discount` و`star` و`shipping` و`logo`. هذه الكلمات موجودة أيضًا في أصناف/بيانات البطاقة التجارية، فكان يستبعد صور المنتج الصحيحة. كما كان استبعاد عناوين URL واسعًا أكثر من المطلوب.
- الإصلاح في 0.2.25: العودة إلى تجميع صور البطاقة كلها كما في السلوك الأقدم، بما فيها الصور خارج رابط المنتج والصور ذات التحميل الكسول ومصادر CSS الخلفية؛ حصر رفض الشارة في خصائص الصورة نفسها وبأسماء واضحة مثل `product-badge` و`campaign-badge` و`avantajli-urun-badge`. أُزيلت كلمات عامة مثل logo/discount/star/shipping من قائمة الاستبعاد.
- سياسة Android لقبول روابط الصور أصبحت ترفض أسماء ملفات الشارات/اللافتات المحددة فقط، ولا تمنع صور المنتجات لمجرد أن اسم الملف يحتوي على `campaign` أو `logo`.
- أضيف اختبار JS لبطاقة أبويّة أصنافها `discount star shipping logo` مع وجود صورة منتج سليمة، واختبار Android يثبت السماح بصورة منتج اسم ملفها `campaign-logo-print-shirt.webp` مع استمرار رفض `campaign-badge.webp`.
- الإصدار المستهدف: `0.2.25` / versionCode `27`، محرك Trendyol `0.2.2`.
- بانتظار CI للبناء واختبارات الوحدة. لا يمكن اعتبار عرض الصور قد تأكد على الهاتف قبل تثبيت النسخة واختبار منتجات من صفحة Trendyol الحية.

- تحسين لاحق: تعرّف مرشحات الشارات يدعم الآن تهجئة التركية بالحروف `ı/ü` أيضًا (مثل `avantajlı ürün`)، من دون توسيع قواعد الاستبعاد إلى كلمات وصفية عامة. الإصدار لا يزال `0.2.25` / code 27.

- تم تدقيق المطابقة بعد أول تشغيل CI: إصلاح Unicode لوسم `avantajlı ürün` وتوحيد قيمة نسخة محرك JavaScript إلى `0.2.2` في واجهة الماسح والأحداث؛ أُعيد تحديث PR لتشغيل تحقق متزامن على الرأس الأخير.
 
## 2026-12-23 — إشعار حالة البحث المستمر والتحكم من درج الإشعارات (0.2.26)

- فحص التنفيذ الحالي قبل التعديل: `BackgroundSearchScheduler` يستخدم WorkManager الدوري بفواصل 15/30/60 دقيقة، و`BackgroundSearchWorker` ينشئ WebView مستقلة غير مرتبطة بواجهة MainActivity، ويعيد استخدام `scanner/trendyol-runner.js` ويحفظ الدفعات في `LocalFirstStore`. يتم التقدم من رابط Trendyol محفوظ إلى الرابط التالي. لا يثبت فحص الكود وحده تنفيذًا حقيقيًا على جهاز بعينه.
- أضيف إشعار حالة مستمر صغير وصامت منخفض الأهمية، يبقى بين دورات الفحص، ولا يُحذف تلقائيًا. النص المختصر يعرض الفحص/النتائج/الحفظ/موعد التشغيل المتوقع؛ وتفاصيل BigText عند التوسيع تعرض الحالة وآخر بحث وأعداد المنتجات والرابط والخطأ إن وجد.
- أضيف إجراء واحد إلى الإشعار يتبدل حسب الحالة: `بدء البحث` أو `إيقاف البحث`. يرسل PendingIntent إلى `BackgroundSearchControlReceiver` من دون تشغيل MainActivity. بدء البحث يفعّل الجدولة الدورية ويضع دورة فورية؛ الإيقاف يعطلها ويلغي العمل المجدول.
- أضيف استقبال `BOOT_COMPLETED` و`MY_PACKAGE_REPLACED` لإعادة تثبيت جدول WorkManager وتحديث الإشعار بعد إعادة تشغيل الهاتف أو تحديث التطبيق.
- الإشعار يعرض آخر وقت بدء/اكتمال، وعدد البطاقات المفحوصة، والنتائج المطابقة، والمنتجات المحفوظة، والموعد المتوقع للدورة التالية. يسجل العامل عنوان رابط البحث الحالي أيضًا. عند فشل أو اكتشاف CAPTCHA يظهر تحذير/حالة توقف مؤقت مع السبب؛ لا يوجد تجاوز للحماية.
- عند تفعيل البحث من واجهة التطبيق، يطلب Android 13+ إذن `POST_NOTIFICATIONS` تلقائيًا إن لم يكن ممنوحًا، ثم ينشر إشعار الحالة بعد الموافقة. رفض الإذن يمنع ظهوره في درج الإشعارات، وفق سلوك Android.
- تغيير تصميم التنفيذ: أُزيل استدعاء `setForeground/ForegroundInfo` من عامل الفحص الدوري، وأصبح عامل WorkManager العادي (deferrable) ينفذ الفحص المحدود حتى 150 ثانية مع مهلة 180 ثانية. إشعار الحالة العادي المستمر يُحدّث من تقدم العامل. هذا يتجنب استخدام `dataSync` foreground service في كل دورة ويقلل قيود بدء الخدمات وحد الست ساعات الخاص بـ Android 15. WorkManager يظل خاضعًا للشبكة وDoze وإدارة البطارية؛ الوقت المعروض تقديري وليس موعدًا مضمونًا.
- تم تسجيل مفاتيح `KEY_LAST_STARTED_AT` و`KEY_NEXT_RUN_AT` وتحديثهما عند بدء دورة البحث وتغيير الفاصل/التفعيل/اكتمال الفحص.
- أضيف مستقبل تحكم واختبارات وحدة لنص الإشعار المختصر وأسماء زر البدء/الإيقاف، وعقود تحقق static تغطي بقاء الإشعار، التوسيع، العدادات، الإجراء، الاستعادة بعد الإقلاع، واستخدام Worker دوري دون foreground service.
- الإصدار المستهدف: `0.2.26`, versionCode `28`. يلزم استكمال GitHub Actions وبناء APK والتحقق من التوقيع. لم يُنفذ اختبار هاتف فعلي بعد؛ يلزم اختبار الشاشة المغلقة والتأكد من إشعار درج النظام على الجهاز.
- النتيجة النهائية لـ GitHub Actions: Run `51344542918` (#677) = success لجميع الوظائف: Source and contract verification، Android debug APK build، Source and Cloudflare server packages. خطوة Android نجحت في `Build debug APK` و`Verify APK package metadata and signature` و`Generate APK checksum` و`Upload debug APK`.
- APK artifact ID: `17666733889`; الملف المستخرج `Trend2-Next-0.2.26-debug.apk`، حجمه `20,182,655` بايت. SHA-256: `8c678a948ee16b6bc404a4b58b1a681475935c5679c369ce3180682a7f7bb5f7`، وتم مطابقة ملف `.sha256` المستخرج مع بصمة الملف.
- قبول الجهاز الفعلي (ظهور الإشعار، زر Start/Stop من درج الإشعارات، تشغيل الشاشة المغلقة) ما زال مطلوبًا من المستخدم؛ CI لا يحاكي هاتفه. ملف APK Debug-signed؛ يجب تجربة التحديث فوق النسخة الموجودة أولًا وعدم حذف بياناتها عند تعارض التوقيع.

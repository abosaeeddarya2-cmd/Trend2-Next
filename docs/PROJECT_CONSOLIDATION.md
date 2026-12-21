# Trend2 Next — Project Consolidation Record

**Target repository:** `abosaeeddarya2-cmd/Trend2-Next`  
**Target branch:** `main`  
**Integration branch:** `integration/parent-trend2-next-dev2-dev3-legacy-port-2026-12-21`  
**Source development layer:** `fix/2026-12-21-offers-history-images-notifications` (PR #3), stacked on `fix/saved-link-scan-retry-cycle` (PR #2).  
**Legacy functional source:** `abosaeeddaryaa-tech/Trendyol-Hunter`, branch `trend2`.

## Consolidation decision

Trend2 Next is the single future application and repository. The older Trend2 branch is a read-only functional reference during migration, not a second runtime and not a base to copy wholesale. Deal Hunter V16 remains a separate project and is not part of this consolidation.

The integration branch was created from the latest PR #3 head. PR #3 is based on PR #2, and PR #2 contains the earlier visible-page Trendyol scanner foundation. This preserves the required sequence: scanner foundation → saved-link retry/cycle safety → Room product library/history/images/notifications and streaming backup.

No old repository, old branch, release artifact, database or backup is deleted by this consolidation branch.

## Development #2 and #3 carried forward

### Development #2 — saved-link scan reliability

- Retries delayed/lazy card extraction with bounded backoff.
- Exposes attempted, pending retry and extraction failure diagnostics.
- Starts from saved Trendyol search links and continues only after confirmed page completion.
- Keeps the safety gate for cursor advancement: confirmed end-of-page, no unacknowledged upload and no pending extraction retries.
- Supports once/continuous saved-link cycle behavior through the foreground Android workflow.
- Retains the earlier manual visible-page Trendyol runner, its price evidence parser, bounded batches and server ingestion contract.

### Development #3 — offers, history and personal data

- Room-backed local offer/product records and migration.
- Canonical offer identity and price-history data.
- Cursor pagination for personal products and price history.
- Bounded product thumbnail handling in the Android personal library.
- Optional local first-discovery / price-transition notifications.
- Durable scan outbox and WorkManager retry delivery for already-extracted scan batches.
- Streaming AES-GCM encrypted backup with busy/cancel handling and storage diagnostics.
- Home-screen widget and personal product views.

The integration branch inherits these features from the reviewed #2 → #3 chain; they are not copied as a second implementation.

## Useful legacy functionality and transfer decisions

| Legacy capability | Trend2 Next treatment | Decision |
|---|---|---|
| Trendyol price and discount parsing | Reimplemented in `packages/core/src/trendyol-parser.js` and the visible-page runner, with fixtures and strict unknown/conflicting-evidence handling | Use the Next implementation; do not duplicate the older parser |
| Trendyol visible-page extraction and saved-link continuation | Carried by the PR #1/#2 scanner foundation and the PR #2 retry/cursor safety layer | Keep as the single runtime |
| Ten scan-speed levels | Store schema exposes `speedLevel` 1–10; Android passes it to the runner | Retained |
| Multi-store links and per-store settings | Next store registry, validation and per-store Worker APIs | Retained in the newer model |
| Legacy matched-image loading guard | New document-start image gate defers Trendyol CDN product images until the product passes the selected threshold; it releases at most one image per matched card and 500 images per page | Ported as `scanner/image-gate.js`; other image hosts are not intercepted |
| Product library, price history and alert-cycle behavior | Room + Worker + PR #3 features | Retained in the newer data model |
| Legacy Telegram Reporter command path | Next's paired-device command API and Telegram Mini App are the target interface; only the implemented remote commands are exposed | Do not copy the older Worker wholesale; complete command parity as a separate milestone |
| Legacy Room v4 backup/database | Next has a distinct Room model and streaming backup format | Importer and reconciliation are still required before old user data can be retired |
| Amazon reader | Old reader remains permission/source gated; Next keeps Amazon disabled and without a scan-ready adapter | Do not activate or route through Trendyol's parser |
| Hepsiburada, Teknosa and MediaMarkt | Next store profiles remain browse/configuration-only until each has its own approved adapter | Do not claim scanning support |
| Foreground service / WakeLock | Next currently uses a visible-page scanner that pauses while the page is hidden | Not copied as a false 24/7 guarantee; background execution requires a separately tested design |

## Matched-image gate behavior

The document-start gate is injected only on Trendyol HTTPS origins. It intercepts only product-image URLs on `dsmcdn.com` and its subdomains, defers the image URL in memory, and leaves non-product and non-CDN images alone. Once the scanner has extracted a product and its threshold decision passes, the runner releases one image from that product card. With `imageAfterMatch=false`, the runner does not release deferred product images.

This feature controls images in the live Trendyol page. It does not imply that the separate server-side image-fetch worker for the personal product library is deployed.

## Mandatory remaining gates before the legacy project can be archived

1. Add a verified importer for the legacy Room v4 / `.thbackup` data and reconcile product counts, price observations, saved links, alert cycles and pending deliveries without replaying old sends.
2. Test the image gate on a real Trendyol page in Android WebView, including `src`, `srcset`, lazy markup, picture sources, page navigation and image counts.
3. Test saved-link progression on device: confirmed page end, interrupted upload, pending extraction retry, stop, reload and once/continuous mode.
4. Run the Android Gradle unit tests and build the APK for this exact integration head.
5. Install and exercise the APK on the user's phone; verify panel controls, browser lifecycle, screen-off behavior, data preservation and backup/restore.
6. Verify Telegram paired-device round trips and Cloudflare staging migrations/queues. Do not infer production readiness from unit tests.
7. Keep Amazon and all non-Trendyol automatic scanning disabled until separate approval, adapter, fixtures and live validation exist.

## Archive policy

Only after the above gates pass:
- make a durable source archive/tag of the legacy `trend2` branch and preserve its APK/backups;
- update the legacy repository README to point to Trend2 Next;
- archive redundant historical branches only after branch-by-branch comparison;
- do not delete the legacy repository or user data as part of the source-code merge.

## Validation language

- Source/contract test success is not a physical-device test.
- APK assembly is not proof the APK was installed or exercised.
- Debug signing is not production release signing.
- Worker source is not a deployed Worker; local migrations are not remote D1 migrations.
- A visible-page scan is not 24/7 background monitoring.

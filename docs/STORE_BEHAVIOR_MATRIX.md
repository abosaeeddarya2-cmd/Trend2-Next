# Store Behavior Matrix — Trend2 Next

Updated: 2026-12-22 — reflects PR #15 (open; not merged into `main`).

| Store | Profile | Current readiness | Adapter in source | Scanner mode | Remote sync / alerts | Remaining acceptance |
|---|---|---|---|---|---|---|
| Trendyol | Built-in | Foreground visible-page scan plus new Android WorkManager background scan; live device acceptance remains open | Shared `trendyol-runner.js` parser; background uses a dedicated Android WebView + Foreground Worker, no hidden WebView in the Activity | Manual visible scan and scheduled phone-owned scans at 15/30/60 minute WorkManager intervals (best-effort; Doze/OEM may delay); one saved URL per run; CAPTCHA/403/429 cooldown | Existing paired-device Worker batch-ingest path accepts visible and supported background modes; Room local-first, then Worker/Telegram sync | Physical handset scan with app closed, current live DOM selectors, Doze/battery/long-run tests, Cloudflare deployment and Telegram E2E |
| Amazon Türkiye | Built-in | `SOURCE_APPROVAL_REQUIRED` | Dedicated `scanner/engines/amazon-tr.js` adapter | `LOCAL_CAPTURE_ONLY`; manual foreground scan and saved-link cycle | Local Room storage only; no Worker upload or Telegram alert | Review permitted source and applicable site policies; verify real search/detail DOM, seller/offer identity, prices and images |
| Hepsiburada | Built-in | `SOURCE_APPROVAL_REQUIRED` | Dedicated `scanner/engines/hepsiburada.js` adapter | `LOCAL_CAPTURE_ONLY`; manual foreground scan and saved-link cycle | Local Room storage only; no Worker upload or Telegram alert | Verify real search/detail DOM, seller/offer identity, prices and images; approve the source and route |
| Teknosa | Built-in | `SOURCE_APPROVAL_REQUIRED` | Dedicated `scanner/engines/teknosa.js` adapter | `LOCAL_CAPTURE_ONLY`; manual foreground scan and saved-link cycle | Local Room storage only; no Worker upload or Telegram alert | Verify real search/detail DOM, seller/offer identity, prices and images; approve the source and route |
| MediaMarkt Türkiye | Built-in | `SOURCE_APPROVAL_REQUIRED` | Dedicated `scanner/engines/mediamarkt-tr.js` adapter | `LOCAL_CAPTURE_ONLY`; manual foreground scan and saved-link cycle | Local Room storage only; no Worker upload or Telegram alert | Verify real search/detail DOM, marketplace seller semantics, prices and images; approve the source and route |
| Custom profile | User-defined | `BROWSE_ONLY` | No executable adapter | Browsing only | Not eligible | Adapter package/release, source and route approval, fixtures, integration tests and device/server E2E |

## Operational boundary

- The four additional adapters are present in the PR #15 source tree. Exact-host allowlists select one adapter for its matching store; they do not replace or modify the Trendyol runner.
- These adapters extract visible product facts and submit batches to the Android native bridge for local Room persistence. Saved items are tagged `localOnly=true`, `serverSyncEligible=false`, and `SOURCE_APPROVAL_REQUIRED`.
- The new adapters do not enqueue Trendyol outbox batches, call the Trendyol Worker ingest route, or create remote Telegram alerts.
- A retailer challenge, hidden page, unsupported host or failed local acknowledgement stops the local scan. No CAPTCHA, anti-bot or access-control bypass is implemented.
- Image URLs may be recorded by an adapter, but image display from another retailer is not guaranteed until its image host and live image behavior are separately reviewed.
- The Worker continues to reject a remote scan command unless the store reaches the required approved readiness and a dedicated server runner is configured. A visible Android local-only adapter does not grant remote scan readiness.

## Verification evidence and limits

PR #15 was built on 2026-12-22. Its CI run passed source/contract verification, source and Cloudflare package creation, Android debug build, package metadata and APK v2 signature checks. The PR includes adapter registration/path fixtures and a generalized DOM extraction fixture; these tests do not prove that the configured CSS selectors still match current live pages on all four retailers.

The next readiness transition for each additional retailer requires independent live page evidence and an explicit source approval. Do not enable Worker sync or remote alerts as a shortcut.

## Readiness lifecycle

`BROWSE_ONLY → ROUTE_REVIEW_REQUIRED → SOURCE_APPROVAL_REQUIRED → FIXTURES_REQUIRED → INTEGRATION_TEST_REQUIRED → DEVICE_OR_SERVER_E2E_REQUIRED → SCAN_READY`.

Degradation states `PAUSED_BY_POLICY`, `RATE_LIMITED`, and `PARSER_DEGRADED` stop automatic work and require explicit recovery criteria. A user cannot force readiness from the settings screen.

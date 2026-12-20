# Resource Budget — Visible Trendyol Scanner

The Trendyol proof-of-concept scans only the search/category page that the user has opened in the Android WebView. Cloudflare Worker does not open a retailer URL, fetch retailer HTML, run a headless browser or schedule retailer scans. The values below are hard caps in the Android runner and/or D1 session guardrails; they are conservative initial limits, not a claim about measured throughput.

| Resource | Guardrail | Enforcement |
|---|---:|---|
| Server-side browser minutes | **0** | No Playwright/Puppeteer, remote browser, or crawler |
| Server-side retailer HTTP fetches | **0** | Worker accepts only submitted visible-page observations |
| Active WebView scanner | 1 | Single scanner instance in current WebView |
| Active upload batch | 1 | Native bridge acknowledges each batch before scanner proceeds |
| Manual session duration | 120 seconds | Client runner + D1 session age limit of 180 seconds |
| Unique product links discovered | No fixed total count | Bounded by page scroll/time and memory-safe incremental processing |
| Submitted observations per session | No cumulative product ceiling | D1 session age is bounded; each request remains a 10-product batch |
| Batches per session | No cumulative batch ceiling | Each batch is limited to 10 products; duplicate batch IDs remain idempotent |
| Products per API batch | 10 | Worker request validation and D1 batch validation |
| API request body | 32 KiB | Worker bounded JSON reader |
| Android offline pending scan outbox | 8 MiB total serialized queue | No cumulative batch/product count cap; prevents unbounded SharedPreferences growth |
| Page scroll steps per run | 10 | Client runner hard cap |
| Product-link anchor candidates inspected per scan pass | 1,200 | Client-side per-step cap |
| Lazy-loaded card retries | Up to 5 attempts | Bounded backoff of 700 / 1,300 / 2,100 / 3,200 ms; one attempt per product ID per DOM pass |
| D1 rows written per accepted product | up to 2 | listing upsert + idempotent observation insert; unchanged price snapshots are recorded at most once per 6 hours, while price changes are recorded immediately |
| D1 price-history reads | 1 query per 10-item batch | returns at most two confirmed baselines per matching listing: latest and highest in the configured history window |
| Telegram queue consumer concurrency | 2 | Existing Queue configuration unchanged |
| Telegram delivery batch size | 5 | Existing Queue configuration unchanged |
| Image downloads / proxy | 0 | No image worker; no server image fetch |
| Speed levels | 1–10 | Changes scroll wait only; it does not increase concurrency |
| Links per store | 100 default, 500 hard cap | Existing settings schema |
| Pages per cycle/store | 10 default, 100 hard cap | Existing settings schema; no server crawler uses this setting |

## Stop conditions

The scanner stops when the user stops it, the WebView page becomes hidden, navigation starts, the host changes, a challenge/CAPTCHA is detected, the user leaves Trendyol, a main-frame HTTP 403/429/503 is received, 120 seconds elapse, 10 scroll steps are reached, or the end of the page is stable. There is no fixed per-session product-count stop condition. It does not solve challenges, rotate identities, bypass throttling, or continue in the background.

## Server-enforced session budget

`0004_scan_session_budgets.sql` originally imposed 100 products and 10 batches per session. Migration `0007_unbounded_scan_session_products.sql` upgrades existing D1 databases and removes those cumulative ceilings while preserving session/device/store/page identity checks, a 180-second session age, duplicate-batch idempotency, SHA-256 payload hashes, and `reserved`/`completed` retry states. Each request remains limited to 10 products and 32 KiB. Session rows older than seven days are pruned when a new session begins. Product and batch counters remain diagnostic totals, not stop limits.

The Android local-first outbox has no fixed pending-batch count ceiling. It retains unacknowledged batches up to 8 MiB of serialized queue data; each individual batch remains at most 32 KiB and 10 products. This is a storage-size guard, not a per-session product cap. Backup restore applies the same byte-size and per-batch validation.

The authenticated device is still a client. The Worker validates the claimed page mode, URL, timestamp, product identity, price context and source host, but cannot cryptographically prove what pixels were visible on the physical screen. Physical-device tests remain required.

## Cost boundaries and future expansion

The Worker performs authentication, bounded evidence validation, at most 20 D1 listing/observation statements per request, and publication to the existing Telegram delivery Queue after the outbox is persisted. Repeated identical prices for the same listing/currency/price basis are suppressed for six hours; an actual price change is recorded immediately. Queue consumer batch size and concurrency are unchanged. No scheduled scan cycle, saved-link rotation, remote browser, image proxy, or background scan is enabled.

Before introducing multi-link scheduling, image fetching, a server runner or higher caps, measure Worker CPU, D1 reads/writes/storage, Queue depth and retries, 403/429 rates, memory and Android battery/heat on real devices. Add owner-defined monthly cost limits and stop-on-budget behavior before any scheduled server work. Cloudflare plan quotas and deployed binding limits must be confirmed against the owner's actual account; they are not inferred from source code.


## 2026-12-20 — Device control traffic limits and staging status

- Foreground Android command poll: one GET every 12 seconds while Activity is STARTED only; no polling while app backgrounded.
- Telegram/Mini App commands: newest active paired device only, one outstanding command per device, 90-second expiration. Ack/status request bodies are capped at 4 KiB.
- Scan limits: no cumulative product or batch count ceiling; 10 products per API batch, 10 scroll steps per page, 120-second device runner cap, one in-flight batch and 180-second server session age; no server-side browser/fetch jobs and no scheduled/24/7 mode.
- Staging was not deployed. The Wrangler D1 database ID remains a setup placeholder, and authenticated Cloudflare account plus staging Telegram secrets are required before remote migration/deployment.


## 2026-12-20 — Offline result display and bounded sync

- No additional Worker browser jobs or store fetch jobs were introduced.
- Offline results are read from the existing local scan outbox, bounded by 8 MiB of pending serialized data rather than a batch-count limit. UI can display up to 250 pending batches per read; network sync remains paged in small groups. This is a transfer/storage safeguard, not a per-session product ceiling.
- Pairing/manual sync may upload pending batches through the existing bounded Worker endpoint; no scheduled sync or background polling was added by this repair.
- Local result merge is in-memory only; server traffic occurs only when the user has paired the device and the existing foreground sync action runs.


## Scanner hardening notes

Repeated image/title links inside one product tile are collapsed to one product ID before card extraction, preventing three anchors for the same item from consuming all retries immediately. Card selection walks a bounded set of ancestors and rejects containers that hold multiple distinct product IDs. Fallback prices must come from currency-bearing or semantic price elements; ambiguous non-product contexts remain excluded. A scan batch stays in the in-memory buffer until the native Android bridge acknowledges local-first persistence. An unacknowledged batch halts navigation and is reported as not saved. The runner exposes bounded counters and examples for card-not-found, price-not-found, discount-unknown and upload failures.


## Multi-link cycle budget

Automatic link progression is foreground-only and occurs only after PAGE_END_CONFIRMED with no unacknowledged products. Once mode advances through saved links until the cursor wraps, then stops. Continuous mode advances through saved links and waits scanIntervalMinutes (bounded to 5–10,080 minutes) only after a full wrap. Product-budget, scroll-budget, challenge, page-hidden, user-stop and upload-failure exits do not trigger link advancement.

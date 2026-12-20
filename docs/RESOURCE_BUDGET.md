# Resource Budget — Visible Trendyol Scanner

The Trendyol proof-of-concept scans only the search/category page that the user has opened in the Android WebView. Cloudflare Worker does not open a retailer URL, fetch retailer HTML, run a headless browser or schedule retailer scans. The values below are hard caps in the Android runner and/or D1 session guardrails; they are conservative initial limits, not a claim about measured throughput.

| Resource | Guardrail | Enforcement |
|---|---:|---|
| Server-side browser minutes | **0** | No Playwright/Puppeteer, remote browser, or crawler |
| Server-side retailer HTTP fetches | **0** | Worker accepts only submitted visible-page observations |
| Active WebView scanner | 1 | Single scanner instance in current WebView |
| Active upload batch | 1 | Native bridge acknowledges each batch before scanner proceeds |
| Manual session duration | 120 seconds | Client runner + D1 session age limit of 180 seconds |
| Unique product links discovered | 100 | Client runner hard cap |
| Submitted observations per session | 100 | D1 trigger-backed cumulative budget |
| Batches per session | 10 | D1 trigger-backed cumulative budget |
| Products per API batch | 10 | Worker request validation and D1 batch validation |
| API request body | 32 KiB | Worker bounded JSON reader |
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

The scanner stops when the user stops it, the WebView page becomes hidden, navigation starts, the host changes, a challenge/CAPTCHA is detected, the user leaves Trendyol, a main-frame HTTP 403/429/503 is received, 120 seconds elapse, 100 product IDs are discovered, 10 scroll steps are reached, or the end of the page is stable. It does not solve challenges, rotate identities, bypass throttling, or continue in the background.

## Server-enforced session budget

D1 migration `0004_scan_session_budgets.sql` adds a scan-session table, unique batch ledger, and SQLite triggers. A paired device can submit at most 100 product entries across at most 10 distinct batches for one session, and the session must remain within 180 seconds of its first batch. Duplicate batch IDs do not increment the counters a second time. Each batch stores a SHA-256 payload hash and a `reserved`/`completed` state: a completed replay is ignored, an incomplete reservation can be retried without consuming quota again, and reusing an ID with different content is rejected. Old session rows are pruned after seven days when a new session begins.

The authenticated device is still a client. The Worker validates the claimed page mode, URL, timestamp, product identity, price context and source host, but cannot cryptographically prove what pixels were visible on the physical screen. Physical-device tests remain required.

## Cost boundaries and future expansion

The Worker performs authentication, bounded evidence validation, at most 20 D1 listing/observation statements per request, and publication to the existing Telegram delivery Queue after the outbox is persisted. Repeated identical prices for the same listing/currency/price basis are suppressed for six hours; an actual price change is recorded immediately. Queue consumer batch size and concurrency are unchanged. No scheduled scan cycle, saved-link rotation, remote browser, image proxy, or background scan is enabled.

Before introducing multi-link scheduling, image fetching, a server runner or higher caps, measure Worker CPU, D1 reads/writes/storage, Queue depth and retries, 403/429 rates, memory and Android battery/heat on real devices. Add owner-defined monthly cost limits and stop-on-budget behavior before any scheduled server work. Cloudflare plan quotas and deployed binding limits must be confirmed against the owner's actual account; they are not inferred from source code.


## 2026-12-20 — Device control traffic limits and staging status

- Foreground Android command poll: one GET every 12 seconds while Activity is STARTED only; no polling while app backgrounded.
- Telegram/Mini App commands: newest active paired device only, one outstanding command per device, 90-second expiration. Ack/status request bodies are capped at 4 KiB.
- Scan limits unchanged: max 100 products/session, max 10 batches of 10, 10 scroll steps, 120-second device runner cap, one in-flight batch; no server-side browser/fetch jobs and no scheduled/24/7 mode.
- Staging was not deployed. The Wrangler D1 database ID remains a setup placeholder, and authenticated Cloudflare account plus staging Telegram secrets are required before remote migration/deployment.


## 2026-12-20 — Offline result display and bounded sync

- No additional Worker browser jobs or store fetch jobs were introduced.
- Offline results are read from the existing local scan outbox; maximum remains 10 batches × 10 products per manual session. UI read limit was raised from 5 to 10 batches to show the full bounded local session.
- Pairing/manual sync may upload pending batches through the existing bounded Worker endpoint; no scheduled sync or background polling was added by this repair.
- Local result merge is in-memory only; server traffic occurs only when the user has paired the device and the existing foreground sync action runs.


## Scanner hardening notes

Repeated image/title links inside one product tile are collapsed to one product ID before card extraction, preventing three anchors for the same item from consuming all retries immediately. Card selection walks a bounded set of ancestors and rejects containers that hold multiple distinct product IDs. Fallback prices must come from currency-bearing or semantic price elements; ambiguous non-product contexts remain excluded. A scan batch stays in the in-memory buffer until the native Android bridge acknowledges local-first persistence. An unacknowledged batch halts navigation and is reported as not saved. The runner exposes bounded counters and examples for card-not-found, price-not-found, discount-unknown and upload failures.


## Multi-link cycle budget

Automatic link progression is foreground-only and occurs only after PAGE_END_CONFIRMED with no unacknowledged products. Once mode advances through saved links until the cursor wraps, then stops. Continuous mode advances through saved links and waits scanIntervalMinutes (bounded to 5–10,080 minutes) only after a full wrap. Product-budget, scroll-budget, challenge, page-hidden, user-stop and upload-failure exits do not trigger link advancement.

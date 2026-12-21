# Resource Budget — Visible Trendyol Scanner and Local Data

## Operating model

The Android WebView scans only the Trendyol search/category page opened visibly by the user. Cloudflare Worker does not open retailer URLs, fetch retailer HTML, run a headless browser or schedule retailer scans.

The app separates three workloads:
- **Visible scanning:** WebView extracts products and writes them to the local Room database.
- **Durable local outbox:** Room retains unacknowledged batches until the server acknowledges them. Batch records are removed from the outbox after acknowledgement, but product rows and price history remain in their own tables.
- **Background delivery:** WorkManager sends already-extracted batches when network connectivity is available. It never launches WebView or scans retailer pages.

## Cumulative product and scan totals

There is **no fixed cumulative product count, scan-cycle count, batch count, or total outbox-byte ceiling in the Android Room tables**. Products, first-discovery timestamps, last-seen timestamps, last-update timestamps, and price changes are retained until the user removes app data or the device runs out of storage. Failed batches are archived in Room without a fixed 50-row truncation.

The number of products is practically limited only by free device storage and server/database plan quotas. The app does not promise infinite physical storage. It must handle a full disk by failing the local transaction and refusing to acknowledge the batch to JavaScript; it must never delete older products or pending batches silently.

Lists and database reads are paged so a large library does not load all product rows into RAM at once. The current default page is 100 products; this is a presentation/query page size, not a retention ceiling. Subsequent UI pagination can load more rows from the same database.

## Per-operation safety bounds

| Resource | Guardrail | Enforcement |
|---|---:|---|
| Server-side retailer browser minutes | **0** | No Playwright/Puppeteer, remote browser, or crawler |
| Server-side retailer HTTP fetches | **0** | Worker accepts submitted visible-page observations only |
| Active WebView scanner | 1 | One scanner instance per current WebView |
| Active upload batch | 1 | Native bridge acknowledges durable local persistence before scanner proceeds |
| Visible scanner session | 120 seconds | Prevents a single WebView run from monopolizing the browser |
| Scroll steps per page run | 10 | A run can be restarted; saved-link cycles are not cumulatively capped |
| Products per API batch | 10 | Keeps individual request processing bounded |
| API request body | 32 KiB | Worker bounded JSON reader and Android bridge |
| Local product retention | No fixed row ceiling | Room `local_products` table; no automatic row truncation |
| Local price-history retention | No fixed row ceiling | Room `local_price_history` table; writes only when price changes |
| Pending outbox retention | No cumulative count/byte ceiling | Room `pending_scan_batches`; each row remains one bounded request |
| Rejected outbox archive | No fixed row ceiling | Room `rejected_scan_batches`; no rolling 50-row deletion |
| Background delivery | WorkManager | Network-constrained one-time + 15-minute periodic work |
| Background retailer scanning | Not enabled | WorkManager only transmits already-extracted observations |
| Personal product cache | No fixed total row ceiling | Room cache table, paged reads |
| Product query page | 100 rows by default | Database page size only; does not delete older rows |
| Telegram queue consumer concurrency | 2 | Existing Queue configuration unchanged |
| Telegram delivery batch size | 5 | Existing Queue configuration unchanged |
| Image downloads/proxy | 0 | No image worker; no server image fetch |
| Speed levels | 1–10 | Adjusts scroll wait, not concurrency |
| Saved search links | Existing separate settings cap | This is a link-configuration setting, not a product/scan count cap |

## Legacy data migration

On first Room access the app imports the old `pending_batches`, `rejected_scan_batches`, and personal product cache from SharedPreferences in a single Room transaction. The old SharedPreferences entries are removed only after the transaction and migration marker are committed. Saved search links and cursors remain in their existing preferences store for compatibility.

The offline backup schema is upgraded to include pending batches, rejected batches, local product rows, local price history, and personal product cache. Version 1 backups remain accepted.

## WorkManager delivery behavior

A unique network-constrained one-time worker is scheduled when appropriate, and a unique periodic worker is registered with a 15-minute interval. The worker reads the Room outbox in creation order, posts each batch with its idempotent batch ID, archives explicit per-item rejections, and removes only acknowledged batches. Transient failures increment a retry counter and return `Result.retry()`; authentication failures leave batches in Room for a later pairing/sync. A worker execution window is bounded so Android can checkpoint and resume from the next persisted row. There is no cumulative retry-attempt ceiling that deletes data.

The worker does **not** run the Trendyol browser scanner. WebView scanning still requires a visible app session and is stopped when the page is hidden, a challenge is detected, navigation begins, or the user stops it.

## Server-side constraints retained

Each submitted API request remains bounded to 10 products and 32 KiB. D1 session/device/store/page identity checks, idempotent batch IDs, SHA-256 payload hashes, and the per-session time window remain in place. These prevent an individual request or session from monopolizing the Worker; they do not impose a cumulative product ceiling across sessions. Repeated scans and batches can continue in later sessions.

The Worker performs authentication, evidence validation, D1 writes, and publication to the existing Telegram Queue. No scheduled server-side browsing, image proxy, or automatic retailer scan is enabled. Malformed or permanently invalid local batches are moved to a review/quarantine archive with their raw payload and error reason so they cannot block later valid batches. Transient network errors remain retryable without a total retry-count deletion rule. Confirm Cloudflare plan quotas, D1 storage limits, Queue limits, and actual device free space before large-scale operation; they are external resource constraints, not app-level product-count caps.

# Open Decisions — Trend2 Next

## Decisions fixed for the initial baseline

1. Keep the old `trend2` repository/branch read-only; create a separate repository for Next.
2. Android panel is native and independent from WebView DOM.
3. All stores have the same common settings controls and individual values. Store-specific fields extend the same schema.
4. Store profiles can be added/archived/restored without APK rebuild. Custom profiles start browse-only.
5. Adding executable scan behavior requires a separately approved adapter release; arbitrary remote JavaScript is not injected into Android.
6. Every adapter is independent; shared pricing/history/outbox pipeline is common.
7. `SCAN_READY` is an evidence-backed release state, not a user setting.
8. Discount threshold uses inclusive `>=`; price drop defaults to requiring percentage AND absolute amount.
9. Image job is created only after a qualified result has been durably stored.
10. `uncertain` Telegram deliveries do not auto-resend.
11. Android screen-on default is off; local background is best-effort.

## User / deployment decisions still required

- Telegram owner ID(s) and production bot token must be configured as Worker secrets; do not place them in source or APK.
- Production Worker URL, D1 database ID, and staging/production environments.
- Monthly server/browser budget and the choice between Cloudflare Browser Run, a VPS runner, or an approved public API source.
- Which Trendyol search/category/product routes are approved for the intended monitoring method.
- Amazon TR exact approved price source and policy interpretation for the intended non-Associates/Associates usage.
- Approved data source and routes for Hepsiburada, Teknosa and MediaMarkt.
- Whether history threshold logic should be `percent AND amount` (current default) or allow user-selected `AND/OR`.
- The exact policy for seller changes when seller identity is unavailable.
- Physical test device(s), Android versions and target manufacturers for battery/Doze tests.
- Backup retention and whether backups should include price observations or only settings/listings/outbox metadata.

## Why the scanners remain disabled

The Next code baseline has no production adapter implementations. It must not claim that an adapter works simply because its store profile and settings fields exist. Each store remains disabled until source approval, fixtures, parser tests, integration tests, and live evidence are recorded.

# Product Requirements — Trend2 Next

**Status:** Baseline v0.1.0 · **Date:** 2026-12-20 · **Timezone:** Europe/Istanbul

## Product goal

A modular multi-store price monitoring product consisting of an Android native browser shell, a native overlay, a shared price/listing pipeline, a server API, and one Telegram Mini App. The old Trend2 project is a behavior/audit reference only; it is not a source-code base for this project.

## Core user outcomes

1. The Android native control panel exists before the first store page finishes loading and survives WebView navigation/reload/renderer failure.
2. The user manages each store independently from both Android and Telegram using one versioned settings model.
3. The user can switch the selected store at any time. A store never inherits another store's links, parser, threshold, history, cursor, or notification policy.
4. The user can add a store profile, archive/restore it, and edit settings without rebuilding the APK.
5. New store profiles are `BROWSE_ONLY` until an independent adapter, allowed source/routes, fixtures, integration tests, and live validation are approved.
6. Price alerts rely on exact listing/offer identity and confirmed evidence. Missing/conflicting evidence is `UNKNOWN` and cannot alert.
7. Alert state is durable. Confirmed Telegram sends are not retried. `uncertain` sends are reconciled, not blindly resent.
8. The scanner does not fetch product image bytes before qualification and durable save.
9. The Android local mode is best-effort. A server mode is not claimed until a real approved runner, queue, budget, and end-to-end tests exist.

## Store management model

- Built-in profiles: Trendyol, Amazon Türkiye, Hepsiburada, Teknosa, MediaMarkt Türkiye.
- Every profile has shared fields: enabled, monitoring mode, discount threshold, price-drop percent and absolute amount, history window, navigation speed, cycle interval, notification switch, seller policy, condition policy, quiet hours, link/page limits, and fixed `imageAfterMatch=true`.
- Each store can add its own schema fields (e.g. Amazon condition/baseline/seller scope; Trendyol badge evidence policy).
- `configurationModes` determines what can be edited as a profile; `supportedModes` determines what the installed, approved adapter can actually execute. These are intentionally not the same.
- All stores can show the same settings UI. Unsupported controls remain editable as saved configuration where allowed, but automatic scanning remains disabled until the adapter supports the selected mode.
- Profile archive is reversible and does not delete price history/listings. Restore always returns the profile disabled.
- A custom store profile may be added with a name and HTTPS origins. It starts `BROWSE_ONLY`, with no scanner adapter.

## Threshold semantics

- Advertised discount threshold is inclusive: `calculatedDiscount >= minimumDiscountPercent`.
- A calculated discount requires a valid positive current/reference price pair.
- If a badge exists and conflicts with the price pair beyond the adapter tolerance, the evidence becomes `UNKNOWN`.
- The price-drop mode compares exact same offer identity only. Default policy requires both the percent and absolute drop thresholds to pass. A setting with one threshold at zero may explicitly disable that threshold; at least one must remain positive.
- First observation creates history only; it never alerts as a price drop.

## Performance defaults

- Speed level affects page navigation/scroll pacing only. It does not change parser concurrency, retry delay, or server schedule.
- One WebView runs one active store adapter and one active page scan at a time.
- Link limit default: 100 per store; hard profile limit: 500.
- Product image fetching is fixed to after-match; the UI cannot turn it off/on as a scanner mode.
- `Keep screen on` is off by default and only applies while the activity is visible.

## Current implementation status

Implemented and tested in this baseline: domain settings validation, independent store profiles, custom browse-only profile creation in memory/API, route host checks, discount and history calculations, evidence validation, image-job gating, outbox state model, sequential once/continuous coordinator model, Worker API scaffold, Telegram Mini App store/settings/link management, device pair-code API source, Android Compose shell source.

Not yet proven: remote Cloudflare D1 deployment, live Telegram owner authorization/webhook/delivery, physical Android layout/touch/lifecycle and pairing, arbitrary future schema parity, retailer scanner adapters/live source access, durable scan queue and 24/7 runner, production image worker, encrypted backup/restore against a deployed D1 instance, device/Doze/resource endurance, and signed production APK release.


## Control-center compatibility requirements

The native Android overlay and Telegram Mini App must keep the same seven top-level sections and shared server data contracts:

1. Control — execution state and device display controls. Scanner start remains disabled unless an approved runner and queue are deployed.
2. Links — per-store HTTPS links, bulk add, labels, enable/disable, delete and explicit ordering.
3. Offers — actual saved listings and confirmed latest-price evidence; empty state must not invent products or image thumbnails.
4. Monitoring — live D1 counts, outbox states and event history.
5. More — Worker health, device pairing/revocation, update flow and diagnostics.
6. Backup — password-encrypted, authenticated export/import. Restore is merge-only, validates store ownership/origins/settings and never enables a scanner. Device tokens, Telegram credentials, pair codes and pending delivery queues are excluded.
7. Stores — independent per-store schemas, settings, links, archive and restore.

Browser and Android backup envelopes use PBKDF2-SHA256 with 310,000 iterations and AES-256-GCM, with the same field names and versioned envelope. Any schema change must update both clients and the cross-client control-center regression test.

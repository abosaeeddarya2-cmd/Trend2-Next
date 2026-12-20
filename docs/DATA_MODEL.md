# Data Model — Trend2 Next

D1 schema is in `apps/worker/migrations/0001_initial.sql`.

| Table | Purpose | Identity / constraint |
|---|---|---|
| `store_profiles` | Store descriptor, schema, separate settings and readiness | `store_id` primary key; `settings_version` optimistic concurrency |
| `search_links` | Per-store URLs, labels, order and route state | unique `(store_id, normalized_url)` |
| `listings` | Exact listing/offer identity | store + listing + seller + variant + condition + currency + price basis |
| `price_observations` | Confirmed/unknown observations | listing foreign key + observed timestamp index |
| `delivery_outbox` | Durable alert intent and attempts | unique idempotency key; constrained state machine |
| `command_ledger` | Remote command lifecycle | unique idempotency key |
| `event_log` | Redacted audit and diagnostics | immutable event ID |
| `devices` | Paired Android sessions | hashed token only; revocable, expiring |
| `device_pair_codes` | One-time pairing | hashed high-entropy code, expiry, single use |

## Money

Store TRY values as integer kuruş (`price_minor`), with currency and `price_basis`. Never compare values when currency or basis differs. Coupon, shipping, installment, unit-price, card-only and multi-buy amounts remain separate evidence fields and never replace the standard item price.

## Retention

Profile archive does not delete listings, observations or delivery history. Retention windows and data deletion policy remain deployment decisions and must be implemented as an explicit audited operation, never as a side effect of disabling a store.

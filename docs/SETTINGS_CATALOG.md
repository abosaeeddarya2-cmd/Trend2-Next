# Settings Catalog — Version 1

One schema is intended to drive Android, Telegram Mini App, API validation and persistence. Each profile stores its own values and version.

| Key | Type | Default | Range / values | Scope | Notes |
|---|---|---:|---|---|---|
| `enabled` | boolean | false | true/false | per store | Can only enable scanning when readiness is `SCAN_READY` |
| `monitorMode` | enum | store-specific | `advertised_discount`, `price_history_drop` | per store | Only an adapter-supported mode may execute |
| `minimumDiscountPercent` | number | 70 | 0–99.9 | per store | Inclusive threshold; price evidence required |
| `minimumDropPercent` | number | 5 | 0–99.9 | per store | History-drop rule |
| `minimumDropAmountMinor` | integer | 1000 | 0–100,000,000 | per store | TRY kuruş in current TR profiles |
| `historyDays` | integer | 90 | 1–3650 | per store | Exact comparable offer only |
| `speedLevel` | integer | 5 | 1–10 | per store | Navigation pace only |
| `scanIntervalMinutes` | integer | 60 | 5–10080 | per store | Scheduling interval; rate policy may impose higher minimum |
| `notificationsEnabled` | boolean | true | true/false | per store | Store-level alerts |
| `sellerPolicy` | enum | any_confirmed_seller | same_seller / any_confirmed_seller / official_only | per store | Applied only where seller evidence exists |
| `conditionPolicy` | enum | new_only | new_only / same_condition / all_separate | per store | Never compare different conditions as same offer |
| `quietHoursEnabled` | boolean | false | true/false | per store | Quiet-hours behavior is not yet wired to delivery |
| `quietHoursStart` | time | 23:00 | HH:MM | per store | Local timezone Europe/Istanbul by product default |
| `quietHoursEnd` | time | 08:00 | HH:MM | per store | Local timezone Europe/Istanbul by product default |
| `maxLinks` | integer | 100 | 1–500 | per store | Hard cap 500 |
| `maxPagesPerCycle` | integer | 10 | 1–100 | per store | Bounded work |
| `imageAfterMatch` | readonly boolean | true | always true | system | Cannot be disabled in this design |

## Store-specific fields

- Trendyol: `discountEvidence` (`price_pair_and_badge` or `price_pair_only`), `badgeTolerancePercent` (0–5).
- Amazon TR: `baselinePolicy` (`highest_confirmed_in_window` or `previous_confirmed`), `conditionScope`, `sellerScope`.
- Additional store-specific fields must be versioned and validated by that adapter's schema.

## Dynamic configuration

The server stores a profile's schema snapshot and settings JSON with a monotonically increasing `settingsVersion`. API updates require `If-Match` / `expectedVersion`. Unknown keys and out-of-range values are rejected. UI forms should render from `settingsSchema`, not hardcoded per-store screens.

# API Contracts — v1

All API paths are under `/api/v1`. Responses are JSON and use `cache-control: no-store`.

## Authentication

- Telegram Mini App: `X-Telegram-Init-Data` containing raw `initData`; backend verifies HMAC, `auth_date`, and owner allowlist.
- Android: `Authorization: Bearer <paired-device-token>`. Pair code is generated only by an authenticated owner in Telegram, expires after five minutes and is redeemable once. Device receives a random token once; server stores only SHA-256 hash; Android encrypts the token with Android Keystore.
- Never put bot token or long-lived service secrets in Android APK or Mini App JavaScript.

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | Public health; reports scannerConfigured false until real runner is bound |
| GET | `/api/v1/stores` | List active store profiles and schema snapshots |
| POST | `/api/v1/stores` | Add custom HTTPS-only browse-only profile |
| GET | `/api/v1/stores/{id}` | Read one profile |
| PUT | `/api/v1/stores/{id}/settings` | Update partial settings; requires `If-Match` and `expectedVersion` |
| DELETE | `/api/v1/stores/{id}` | Archive profile; preserve history |
| POST | `/api/v1/stores/{id}/restore` | Restore archived profile disabled |
| GET | `/api/v1/stores/{id}/links` | List per-store links |
| POST | `/api/v1/stores/{id}/links` | Add same-origin HTTPS link |
| DELETE | `/api/v1/links/{linkId}` | Delete one link |
| PUT | `/api/v1/stores/{id}/links/order` | Reorder the complete link list |
| POST | `/api/v1/devices/pair-codes` | Owner creates one-time Android pairing code |
| POST | `/api/v1/devices/enroll` | Public code redemption; returns device token once |
| GET | `/api/v1/devices` | Owner lists paired devices |
| DELETE | `/api/v1/devices/{deviceId}` | Revoke a paired device |
| POST | `/api/v1/commands` | Submit scan command only if store is SCAN_READY, enabled and a queue binding exists |
| GET | `/api/v1/my-products?storeId=&status=active&favorite=&limit=` | Read the authenticated owner's active, archived, or all products; optional favorite filter |
| GET | `/api/v1/my-products/{listingKey}/history?days=180&limit=500` | Read the owner's confirmed/unconfirmed price observations for one product, newest first in the UI |
| PATCH | `/api/v1/my-products/{listingKey}` | Update only `status`, `favorite`, or `alertsEnabled`; archiving disables notifications but preserves price and alert history |

## Settings update

Request body:

```json
{"expectedVersion": 2, "settings": {"minimumDiscountPercent": 80, "speedLevel": 6}}
```

If the version has changed, server returns `409 VERSION_CONFLICT` and current version; client reloads before retrying. Unknown fields, bad type, range violations and attempt to set `imageAfterMatch=false` are rejected.

## Command behavior

API returns `202 QUEUED` only when a durable scan queue binding exists and the target store is approved. This baseline returns `409 STORE_NOT_SCAN_READY` or `503 SCAN_ENGINE_NOT_CONFIGURED` rather than pretending a scan has started.


## Personal product library and repeat-alert cycles

- These three routes are owner-scoped. Android uses its paired-device token; Telegram Mini App calls must use validated owner `initData`.
- `status` accepts `active`, `archived`, or `all`; `favorite` accepts `true` or `false`; the result limit is bounded to 100.
- Archiving is a reversible state change, not a destructive delete. The original listing, price observations, alert-cycle state and alert history remain available. Archiving turns `alertsEnabled` off; restoring does not silently re-enable notifications.
- `alertsEnabled` is independently user-controlled. When enabled, the first qualifying confirmed offer can notify once. Another notification is suppressed until a confirmed rise of at least the configured re-arm percentage (default 2%) is followed by a qualifying confirmed fall of at least the configured repeat-drop percentage (default 2%) from the new peak.
- Idempotency uses `(owner, listing, alert cycle number)`, so a repeated scan or retried batch cannot create a second notification in the same cycle.
- Current/previous/reference prices are returned separately. Unconfirmed latest evidence is not shown by the home-screen widget and never changes the alert-cycle state.
- The Android launcher widget reads a bounded local snapshot and refreshes when the app loads or updates the personal product list. It does not scan stores or guarantee 24/7 price updates.

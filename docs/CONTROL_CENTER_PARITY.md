# Trend2 Next — seven-section control-center parity

The native Android overlay and Telegram Mini App share a seven-section navigation model and use the Cloudflare Worker as the common source for store configuration, search links, listing evidence, monitoring and event history.

| Section | Android | Telegram Mini App | Data / execution boundary |
|---|---|---|---|
| Control | Hunter status, keep-screen-on, desktop viewport, page zoom | Hunter readiness and worker state | Scan start stays disabled because no approved runner/queue exists. Screen-awake applies only while Android is visible. |
| Links | Bulk URL/label input; saved links, enable/disable, delete, reorder | Bulk URL/label input; saved links, enable/disable, delete, reorder | Per-store Worker endpoints enforce HTTPS and store-origin matching. |
| Offers | Saved listing metadata, latest price evidence, original product/image links | Saved listing metadata, latest price evidence, original product/image links | No image downloader or scanner is claimed. Empty states are truthful. |
| Monitoring | D1 counters and recent event list | D1 counters, outbox status and recent event list | Authenticated Worker endpoints; event feed is owner-scoped. |
| More | Pairing, update manifest/install flow, browser/server diagnostics | Worker health, pair-code creation, device revocation, event diagnostics | Live service health requires deployment and user credentials. |
| Backup | Android SAF file create/open and password crypto | Browser file download/upload and password crypto | Shared versioned PBKDF2-SHA256 + AES-256-GCM envelope. Worker restore merges only validated data, disables scanners, and excludes secrets/outbox. |
| Stores | Store selector, schema-based settings, archive/restore via server | Store cards, schema-based settings, links, archive/restore and add profile | Settings version conflicts and independent store origins are preserved. |

## Backup format

- Envelope ID: trend2-next-encrypted-backup, version 1.
- KDF: PBKDF2-SHA256, 310,000 iterations, 16-byte random salt.
- Cipher: AES-256-GCM, 12-byte random IV, authentication tag included in ciphertext.
- Plain backup schema: trend2-next-backup, schemaVersion 1.
- Minimum password length: 12 characters.
- Included data: store configuration, search links, bounded listing records, bounded price observations, and the current owner's event history.
- Excluded data: device tokens, pair codes, Telegram bot credentials, delivery outbox, command leases and other secrets.
- Restore is merge-only and validated against current store origins/settings schema. Scanning is forced disabled.

## Release gates still open

- No production scanner adapter, approved price-source routes, image worker or continuous scan runner.
- Cloudflare D1 and Worker are not deployed by the source commit alone.
- Live Telegram WebApp auth, webhook and message delivery have not been run in production.
- Physical Android visual/touch/layout, foreground screen-awake, desktop-site compatibility and backup file round-trip still require device tests.


## Per-device preferences and Telegram remote control

- D1 migration `0002_device_preferences.sql` stores a revisioned preference document per paired device. It is separate from store settings and is deleted with the paired device.
- Telegram can choose the active dashboard tab (one of the seven supported values), panel open/closed state, panel width, keep-screen-on, desktop mode, website night mode, page zoom, product-card scale, and one-shot panel-position reset.
- Owner endpoints: `GET/PUT /api/v1/devices/{deviceId}/preferences`. Paired Android endpoints: `GET/PUT /api/v1/device/preferences`; the latter requires paired-device authentication.
- Every write requires `expectedRevision`. A stale write returns `DEVICE_PREFERENCES_CONFLICT` and the client must refresh before retrying.
- On first pairing, Android writes its current local preferences as the initial device profile. Thereafter it reads Telegram-saved values on startup. Explicit controls allow applying remote settings or pushing Android settings to Telegram.
- Preferences are device-specific, not global. Keep-screen-on only applies while the Android activity is visible and does not enable background scanning or bypass Doze.

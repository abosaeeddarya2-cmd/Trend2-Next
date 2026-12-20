# Architecture — Trend2 Next

## System boundaries

```text
Android (Kotlin + Compose)
  Native browser shell / native floating panel / local draft cache
  Device session token encrypted with Android Keystore
              │ HTTPS + versioned API
              ▼
Cloudflare Worker API ─── Telegram Mini App (same schema/API)
  Telegram initData HMAC auth + device session auth
  store registry / settings / links / command ledger
              │
              ├── D1: store profiles, links, listings, observations, outbox, commands, devices
              ├── Durable Queue (not bound in this baseline)
              ├── approved server-side adapters (not implemented in this baseline)
              ├── matched-only image worker (not implemented)
              └── Telegram delivery worker (not implemented)

Shared domain core
  schema validation / routing / price evidence / price history / outbox / scan coordinator
```

## Design rules

- One canonical profile/settings version on the server once a device is paired.
- Android local values are offline drafts; a failed sync is displayed as failed, not silently treated as shared success.
- A single active adapter is selected from exact HTTPS host + approved route + readiness.
- Adapter returns evidence only. It cannot write database rows, send Telegram messages, or control global navigation.
- One coordinator owns link order, once/continuous policy and cursor.
- One shared pipeline owns identity, price validation, history, qualification and outbox.
- Store profile CRUD is separate from adapter executable code. Config changes never rebuild the APK.
- Custom profile creation cannot grant scanning privileges or create a parser.

## Dynamic store extension

1. Add a profile with stable store ID, exact HTTPS origins, name and schema.
2. The profile appears in the Mini App and, after device sync, Android.
3. It starts `BROWSE_ONLY`; its settings can be saved but scan remains unavailable.
4. A server-side adapter is added to the adapter registry with an explicit version, origin/route allowlist, schema, fixtures, policy evidence and tests.
5. Staging E2E passes. A release approval moves the adapter through readiness states to `SCAN_READY`.
6. Removing/archiving the profile disables it but retains listings/history. Hard deletion, if ever needed, is a separate data-retention operation.

## Technology decisions in this baseline

- Android: Kotlin, Jetpack Compose, WebView, Android Keystore.
- Worker: Cloudflare Workers ES modules; D1 relational persistence.
- Mini App: dependency-free responsive HTML/CSS/JavaScript; Telegram WebApp `initData` sent raw to backend.
- Shared core: dependency-free JavaScript ES modules, Node 22 unit tests.

## Not yet implemented

Production store parsers, signed adapter package management, durable server scan coordinator/leases, queue processing, Telegram webhook and alert delivery, image proxy, backup/restore, full offline sync conflict handling and a production runner.

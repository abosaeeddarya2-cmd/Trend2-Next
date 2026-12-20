# Test Strategy

## Automated local suite

- Store profile independent defaults, add/archive/restore.
- Setting schema type/range/unknown-key/locked-option validation and optimistic concurrency.
- Exact host routing and HTTPS restrictions.
- Discount price-pair math, inclusive threshold and badge consistency.
- Exact offer history comparisons (seller, variant, condition, currency, basis).
- Unknown/conditional evidence rejection.
- Image job created only after qualified durable save.
- Outbox idempotency, valid transitions, receipt-required SENT, uncertain no-auto-retry.
- 12 product batches 5+5+2 with zero repeat.
- Once/continuous coordinator cursor and durability gate.
- Worker authentication, setting version, custom profile, link isolation, scan readiness gate.

## Device and live tests still required

- Android Gradle build, APK install and startup first-frame panel.
- Panel drag clamp, resize, collapse/restore, touch hit targets, accessibility, keyboard, rotations, low-memory and WebView renderer death.
- Device pairing with actual Cloudflare D1 and encrypted token persistence/revocation.
- Telegram initData signature + owner allowlist against actual Bot/Mini App.
- Store fixtures based on approved real pages and parser tests; no live scanner currently exists.
- Browser/network trace proving scanner itself does not request images before match.
- D1 migrations, concurrent version writes, command leases/fencing tokens, outbox worker crash recovery.
- Telegram live delivery and 5+5+2 receipts, uncertain reconciliation.
- Android process death, Doze, Low Power Standby, battery/thermal and network loss.
- Backup/restore and resource/cost measurements.

## Reporting

Use only `PASS`, `FAIL`, `PARTIAL`, `BLOCKED`, `NOT RUN`. A test is PASS only when the exact command/device/runtime result exists. Static source presence is not a runtime pass.

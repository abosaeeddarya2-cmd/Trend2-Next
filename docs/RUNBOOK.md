# Trend2 Next operator runbook

## Current supported operations

- Read health (`GET /health`).
- Read, edit, version, add, archive, and restore store profiles.
- Add, enable/disable, reorder, and delete per-store links.
- Pair/revoke Android devices.
- Telegram commands `/start`, `/help`, `/menu`, `/status`, `/pair`.
- Store price qualification, evidence validation, outbox state rules, scan coordinator and lease contracts in the shared core.

## Explicitly unavailable

- No production scanner adapter is `SCAN_READY`.
- No scan queue is configured; scan commands return an error.
- No Telegram product-alert delivery consumer is deployed.
- No image worker, backup/restore screen, or continuous server scheduler is deployed.
- Android has not been compiled or device-tested in this delivery.

## Safe recovery

- If a store adapter degrades, set it to a non-ready state in a reviewed catalog release; do not continue on stale parsing.
- Do not mark an alert `sent` without a Telegram receipt.
- Do not automatically resend `uncertain` events. Review them and decide whether to close them as sent/dead-letter under the documented policy.
- When a scan lease expires, the D1 claim code turns an expired claimed delivery into `uncertain`; old workers must not write after losing their fencing token.
- Archive a store to disable it while preserving its history. Restore returns it disabled.
- Revoke a lost Android device from the Telegram Mini App; local token deletion alone is not server revocation.

## Before enabling a store

Require route/source review, fixtures, tests, approved adapter deployment, a queue consumer, and a measured resource/cost budget. Never bypass CAPTCHA, anti-bot, robots restrictions, or rate limits.

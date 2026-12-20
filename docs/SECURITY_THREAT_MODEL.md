# Security Threat Model

## Assets

Telegram bot token, owner IDs, device session tokens, store settings, product history, link lists, backup content, outbox state, adapter code and user/device metadata.

## Trust boundaries

- Arbitrary retail pages and embedded iframes are untrusted.
- Telegram Mini App is a client; `initDataUnsafe` is not authentication.
- Android APK is a client; no bot token or server master secret may be embedded.
- Store HTML/structured data is untrusted evidence and must be normalized/validated.
- Image URLs are attacker-controlled input until validated by server-side allowlist/SSRF controls.

## Controls

- Telegram HMAC verification and `auth_date` expiry; owner allowlist on every action.
- Android one-time high-entropy pair code, short expiry, single redemption, hashed server-side token, device revocation, Android Keystore encryption.
- HTTPS only; exact store origins; no wildcard origins; no privileged WebView JavaScript interface in this baseline.
- Typed settings schema, bounded request sizes, version checks and strict unknown-key rejection.
- D1 prepared statements; no dynamic SQL from page content.
- Image worker, when implemented, must validate every redirect, DNS result/private IP, MIME, file signature, size and timeout.
- Secrets stored only as Cloudflare Worker secrets; logs redact tokens and initData.
- Store adapter packages must be server-side reviewed/signed and versioned; never execute unsigned remote scripts in WebView.
- Queue/outbox transitions are explicit and idempotent; `uncertain` requires reconciliation.

## Remaining controls before production

Cloudflare rate-limit rules, device token rotation, account recovery, audit log retention, backup encryption keys/recovery, dependency scanning/SBOM, penetration testing and Android WebView security verification.

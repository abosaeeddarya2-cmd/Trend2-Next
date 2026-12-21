# Trend2 Next — Integration repair report (2026-12-20)

## Scope and reference

Target: `abosaeeddarya2-cmd/Trend2-Next`, branch `feat/budgeted-trendyol-runner`.

Reference only: `abosaeeddaryaa-tech/Trendyol-Hunter`, branch `trend2`. The old app, old database, and old backup files were not changed.

## Faults corrected

1. **Pairing token persistence:** token storage returned no result while caller treated it as a success boolean. It now uses synchronous `commit()` and returns the real result.
2. **Pairing/sync race:** automatic startup and tab sync could run at the same time as explicit pairing sync. A pairing-session token guard now prevents duplicate sync work.
3. **Store selection in saved links:** the links panel lacked its own visible store selector. It now opens the store picker and remembers the selected store.
4. **Offline search visibility:** batches were stored locally before acknowledgement, but the Offers panel showed only remote listings. It now maps local outbox items into local-pending results, shows them without server pairing, merges them with remote listings, and retains local results when remote refresh fails.
5. **Night mode:** WebView force-dark engine inversion could conflict with CSS and recolor images. The app now applies a Trend2-style root class and scoped CSS, and keeps engine inversion off.
6. **Encrypted backup completeness/restore:** backup now includes browser preferences and selected store. Restore now handles JSON `Double` values, updates Compose state for panel size/position and browser toggles, and reloads the saved URL.
7. **URL parsing:** the one-link-per-line parser preserves the safe HTTPS normalization behavior for trusted bare hosts and standard HTTP URLs; only configured store origins are accepted.

## Verification

GitHub Actions run: [50646672497](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50646672497)

- Source/contract verification: PASS.
- Worker/server package: PASS.
- Android `:app:testDebugUnitTest`: PASS.
- Android `:app:assembleDebug`: PASS.
- APK metadata and v2 signature verification: PASS.
- SHA-256: `31754fbc6c4ea514f21137976b76eeb7d614e24359fe94d2ca3cc1271f1799e2`.

## Artifacts

- APK artifact: `17374193706`
- Source artifact: `17374610824`
- Server artifact: `17374770180`
- Code commit: `acaf45d5fe067734aae92edc88714dd98012584d`

## Not verified in this environment

- Physical Android handset tests (touch, WebView rendering, app lifecycle, battery/Doze).
- Actual Android document-picker export/import on a device.
- Cloudflare Staging deployment and remote D1 migration.
- Real Telegram bot/webhook pairing and command delivery.

These require a physical handset and authorized staging credentials. No 24/7/scheduled scanner was enabled; Amazon and other unapproved stores remain disabled.

## Installation/signing warning

The new debug APK signer certificate SHA-256 is `6ae241188d467f71d2f4ff357b3aab21fc3558e7a97c001c7562616e76bdd3bd`; the earlier debug APK certificate was `0e897521394fdd2c4f5882c4afdfa4c406e613333ad9a67565d894961eec9ce1`. Since these differ, Android will not accept this APK as an in-place update over the earlier debug build with package `com.trend2.app`. Do not uninstall the earlier app before safely exporting its data. A persistent release keystore still needs to be configured.

# Test results — 2026-12-20 (Europe/Istanbul)

## Executed in this container

- JavaScript source syntax checks: PASS.
- Android XML manifest/provider path parsing: PASS.
- GitHub Actions YAML parsing: PASS.
- Local build helper shell syntax: PASS.
- Node core + Worker tests: 45/45 PASS.
- SQLite migration / schema / constraints / lease SQL / outbox-claim SQL smoke test: PASS.
- Mini App JavaScript syntax check: PASS (behavior has not been exercised inside a live Telegram client).
- SQL migration is exercised against SQLite 3.46.1, not against a live Cloudflare D1 database.

## Not run / blocked

- Kotlin syntax-only parser: no syntax diagnostics; full Kotlin/Compose/Gradle compilation: NOT RUN — Android/Compose dependencies, Gradle and Android SDK are not installed in this environment.
- APK/AAB generation and signing: NOT RUN; `release/APK_NOT_INCLUDED.txt` records the blocker.
- Physical Android/WebView overlay, touch, orientation, renderer-death and background/power tests: NOT RUN.
- Cloudflare D1 remote migration, Worker deploy, Telegram webhook registration, BotFather Mini App registration: NOT RUN.
- Live pairing/revocation against deployed D1: NOT RUN.
- Live store pages and parser fixtures: NOT RUN; all five built-in store profiles are deliberately not scan-ready.
- Server scan queue, alert delivery processor, Telegram photo worker, backup/restore and long-running resource tests: NOT RUN / NOT IMPLEMENTED.

No PASS status is claimed for any item in the second section. See `IMPLEMENTATION_STATUS.md` for the complete per-area status matrix.


## Additional source-level checks

- Android static integration contracts: 28/28 PASS, including update manifest validation, HTTPS-only downloads, bounded redirects, SHA-256, package/version inspection, FileProvider and Android Package Installer handoff.
- Worker update-manifest endpoint: mocked route tests PASS; no live release URL or Worker deployment.
- Android update installation is not device-tested; production release requires a persistent keystore and the CI release workflow.

- Built-in settings parity: all five stores accept independent updates to the shared monitoring fields, including price reference, seller/condition policy, speed, interval and once/continuous cycle mode.
- Android catalog generator: `npm run check:android-catalog` PASS; generated asset matches the shared catalog.
- Kotlin parser invocation: syntax diagnostics absent. This is not a type-check or Android build.
- Secret scan: no bot token, private key, or bearer credential pattern found in tracked source files.

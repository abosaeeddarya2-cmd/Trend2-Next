# Android upgrade and release contract

## Upgrade compatibility rules

Every upgrade must preserve this identity:

- `applicationId`: `com.trend2.app` (never change after first public installation).
- Release signing certificate: the exact same keystore and key alias for every release.
- `versionCode`: strictly increases for every published APK.
- `versionName`: human-readable release version; may be reset, but should normally increase.
- App data: do not uninstall the existing package as part of an update. Android's package installer replaces the APK while preserving app-private data when package ID and signer match.

If a future release adds or changes Room databases, include forward migrations and test upgrades from every released schema. Never introduce destructive fallback migrations in production. SharedPreferences, local files, encrypted device token, panel placement and browser state must remain in app-private storage and must not be cleared during an upgrade. A user-initiated uninstall is different and may delete local data.

## In-app update flow

1. Android requests `GET /app-updates/android/stable` from the configured HTTPS Worker origin.
2. Worker returns package name, version code/name, HTTPS APK URL, SHA-256, minimum supported version and release notes.
3. App rejects package mismatch, non-newer version code, invalid checksum, non-HTTPS URLs and malformed manifest.
4. APK downloads into app-private `files/updates/`; HTTPS redirects are manually followed only up to four hops and never downgrade to HTTP.
5. App checks the downloaded file's SHA-256 before making it available to the installer.
6. Android Package Installer asks the user to confirm installation. The Package Installer also validates that the APK signer matches the installed app. A different signer is rejected by Android; never work around that check.
7. After installation, app data remains in place. Open the app and confirm the new version from Settings/About.

This is a user-confirmed sideload update flow, not silent installation. `REQUEST_INSTALL_PACKAGES` is not suitable for every Google Play distribution scenario; if distributing through Google Play, use Play in-app updates instead and remove the sideload permission/flow where required by Play policy.

## Publishing a signed release

Create the release key once on a trusted computer and keep at least two secure offline backups:

```bash
keytool -genkeypair -v -keystore trend2-release.jks -alias trend2 \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 trend2-release.jks > trend2-release.jks.base64
```

Copy the base64 file contents into `ANDROID_KEYSTORE_BASE64` and set the three passwords/alias as the other Actions secrets. Never upload the `.jks` file into this chat, source repository, ZIP package, or Android app. Losing or replacing the key breaks in-place upgrades.

The repository workflow `.github/workflows/android-release.yml` builds a release only when all four GitHub Actions secrets exist:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

The keystore is a long-lived release asset. Back it up securely offline. Losing it means Android will reject future upgrades signed by a different key. Never commit the keystore or passwords. A `debug` build is for testing only and is not a production upgrade channel.

Run **Actions → Trend2 Next Android release → Run workflow**, choose `release`, and increment both `version_code` and `version_name`. The workflow verifies package ID and APK signature, calculates SHA-256, uploads the APK, and creates a GitHub Release.

## Publishing the update manifest through Cloudflare Worker

After a signed release, obtain the exact GitHub Release asset URL and SHA-256 from the workflow artifact/release. Configure these Worker variables (not repository source):

```text
ANDROID_UPDATE_VERSION_CODE=<strictly increasing integer>
ANDROID_UPDATE_VERSION_NAME=<release version>
ANDROID_UPDATE_APK_URL=https://github.com/<owner>/<repo>/releases/download/<tag>/app-release.apk
ANDROID_UPDATE_SHA256=<64 lowercase hex characters>
ANDROID_UPDATE_PACKAGE_NAME=com.trend2.app
ANDROID_UPDATE_MIN_SUPPORTED_VERSION_CODE=1
ANDROID_UPDATE_MANDATORY=false
ANDROID_UPDATE_RELEASE_NOTES=<short release notes>
```

The public endpoint is `/app-updates/android/stable`. It returns 404 until a valid release is published. Do not point the manifest at a debug APK. After publishing, test the complete flow on a device with the previous signed release installed, and verify that local app data and encrypted pairing survive the update.

## Important blockers for the current delivery

The current build environment has no Android SDK, Gradle installation, configured release keystore or network access to install Android build tools. Therefore no genuine APK can be produced in this session. The project includes the reproducible CI build and the in-app upgrade implementation, but the first APK must be built using the workflow on a repository with the persistent signing secrets configured. Do not invent or package a placeholder APK.

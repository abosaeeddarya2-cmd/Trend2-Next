# Trend2-Next permanent Android release signing

## Current release identity

- Application ID: `com.trend2.app`
- Permanent alias: `trend2-next-release`
- Key type: JKS, RSA 3072-bit
- Expected signing certificate SHA-256: `64:61:D0:BF:CD:E4:E8:92:04:13:C4:9D:D3:9C:5F:25:6B:07:8C:D1:39:D1:61:DE:C0:69:8E:78:A0:F9:3B:68`
- Build configured for this release: `versionCode=39`, `versionName=0.2.37`

The keystore and its passwords must never be committed to this repository. Keep two secure backups. Every future release must use this same private key and alias.

## One-time GitHub Actions setup

Open the repository on GitHub, then go to:

**Settings → Secrets and variables → Actions → New repository secret**

Create all four repository secrets below. Names must match exactly:

| Secret name | Value |
|---|---|
| `ANDROID_RELEASE_KEYSTORE_BASE64` | Base64 text of the binary `trend2-next-release.jks` file |
| `ANDROID_RELEASE_STORE_PASSWORD` | Store password from the private `KEY-INFORMATION.txt` file |
| `ANDROID_RELEASE_KEY_ALIAS` | `trend2-next-release` |
| `ANDROID_RELEASE_KEY_PASSWORD` | Key password from the private `KEY-INFORMATION.txt` file |

To create the Base64 text on Linux, macOS, or Termux, run this in the folder containing the JKS file:

```sh
base64 -w 0 trend2-next-release.jks > ANDROID_RELEASE_KEYSTORE_BASE64.txt
```

On macOS, use `base64 < trend2-next-release.jks | tr -d '\\n' > ANDROID_RELEASE_KEYSTORE_BASE64.txt`.

Open the resulting text file and copy its complete contents into the value field for `ANDROID_RELEASE_KEYSTORE_BASE64`. Do not upload the JKS or Base64 text to the repository. Do not send the passwords in chat or add them to source code.

## Build and verification

After all four secrets are saved, run the workflow from **Actions → Trend2 Next CI and Android release build → Run workflow** (or push a change to a branch covered by the workflow). The Release job validates the keystore password and alias, builds Release, checks the package ID and version, verifies APK signature scheme, and compares the APK signer certificate SHA-256 against the fixed expected fingerprint.

A Release APK is uploaded as `trend2-next-release-apk` only after all checks pass. The Debug APK is marked test-only and must not be delivered as an app update.

If the four secrets are absent, the CI can still run its source checks and Debug test build, but it intentionally skips Release and reports that no installable Release APK was produced.

## Version rule

Increase `versionCode` for every published build. Keep the package ID unchanged. Never regenerate or replace the permanent key for routine releases.

## Important migration warning

The earlier Build 38 artifact was built as a CI Debug APK. The new permanent Release certificate is different in purpose, and the current workflow did not record a comparison against the installed Build 38 signer. Android only accepts an in-place update when the signing identity is compatible. Back up/export important app data before a one-time switch to the permanent Release-signed installation. After that migration, later releases signed with this same permanent key can be installed as updates while retaining app data.

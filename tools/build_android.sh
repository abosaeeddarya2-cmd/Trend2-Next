#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BUILD_TYPE="${1:-debug}"
VERSION_NAME="${2:-0.1.0}"
VERSION_CODE="${3:-1}"

if [[ "$BUILD_TYPE" != "debug" && "$BUILD_TYPE" != "release" ]]; then
  echo "Usage: $0 [debug|release] [versionName] [versionCode]" >&2
  exit 2
fi
if ! [[ "$VERSION_CODE" =~ ^[1-9][0-9]*$ ]] || (( VERSION_CODE > 2100000000 )); then
  echo "versionCode must be a positive Android-compatible integer" >&2
  exit 2
fi
if ! command -v gradle >/dev/null 2>&1; then
  echo "Gradle is not installed. Install Gradle 8.9 or run .github/workflows/android-release.yml." >&2
  exit 3
fi
if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
  echo "ANDROID_HOME / ANDROID_SDK_ROOT is not set. Install Android SDK platform 35 and build-tools." >&2
  exit 3
fi

TASK="assembleDebug"
ARGS=("-PAPP_VERSION_NAME=$VERSION_NAME" "-PAPP_VERSION_CODE=$VERSION_CODE")
if [[ "$BUILD_TYPE" == "release" ]]; then
  TASK="assembleRelease"
  : "${RELEASE_STORE_FILE:?Set RELEASE_STORE_FILE to the persistent release keystore path}"
  : "${RELEASE_STORE_PASSWORD:?Set RELEASE_STORE_PASSWORD}"
  : "${RELEASE_KEY_ALIAS:?Set RELEASE_KEY_ALIAS}"
  : "${RELEASE_KEY_PASSWORD:?Set RELEASE_KEY_PASSWORD}"
  test -s "$RELEASE_STORE_FILE"
  ARGS+=("-PRELEASE_STORE_FILE=$RELEASE_STORE_FILE" "-PRELEASE_STORE_PASSWORD=$RELEASE_STORE_PASSWORD" "-PRELEASE_KEY_ALIAS=$RELEASE_KEY_ALIAS" "-PRELEASE_KEY_PASSWORD=$RELEASE_KEY_PASSWORD")
fi

gradle -p "$ROOT/apps/android" ":app:$TASK" --no-daemon "${ARGS[@]}"

APK="$ROOT/apps/android/app/build/outputs/apk/$BUILD_TYPE/app-$BUILD_TYPE.apk"
test -s "$APK" || { echo "APK output missing: $APK" >&2; exit 4; }
sha256sum "$APK" > "$APK.sha256"
printf 'APK: %s\n' "$APK"
cat "$APK.sha256"

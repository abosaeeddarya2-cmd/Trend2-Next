#!/usr/bin/env bash
set -Eeuo pipefail

command -v keytool >/dev/null 2>&1 || { echo "Install a Java 17+ JDK first." >&2; exit 1; }
command -v base64 >/dev/null 2>&1 || { echo "base64 utility is required." >&2; exit 1; }

OUTPUT="${1:-$HOME/.android/trend2-release.jks}"
mkdir -p "$(dirname "$OUTPUT")"
[[ ! -e "$OUTPUT" ]] || { echo "Refusing to overwrite existing keystore: $OUTPUT" >&2; exit 2; }

echo "This creates the permanent Trend2 Next release signing key."
echo "Use a unique strong password and keep two encrypted offline backups."
read -r -p "Key alias [trend2]: " ALIAS
ALIAS="${ALIAS:-trend2}"
keytool -genkeypair -v -keystore "$OUTPUT" -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 10000

echo
echo "Certificate fingerprint (copy SHA-256 value into GitHub secret ANDROID_SIGNING_CERT_SHA256):"
keytool -list -v -keystore "$OUTPUT" -alias "$ALIAS" | sed -n '/SHA256:/p'

B64_FILE="$OUTPUT.base64"
umask 077
base64 -w0 "$OUTPUT" > "$B64_FILE"
chmod 600 "$OUTPUT" "$B64_FILE"
echo
echo "Keystore: $OUTPUT"
echo "Base64 secret file: $B64_FILE"
echo "Never commit either file or upload it to chat."
echo "Store the keystore and its passwords in at least two secure offline backups."

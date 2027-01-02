#!/usr/bin/env bash
# Sign a Net Saver release APK with Zizo's official keystore.
# The keystore password is typed interactively (hidden) and is never
# written to disk, chat, or shell history by this script.
#
# Usage:
#   KS_PATH=/path/to/netsaver-release.jks bash sign-release.sh \
#     <unsigned-aligned.apk> <output.apk> <versionCode> <versionName> <public-apk-url>
#
# Example (v11):
#   KS_PATH="$HOME/netsaver-release.jks" bash sign-release.sh \
#     release/net-saver-v11-unsigned-aligned.apk \
#     "$HOME/workspace/your_files/net-saver/publish/net-saver.apk" 11 2.0 \
#     "https://github.com/ABDELAZIZAMR/net-saver/releases/latest/download/net-saver.apk"
set -euo pipefail
export JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME to your Android SDK}}"
BT="$SDK/build-tools/34.0.0"

UNSIGNED="${1:?unsigned aligned apk required}"
OUT="${2:?output apk required}"
VC="${3:?versionCode required}"
VN="${4:?versionName required}"
URL="${5:?public apk url required}"
KS_PATH="${KS_PATH:?set KS_PATH to your official keystore file}"
KS_ALIAS="${KS_ALIAS:-netsaver}"

[ -f "$UNSIGNED" ] || { echo "missing unsigned apk: $UNSIGNED" >&2; exit 1; }
[ -f "$KS_PATH" ] || { echo "missing keystore: $KS_PATH" >&2; exit 1; }

if [ -z "${KS_PASS:-}" ]; then
  read -r -s -p "Keystore password (hidden): " KS_PASS; echo
fi
KEY_PASS="${KEY_PASS:-$KS_PASS}"

mkdir -p "$(dirname "$OUT")"
"$BT/apksigner" sign --ks "$KS_PATH" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" \
  --out "$OUT" "$UNSIGNED"
unset KS_PASS KEY_PASS

"$BT/apksigner" verify --print-certs "$OUT"
SHA="$(sha256sum "$OUT" | cut -d' ' -f1)"
UPDATE_JSON="$(dirname "$OUT")/update.json"
cat > "$UPDATE_JSON" <<EOF
{"versionCode": $VC, "versionName": "$VN", "apkUrl": "$URL", "sha256": "$SHA", "notes": "ترشيد النت $VN — أول نسخة موقعة رسميًا"}
EOF
echo "Signed APK: $OUT"
echo "SHA-256: $SHA"
echo "update.json: $UPDATE_JSON"
cat "$UPDATE_JSON"

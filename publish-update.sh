#!/usr/bin/env bash
# Publish a Net Saver update: generates update.json next to the APK.
# Usage: ./publish-update.sh <apk> <versionCode> <versionName> <public-apk-url> [notes]
# Then upload BOTH the APK and update.json to the same fixed HTTPS location
# (e.g. a GitHub Release / any static host) and set the update.json URL once
# in the app (Protection tab). Every phone then checks it by itself.
set -euo pipefail
APK="$1"; VC="$2"; VN="$3"; URL="$4"; NOTES="${5:-}"
SHA="$(sha256sum "$APK" | cut -d' ' -f1)"
OUT="$(dirname "$APK")/update.json"
cat > "$OUT" <<EOF
{"versionCode": $VC, "versionName": "$VN", "apkUrl": "$URL", "sha256": "$SHA", "notes": "$NOTES"}
EOF
echo "wrote $OUT"
cat "$OUT"

#!/usr/bin/env bash
# Binary assets (fonts and launcher icons) are stored as .b64 text in Git
# because the available upload path is text-only. This restores them byte-for-byte.
set -euo pipefail
APP="$(cd "$(dirname "$0")" && pwd)"
find "$APP/app" -name '*.b64' -print0 | while IFS= read -r -d '' f; do
  base64 -d "$f" > "${f%.b64}"
done
if [ -f "$APP/emulator.png.b64" ]; then base64 -d "$APP/emulator.png.b64" > "$APP/emulator.png"; fi

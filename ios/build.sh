#!/bin/bash
# Build, install and launch on the booted simulator (or the one named by UDID). Extra arguments go to the app.
set -eu
cd "$(dirname "$0")"
UDID="${UDID:-$(xcrun simctl list devices booted | grep -oE '[0-9A-F-]{36}' | head -1)}"
[ -n "$UDID" ] || { echo "Boot a simulator first, for example: open -a Simulator" >&2; exit 1; }
xcodebuild -project Comma.xcodeproj -scheme Comma -destination "id=$UDID" -derivedDataPath build build 2>&1 \
    | grep -E "error|warning: unre|BUILD|\.swift:[0-9]+:[0-9]+: error" | grep -v "^note" | sort -u | head -60
APP=build/Build/Products/Debug-iphonesimulator/Comma.app
xcrun simctl install "$UDID" "$APP"
xcrun simctl terminate "$UDID" app.comma.companion.ios 2>/dev/null || true
xcrun simctl launch "$UDID" app.comma.companion.ios "$@"

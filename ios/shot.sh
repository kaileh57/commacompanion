#!/bin/bash
# Relaunch with the given arguments and save a screenshot: shot.sh <name> [wait] -- [app args]
set -eu
cd "$(dirname "$0")"
UDID="${UDID:-$(xcrun simctl list devices booted | grep -oE '[0-9A-F-]{36}' | head -1)}"
[ -n "$UDID" ] || { echo "Boot a simulator first, for example: open -a Simulator" >&2; exit 1; }
NAME="$1"; shift
WAIT=3
if [ "${1:-}" != "--" ] && [ $# -gt 0 ]; then WAIT="$1"; shift; fi
[ "${1:-}" = "--" ] && shift
xcrun simctl terminate "$UDID" app.comma.companion.ios 2>/dev/null || true
xcrun simctl launch "$UDID" app.comma.companion.ios "$@" >/dev/null
sleep "$WAIT"
mkdir -p shots
xcrun simctl io "$UDID" screenshot "shots/$NAME.png" >/dev/null 2>&1

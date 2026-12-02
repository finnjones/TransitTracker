#!/bin/sh
# Screenshots every shot in the catalogue (what the debug gallery lists) in the iOS Simulator,
# for comparing with the JVM harness (`./gradlew :app:ui:screenshots`) with
# compare-screenshots.swift. Run from the repository root, with the Demo app (Debug) installed
# on a booted simulator:
#
#   iosApp/scripts/screenshots.sh [device] [out-dir]
#
# device: a simulator UDID or "booted" (default). out-dir: default iosApp/build/screenshots.
# The shot names come from app/ui/build/screenshots/shots.csv, which the JVM harness writes.
# Each shot is opened with the app's debug-only `-ttShot <name>` launch argument, which draws
# it exactly as the harness does (see makeShotHost in app/ui/src/iosMain); the app creates
# tmp/tt-shot-ready in its container once the shot has drawn, and the screenshot follows that.
set -eu
device="${1:-booted}"
out="${2:-iosApp/build/screenshots}"
manifest="app/ui/build/screenshots/shots.csv"
bundle="app.transittracker.demo"
# Seconds to wait for a shot to draw before giving up on it.
timeout="${TT_SHOT_TIMEOUT:-60}"

[ -f "$manifest" ] || { echo "No $manifest: run ./gradlew :app:ui:screenshots first" >&2; exit 1; }
mkdir -p "$out"
ready="$(xcrun simctl get_app_container "$device" "$bundle" data)/tmp/tt-shot-ready"
# A fixed status bar, so screenshots differ only where the app does.
xcrun simctl status_bar "$device" override --time 9:41 --batteryState charged --batteryLevel 100 \
    --cellularBars 4 --wifiBars 3 --dataNetwork wifi >/dev/null 2>&1 || true

tail -n +2 "$manifest" | cut -d, -f1 | while read -r name; do
    rm -f "$ready"
    xcrun simctl launch --terminate-running-process "$device" "$bundle" -ttShot "$name" >/dev/null
    waited=0
    while [ ! -f "$ready" ]; do
        if [ "$waited" -ge "$((timeout * 10))" ]; then echo "$name: not drawn after ${timeout}s" >&2; break; fi
        sleep 0.1; waited=$((waited + 1))
    done
    # The marker follows the last frame Compose drew; give the screen a moment to show it.
    sleep 0.5
    xcrun simctl io "$device" screenshot --type=png "$out/$name.png" >/dev/null 2>&1
    echo "$name"
done
xcrun simctl terminate "$device" "$bundle" >/dev/null 2>&1 || true

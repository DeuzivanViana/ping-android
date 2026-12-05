#!/usr/bin/env bash
# Drives the debug build on an emulator and saves README screenshots to docs/screenshots/.
set -euo pipefail
PKG=dev.ping.app
OUT=docs/screenshots
mkdir -p "$OUT"

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb shell svc wifi enable || true
# Never show crash/ANR dialogs (the software-rendered emulator makes System UI slow).
adb shell settings put global hide_error_dialogs 1 || true
# Give System UI time to settle after boot.
sleep 60

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION || true
adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION || true

# Clean status bar.
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e fully true > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command network -e mobile hide > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null

# Tap "Wait" on any "isn't responding" dialog that still shows up.
dismiss_dialogs() {
  for _ in 1 2 3; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 0
    local xml bounds
    xml="$(adb shell cat /sdcard/ui.xml 2>/dev/null || true)"
    bounds="$(echo "$xml" | grep -o 'text="Wait"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | grep -o 'bounds="[^"]*"' | head -1 || true)"
    [ -z "$bounds" ] && return 0
    read -r x1 y1 x2 y2 < <(echo "$bounds" | tr -c '0-9' ' ')
    adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
    sleep 2
  done
}

shot() {
  sleep "$2"
  dismiss_dialogs
  sleep 1
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "saved $1.png"
}
open_screen() {
  adb shell am start -n $PKG/.MainActivity -e screen "$1" > /dev/null
}

adb shell am start -n $PKG/.MainActivity --ez demo true > /dev/null
sleep 15
# Start the (real) speed test in the background while the live charts fill up.
adb shell am start -n $PKG/.MainActivity --ez speedtest true -e screen home > /dev/null
shot home 50
open_screen devices; shot devices 4
open_screen device; shot device 4
open_screen speed; shot speed 8
open_screen nerd; shot nerd 4
adb shell am broadcast -a com.android.systemui.demo -e command exit > /dev/null
ls -la "$OUT"

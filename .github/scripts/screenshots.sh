#!/usr/bin/env bash
# Drives the debug build on an emulator and saves README screenshots to docs/screenshots/.
set -euo pipefail
PKG=dev.ping.app
OUT=docs/screenshots
mkdir -p "$OUT"

adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
adb shell svc wifi enable || true
sleep 10

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant $PKG android.permission.ACCESS_FINE_LOCATION || true
adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION || true

# Clean status bar.
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e mobile hide > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null

shot() {
  sleep "$2"
  adb exec-out screencap -p > "$OUT/$1.png"
  echo "saved $1.png"
}
open_screen() {
  adb shell am start -n $PKG/.MainActivity -e screen "$1" > /dev/null
}

adb shell am start -n $PKG/.MainActivity --ez demo true --ez speedtest true > /dev/null
# Let the live charts fill up and the speed test finish.
shot home 55
open_screen devices; shot devices 4
open_screen device; shot device 4
open_screen speed; shot speed 4
open_screen nerd; shot nerd 4
adb shell am broadcast -a com.android.systemui.demo -e command exit > /dev/null
ls -la "$OUT"

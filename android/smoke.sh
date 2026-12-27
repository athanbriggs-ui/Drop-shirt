#!/bin/bash
# Installs the APK on the running emulator, opens it and checks the page really shows up.
set -u
APK="$1"; OUT="${2:-smoke}"; PKG=app.stancemotion; mkdir -p "$OUT"; fail=0
adb install -r "$APK" || exit 1
check() {
  local ok=""
  for _ in $(seq 12); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1
    if grep -qi "Conditioning" "$OUT/$1.xml" 2>/dev/null; then ok=1; break; fi
    sleep 2
  done
  adb exec-out screencap -p > "$OUT/$1.png"
  if [ -n "$ok" ]; then echo "SMOKE $1: page visible"; else echo "SMOKE $1: BLANK"; fail=1; fi
}
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity; check first-open
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity; check reopen
# Android killing the app in the background, then the user coming back to it.
adb shell input keyevent KEYCODE_HOME; sleep 3; adb shell am kill $PKG; sleep 1
adb shell am start -W -n $PKG/.MainActivity; check after-kill
adb logcat -d > "$OUT/logcat.txt"
echo "--- app and page log"
grep -iE "chromium|AndroidRuntime|cr_|stancemotion" "$OUT/logcat.txt" | grep -v "avc:" | tail -60
exit $fail

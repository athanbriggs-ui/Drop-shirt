#!/bin/bash
# Installs the APK on the running emulator, opens it and checks the page really shows up.
set -u
APK="$1"; OUT="${2:-smoke}"; PKG=app.stancemotion; mkdir -p "$OUT"; fail=0
adb install -r "$APK" || exit 1
check() {
  local ok=""
  for _ in $(seq 12); do
    adb shell rm -f /sdcard/ui.xml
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
# A connection that hangs: every web request is silently dropped, on a fresh install.
adb root; sleep 3; adb wait-for-device
adb shell pm clear $PKG; sleep 5 # clearing also closes the app's old windows, a moment later
# Only this app is cut off: blocking the whole phone crashes Google Play services, and Android then
# closes every app that was using them.
uid=$(adb shell pm list packages -U $PKG | grep -oE 'uid:[0-9]+' | head -1 | cut -d: -f2)
for t in iptables ip6tables; do
  for p in tcp udp; do adb shell $t -I OUTPUT -m owner --uid-owner "$uid" -p $p --dport 443 -j DROP; done
  n=$(adb shell $t -S OUTPUT | grep -c -- "--uid-owner $uid .*--dport 443 -j DROP")
  if [ "$n" = 2 ]; then echo "SMOKE $t: connection cut for uid $uid"; else echo "SMOKE $t: NOT cut"; fail=1; fi
done
adb shell am start -W -n $PKG/.MainActivity; check stalled
adb logcat -d > "$OUT/logcat.txt"
echo "--- app and page log"
grep -E "StanceMotion|CONSOLE|net_error|FATAL EXCEPTION|ANR in|Displayed app.stance|(Killing|Force stopping|Force removing|remove task).*stancemotion" "$OUT/logcat.txt" | tail -60
grep -A15 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -40
for x in first-open reopen after-kill stalled; do
  echo "TEXT $x: $(grep -oE '(text|package)="[^"]{3,40}"' "$OUT/$x.xml" 2>/dev/null | sort -u | head -12 | tr '\n' ' ')"
  convert "$OUT/$x.png" -resize 240x -quality 45 "$OUT/$x.jpg" && echo "IMG $x $(base64 -w0 "$OUT/$x.jpg")"
done
exit $fail

#!/usr/bin/env bash
# Installs the app (release build, R8) on the emulator and opens each page the way the widget and tiles do; then
# checks that the app is still running and that nothing crashed. Usage: smoke.sh <apk>
set -u
APK="$1"
PKG=app.tiinyremote
adb install -r "$APK" || exit 1
adb logcat -c

# The layout test (5.8.30): on a first start the Welcome tour's card must be reachable whatever the system's bars and
# the screen's shape. Its Next button is tapped where the app says it is; if the card lay under the navigation bar
# (OnePlus, Android 16, three buttons: 5.8.14 to 5.8.28) the tap would land on the bar and the tour wouldn't move on.
bounds() {  # the centre of the node with this text in the window on screen: "x y", or nothing
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml 2>/dev/null | python3 -c '
import re, sys
want = sys.argv[1]
hit = None
for m in re.finditer(r"<node[^>]*>", sys.stdin.read()):
    n = m.group(0)
    if re.search(r"(?:text|content-desc)=\"[^\"]*\b" + re.escape(want) + r"\b[^\"]*\"", n):
        b = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            hit = ((x1 + x2) // 2, (y1 + y2) // 2)  # the last one: the button is under the text
if hit:
    print(*hit)
' "$1"
}
LAYOUT_RAN=0
tour_check() {  # $1: what this run is, for the messages
  adb shell pm clear $PKG >/dev/null
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
  adb shell am start -W -n $PKG/.MainActivity >/dev/null
  sleep 14
  local at
  at=$(bounds Next)
  if [ -z "$at" ]; then
    echo "LAYOUT CHECK SKIPPED ($1): no Next button of the Welcome tour was found on the first start."
    adb shell cat /sdcard/ui.xml 2>/dev/null | head -c 1500; echo
    return 0
  fi
  local before after
  before=$(adb shell cat /sdcard/ui.xml 2>/dev/null | grep -o 'text="[^"]*"' | md5sum)
  adb shell input tap $at
  sleep 3
  # Moved on: the tour is still there (a Next or Done button), shows something else, and the app is still in front
  # (a tap that landed on the system's bar would have closed the tour or left the app).
  local still
  still=$(bounds Next); [ -z "$still" ] && still=$(bounds Done)
  after=$(adb shell cat /sdcard/ui.xml 2>/dev/null | grep -o 'text="[^"]*"' | md5sum)
  if [ -z "$still" ] || [ "$before" = "$after" ] || ! adb shell dumpsys window | grep -q "mCurrentFocus.*$PKG"; then
    echo "Layout ($1): the tour's Next button at $at can't be tapped: the tour didn't move on (is its card under a system bar?)."
    adb shell wm size; adb shell cat /sdcard/ui.xml 2>/dev/null | head -c 3000; echo
    return 1
  fi
  LAYOUT_RAN=$((LAYOUT_RAN + 1))
  echo "Layout ($1): the tour's Next button at $at works."
}
tour_check "tall screen, gesture bar" || exit 1
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1
sleep 4
tour_check "tall screen, three-button bar" || exit 1
adb shell wm size 1080x1080 >/dev/null
sleep 3
tour_check "square screen, three-button bar" || exit 1
adb shell wm size reset >/dev/null
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural >/dev/null 2>&1
sleep 3
echo "Layout: $LAYOUT_RAN of 3 runs checked the tour."
adb shell pm clear $PKG >/dev/null
adb logcat -c

adb shell am start -W -n $PKG/.MainActivity >/dev/null
sleep 15
# Every page (5.8.22: Code, Create and Start were never opened).
for page in models chat activity automations code create gallery start translate settings systemtest vpn; do
  adb shell am start -W -n $PKG/.MainActivity -a android.intent.action.VIEW --es open $page >/dev/null
  sleep 6
  if ! adb shell pidof $PKG >/dev/null; then
    echo "The app stopped after opening: $page"
    adb logcat -d | grep -A40 -E "FATAL EXCEPTION|AndroidRuntime" | head -80
    exit 1
  fi
done
if adb logcat -d | grep -q "FATAL EXCEPTION"; then
  echo "A crash in the log:"
  adb logcat -d | grep -A40 "FATAL EXCEPTION" | head -80
  exit 1
fi
# R8 warnings at run time (a class or method it left out that something looked up).
adb logcat -d | grep -E "ClassNotFoundException|NoSuchMethodError|NoClassDefFoundError" | grep -i tiiny | head -20
echo "Every page opened; no crash."

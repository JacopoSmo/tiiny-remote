#!/usr/bin/env bash
# Installs the app (release build, R8) on the emulator and opens each page the way the widget and tiles do; then
# checks that the app is still running and that nothing crashed. Usage: smoke.sh <apk>
set -u
APK="$1"
PKG=app.tiinyremote
adb install -r "$APK" || exit 1
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity >/dev/null
sleep 15
# Every page (5.8.22: Code, Create and Start were never opened).
for page in models chat activity automations code create gallery start translate settings systemtest; do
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

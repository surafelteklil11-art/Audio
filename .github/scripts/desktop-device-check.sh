#!/usr/bin/env bash
set -euo pipefail
pkg=com.surafel.audio.desktop.workspace
out=app/build/desktop-device
mkdir -p "$out"
capture_results() {
  adb logcat -d -s PhoneDeskTest:I AndroidRuntime:E WindowManager:W > "$out/device.log" || true
  for file in desktop-geometry.txt mirrored-external.png mirrored-portrait-request.png desktop-browser-windows.png failure.png; do
    adb pull "/sdcard/Android/data/$pkg/files/$file" "$out/" 2>/dev/null || true
  done
}
trap capture_results EXIT
gradle :app:assembleDebug :app:assembleDebugAndroidTest -PdesktopSideBySide=true --stacktrace
adb install -t -r app/build/outputs/apk/debug/app-debug.apk
adb install -t -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings delete global overlay_display_devices
# Dismiss the stock first-use immersive-mode tutorial on this disposable emulator.
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am instrument -w -r -e class com.surafel.audio.desktop.DesktopDeviceTest -e deskEmulator true \
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/instrumentation.txt"
grep -Eq 'OK \(4 tests\)' "$out/instrumentation.txt"
if grep -Eq 'INSTRUMENTATION_STATUS_CODE: -[1-4]' "$out/instrumentation.txt"; then
  exit 1
fi

#!/usr/bin/env bash
set -euo pipefail
pkg=com.surafel.audio.desktop.tv
out=app/build/desktop-device
mkdir -p "$out"
capture_results() {
  adb logcat -d -s PhoneDeskTest:I AndroidRuntime:E WindowManager:W > "$out/device.log" || true
  for file in desktop-geometry.txt mirrored-external.png mirrored-portrait-request.png desktop-browser-windows.png tv-edges.png tv-camera.png failure.png; do
    adb pull "/sdcard/Android/data/$pkg/files/$file" "$out/" 2>/dev/null || true
  done
}
trap capture_results EXIT
gradle :app:assembleDebug :app:assembleDebugAndroidTest -PdesktopSideBySide=true --stacktrace
adb install -t -r app/build/outputs/apk/debug/app-debug.apk
adb install -t -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Exercise the same opt-in display service used on Android 13 devices.
manager=app/build/desktop-test-shizuku.apk
curl --fail --location --retry 3 --output "$manager" https://github.com/RikkaApps/Shizuku/releases/download/v13.6.0/shizuku-v13.6.0.r1086.2650830c-release.apk
echo "6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f  $manager" | sha256sum -c -
adb install -r "$manager"
manager_dir=$(adb shell pm path moe.shizuku.privileged.api | tr -d '\r' | sed -n 's,^package:\(.*\)/base.apk$,\1,p')
adb shell "$manager_dir/lib/x86_64/libshizuku.so"
adb shell pm grant "$pkg" moe.shizuku.manager.permission.API_V23
adb shell pm grant "$pkg" android.permission.CAMERA
adb shell settings delete global overlay_display_devices
# Dismiss the stock first-use immersive-mode tutorial on this disposable emulator.
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am instrument -w -r -e class com.surafel.audio.desktop.DesktopDeviceTest -e deskEmulator true \
  "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/instrumentation.txt"
grep -Eq 'OK \(6 tests\)' "$out/instrumentation.txt"
if grep -Eq 'INSTRUMENTATION_STATUS_CODE: -[1-4]' "$out/instrumentation.txt"; then
  exit 1
fi

#!/usr/bin/env bash
set -euo pipefail
mkdir -p screenshots
adb wait-for-device
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell screenrecord --time-limit 25 /sdcard/faragram.mp4 &
REC=$!
adb shell am start -n com.faragram.app/.MainActivity; sleep 4
adb exec-out screencap -p > screenshots/01-login.png
# tap phone field area, type demo number (dev backend not required for UI shots)
adb shell input tap 540 900; sleep 1; adb shell input text 09120000000; sleep 1
adb exec-out screencap -p > screenshots/02-login-filled.png
adb shell input keyevent 4; sleep 1
adb shell input swipe 540 1800 540 600 400; sleep 1
adb exec-out screencap -p > screenshots/03-login-scroll.png
wait $REC || true
adb pull /sdcard/faragram.mp4 screenshots/faragram.mp4 || true
ls -lh screenshots

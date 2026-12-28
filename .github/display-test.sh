#!/usr/bin/env bash
set -eu
cd source/app/build/outputs/apk
adb shell getprop ro.product.cpu.abilist
adb install -g github/debug/*.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --key-pass pass:android androidTest/github/debug/*.apk
adb install -t androidTest/github/debug/*.apk
adb shell pm list instrumentation | grep qplay
adb shell settings put global overlay_display_devices 1024x600/160
sleep 3
adb shell dumpsys display | grep -E 'DisplayDeviceInfo.*(Overlay|overlay)' || true
adb logcat -c
trap 'adb logcat -d -s DisplayProbe:I OPENHU:I AndroidRuntime:E | grep -E "DisplayProbe|QPlay/Screen|FATAL EXCEPTION|Caused by:|AndroidRuntime.*Exception" || true' EXIT
timeout 90 adb shell am instrument -w com.qplay.app.debug.test/com.qplay.test.DisplayProbe | tee probe.txt
adb logcat -d -s DisplayProbe:I OPENHU:I AndroidRuntime:E | grep -E 'DisplayProbe|QPlay/Screen|FATAL EXCEPTION|Caused by:|AndroidRuntime.*Exception' || true
grep -q 'probe=PASS' probe.txt

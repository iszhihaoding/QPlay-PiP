#!/usr/bin/env bash
set -eu
cd source/app/build/outputs/apk
adb shell getprop ro.product.cpu.abilist
adb install -g github/debug/*.apk
adb install -t androidTest/github/debug/*.apk
adb shell pm list instrumentation | grep qplay
adb logcat -c
timeout 90 adb shell am instrument -w com.qplay.app.debug.test/com.qplay.test.DisplayProbe | tee probe.txt
adb logcat -d -s DisplayProbe:I OPENHU:I AndroidRuntime:E | grep -E 'DisplayProbe|QPlay/Screen|FATAL EXCEPTION|Caused by:|AndroidRuntime.*Exception' || true
grep -q 'probe=PASS' probe.txt

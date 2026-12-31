#!/usr/bin/env bash
# Runs inside the booted emulator: switch the network off, install the shipped APK, open it, then
# run the instrumented tests. The two tests run as separate instrumentation runs with a force-stop
# between them, so the second one starts in a new process and proves the data was written to disk.
set -euo pipefail

adb shell cmd connectivity airplane-mode enable || true
adb shell svc wifi disable || true
adb shell svc data disable || true
echo "airplane_mode_on=$(adb shell settings get global airplane_mode_on)"
echo "--- INTERNET permission (expected: present, used only for the launch update check)"
adb shell dumpsys package com.hazem7deu.studyplanner | grep -i "permission.INTERNET" || echo "none requested"

adb install -r out/study-planner-1.0.apk
adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity
# the first WebView cold start on a software-rendered emulator is slow; give the page time to paint
sleep 30
adb exec-out screencap -p > emulator-launch.png

# The APK installed above was built with the build runner's debug keystore; this job builds its own,
# so remove the first one to avoid a signature clash.
adb uninstall com.hazem7deu.studyplanner || true

gradle :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon --stacktrace
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

echo "=== run 1: write today's entry through the UI"
adb shell am instrument -w \
  -e class 'com.hazem7deu.studyplanner.PlannerTest#plansATask' \
  com.hazem7deu.studyplanner.test/androidx.test.runner.AndroidJUnitRunner

echo "=== run 2: the question screens are honest about an empty bank"
adb shell am instrument -w \
  -e class 'com.hazem7deu.studyplanner.PlannerTest#questionScreensStartEmpty' \
  com.hazem7deu.studyplanner.test/androidx.test.runner.AndroidJUnitRunner

echo "=== kill the app, then run 3: read it back in a new process"
adb shell am force-stop com.hazem7deu.studyplanner
sleep 2
adb shell am instrument -w \
  -e class 'com.hazem7deu.studyplanner.PlannerTest#taskSurvivesRestart' \
  com.hazem7deu.studyplanner.test/androidx.test.runner.AndroidJUnitRunner

mkdir -p screenshots
for f in app-01-home app-02-task-sheet app-03-planned app-04-after-restart app-05-bank app-06-wrong; do
  adb exec-out run-as com.hazem7deu.studyplanner cat "files/$f.png" > "screenshots/$f.png" 2>/dev/null || true
done

# a plain screencap of the running app, independent of the test's own screenshots
adb shell am force-stop com.hazem7deu.studyplanner
adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity >/dev/null
sleep 12
adb exec-out screencap -p > screenshots/device-home.png
ls -l screenshots || true

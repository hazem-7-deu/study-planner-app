#!/usr/bin/env bash
# Runs on the emulator host: install the published 2.5, open it with the network up, and look for the
# update strip; then put the newest published build on top of it and look again.
set -euo pipefail
mkdir -p strip
adb shell cmd connectivity airplane-mode disable || true
adb shell svc wifi enable || true
adb shell svc data enable || true
sleep 5
echo "--- network"
adb shell ping -c 1 -W 5 api.github.com || true
curl -sL -o /tmp/v25.apk https://github.com/hazem-7-deu/study-planner-app/releases/download/v2.5/study-planner-2.5.apk
ls -l /tmp/v25.apk
adb install -r /tmp/v25.apk
adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity
sleep 45
adb exec-out screencap -p > strip/01-v25-launch.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/ui.xml > strip/ui-after-launch.xml 2>/dev/null || true
adb logcat -d > strip/logcat-launch.txt 2>/dev/null || true
echo "--- newest published build on top"
curl -sL -o /tmp/latest.apk https://github.com/hazem-7-deu/study-planner-app/releases/latest/download/study-planner.apk
ls -l /tmp/latest.apk
adb install -r /tmp/latest.apk
adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity
sleep 35
adb exec-out screencap -p > strip/02-after-update.png
adb shell uiautomator dump /sdcard/ui2.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/ui2.xml > strip/ui-after-update.xml 2>/dev/null || true
adb logcat -d > strip/logcat-after-update.txt 2>/dev/null || true
ls -l strip

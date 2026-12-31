#!/usr/bin/env bash
# On the emulator host: install the published 2.5, finish the first-run screen, then look at the home
# screen for the update strip; after that put the newest published build on top of it.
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
sleep 25
adb shell uiautomator dump /sdcard/setup.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/setup.xml > strip/ui-setup.xml 2>/dev/null || true
echo "--- finish the first-run screen"
adb shell input tap 160 290 || true
sleep 2
adb shell input text "Hazem" || true
sleep 2
adb shell input keyevent 66 || true
sleep 3
adb exec-out screencap -p > strip/00-after-setup.png
echo "--- give the update check time, then look at home"
sleep 30
adb exec-out screencap -p > strip/01-v25-home.png
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/ui.xml > strip/ui-after-launch.xml 2>/dev/null || true
adb logcat -d > strip/logcat-launch.txt 2>/dev/null || true
echo "--- newest published build on top"
curl -sL -o /tmp/latest.apk https://github.com/hazem-7-deu/study-planner-app/releases/latest/download/study-planner.apk
ls -l /tmp/latest.apk
adb install -r /tmp/latest.apk
adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity
sleep 25
adb exec-out screencap -p > strip/02-after-update.png
adb shell uiautomator dump /sdcard/ui2.xml >/dev/null 2>&1 || true
adb shell cat /sdcard/ui2.xml > strip/ui-after-update.xml 2>/dev/null || true
ls -l strip

#!/usr/bin/env bash
# On the emulator host: install the published 2.5, finish the first-run screen, then look at the home
# screen for the update strip; after that put the newest published build on top of it.
set -uo pipefail
mkdir -p strip
adb wait-for-device || true
adb shell cmd connectivity airplane-mode disable || true
adb shell svc wifi enable || true
adb shell svc data enable || true
sleep 6
echo "--- network"
timeout 30 adb shell ping -c 1 -W 5 api.github.com || true
curl -sL -o /tmp/v25.apk https://github.com/hazem-7-deu/study-planner-app/releases/download/v2.5/study-planner-2.5.apk
ls -l /tmp/v25.apk
timeout 120 adb install -r /tmp/v25.apk || echo "install failed"
timeout 60 adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity || true
sleep 30
timeout 30 adb exec-out screencap -p > strip/00-first-run.png || true
timeout 30 adb shell uiautomator dump /sdcard/setup.xml >/dev/null 2>&1 || true
timeout 30 adb shell cat /sdcard/setup.xml > strip/ui-setup.xml 2>/dev/null || true
echo "--- finish the first-run screen"
timeout 25 adb shell input tap 160 290 || echo "tap failed"
sleep 3
timeout 25 adb shell input text "Hazem" || echo "text failed"
sleep 3
timeout 25 adb shell input keyevent 66 || echo "enter failed"
sleep 4
timeout 30 adb exec-out screencap -p > strip/01-after-setup.png || true
echo "--- give the update check time, then look at home"
sleep 35
timeout 30 adb exec-out screencap -p > strip/02-v25-home.png || true
timeout 30 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
timeout 30 adb shell cat /sdcard/ui.xml > strip/ui-after-launch.xml 2>/dev/null || true
timeout 40 adb logcat -d > strip/logcat-launch.txt 2>/dev/null || true
echo "--- newest published build on top"
curl -sL -o /tmp/latest.apk https://github.com/hazem-7-deu/study-planner-app/releases/latest/download/study-planner.apk
ls -l /tmp/latest.apk
timeout 120 adb install -r /tmp/latest.apk || echo "second install failed"
timeout 60 adb shell am start -W -n com.hazem7deu.studyplanner/.MainActivity || true
sleep 25
timeout 30 adb exec-out screencap -p > strip/03-after-update.png || true
timeout 30 adb shell uiautomator dump /sdcard/ui2.xml >/dev/null 2>&1 || true
timeout 30 adb shell cat /sdcard/ui2.xml > strip/ui-after-update.xml 2>/dev/null || true
ls -l strip

#!/usr/bin/env bash
# On the emulator host: install the published OLD build, finish the first-run screen, and look at the
# home screen for the update strip; then put the newest published build on top and read الإعدادات.
# The point is the update check itself: OLD must be a build that contains the current check code and
# must be older than the newest release, or the strip has nothing to show.
set -uo pipefail
OLD="${OLD:-2.8}"
mkdir -p strip
REPO=hazem-7-deu/study-planner-app
PKG=com.hazem7deu.studyplanner/.MainActivity

say(){ echo "=== $*"; }
shot(){ timeout 40 adb exec-out screencap -p > "strip/$1.png" 2>/dev/null || echo "screencap $1 failed"; ls -l "strip/$1.png" 2>/dev/null; }
dump(){ timeout 40 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; timeout 40 adb shell cat /sdcard/ui.xml > "strip/$1.xml" 2>/dev/null || true; }
alive(){ for i in 1 2 3 4 5 6; do st=$(timeout 15 adb get-state 2>/dev/null || true); [ "$st" = "device" ] && return 0; sleep 5; done; return 1; }
# tap the centre of the first node whose content-desc or text matches $1
tap_desc(){
  python3 - "$1" <<'PY'
import re,sys,subprocess
want=sys.argv[1]
xml=subprocess.run(['timeout','40','adb','shell','cat','/sdcard/ui.xml'],capture_output=True,text=True).stdout
best=None
for m in re.finditer(r'<node[^>]*>',xml):
    n=m.group(0)
    d=re.search(r'content-desc="([^"]*)"',n); t=re.search(r'text="([^"]*)"',n)
    label=(d.group(1) if d else '')+'|'+(t.group(1) if t else '')
    if want in label:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b:
            x=(int(b.group(1))+int(b.group(3)))//2; y=(int(b.group(2))+int(b.group(4)))//2
            best=(x,y); break
if best: print('%d %d'%best)
PY
}

say "network"
adb wait-for-device || true
adb shell cmd connectivity airplane-mode disable || true
adb shell svc wifi enable || true
sleep 8
timeout 30 adb shell ping -c 1 -W 5 github.com || true

say "install published $OLD"
curl -sL -o /tmp/old.apk "https://github.com/$REPO/releases/download/v$OLD/study-planner-$OLD.apk"
ls -l /tmp/old.apk
timeout 180 adb install -r /tmp/old.apk || echo "install failed"
alive || { echo "emulator gone after install"; exit 1; }
timeout 60 adb shell am start -W -n $PKG || true
sleep 25
shot 00-first-run
dump setup
say "finish the first-run screen"
T=$(tap_desc "اكتب اسمك"); echo "field at: ${T:-none}"
[ -n "${T:-}" ] && timeout 25 adb shell input tap $T
sleep 3
timeout 25 adb shell input keyevent 36 29 54 33 41 || echo "keys failed"
sleep 2
timeout 25 adb shell input keyevent 66 || echo "enter failed"
sleep 6
shot 01-after-setup
say "wait for the update check, then read home"
sleep 30
shot 02-home-with-strip
dump home
grep -o 'نسخة جديدة[^<"]*' strip/home.xml | head -3 || true
timeout 40 adb logcat -d > strip/logcat-old.txt 2>/dev/null || true

say "install the newest published build on top"
curl -sL -o /tmp/latest.apk "https://github.com/$REPO/releases/latest/download/study-planner.apk"
ls -l /tmp/latest.apk
timeout 180 adb install -r /tmp/latest.apk || echo "second install failed"
alive || { echo "emulator gone after second install"; exit 1; }
timeout 60 adb shell am start -W -n $PKG || true
sleep 20
shot 03-after-update-home
dump home2
say "open الإعدادات and read the update row"
G=$(tap_desc "الإعدادات"); echo "gear at: ${G:-none}"
[ -n "${G:-}" ] && timeout 25 adb shell input tap $G
sleep 5
shot 04-settings
dump settings
grep -o 'إنت على آخر نسخة[^<"]*' strip/settings.xml | head -3 || true
grep -o 'جيت هاب رد[^<"]*' strip/settings.xml | head -3 || true
timeout 40 adb logcat -d > strip/logcat-new.txt 2>/dev/null || true
say "done"
ls -l strip

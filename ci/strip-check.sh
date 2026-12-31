#!/usr/bin/env bash
# On the emulator host: install the published OLD build, finish the first-run screen by itself,
# and look at the home screen for the update strip; then put the newest published build on top and
# read the update row in الإعدادات. OLD must be a build that carries the current check code and must
# be older than the newest release, or there is nothing for the strip to show.
set -uo pipefail
OLD="${OLD:-2.9}"
mkdir -p strip
REPO=hazem-7-deu/study-planner-app
ACT=com.hazem7deu.studyplanner/.MainActivity

say(){ echo "=== $*"; }
shot(){ timeout 40 adb exec-out screencap -p > "strip/$1.png" 2>/dev/null || echo "screencap $1 failed"; ls -l "strip/$1.png" 2>/dev/null; }
# dump the UI until it comes back with real content, up to $2 tries
dump(){
  for i in $(seq 1 "${2:-4}"); do
    timeout 40 adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    timeout 40 adb shell cat /sdcard/ui.xml > "strip/$1.xml" 2>/dev/null || true
    sz=$(wc -c < "strip/$1.xml" 2>/dev/null || echo 0)
    echo "dump $1 try $i: ${sz} bytes"
    [ "$sz" -gt 5000 ] && return 0
    sleep 5
  done
  return 1
}
# print the centre of the first node whose content-desc or text contains $1
find_node(){
  python3 - "$1" <<'PY'
import re,sys,subprocess
want=sys.argv[1]
xml=subprocess.run(['timeout','40','adb','shell','cat','/sdcard/ui.xml'],capture_output=True,text=True).stdout
for m in re.finditer(r'<node[^>]*>',xml):
    n=m.group(0)
    d=re.search(r'content-desc="([^"]*)"',n); t=re.search(r'text="([^"]*)"',n)
    label=(d.group(1) if d else '')+'|'+(t.group(1) if t else '')
    if want in label:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b:
            print('%d %d'%((int(b.group(1))+int(b.group(3)))//2,(int(b.group(2))+int(b.group(4)))//2)); sys.exit(0)
print('')
PY
}

say "network"
adb wait-for-device || true
adb shell cmd connectivity airplane-mode disable || true
adb shell svc wifi enable || true
sleep 8
timeout 30 adb shell ping -c 1 -W 5 github.com || true
timeout 30 adb shell ping -c 1 -W 5 api.github.com || true

say "install published $OLD"
curl -sL -o /tmp/old.apk "https://github.com/$REPO/releases/download/v$OLD/study-planner-$OLD.apk"
ls -l /tmp/old.apk
timeout 180 adb install -r /tmp/old.apk || echo "install failed"
timeout 60 adb shell am start -W -n $ACT || true
sleep 25
shot 00-first-run
say "finish the first-run screen: the name field has focus, so the keys and Enter land in it"
timeout 25 adb shell input keyevent 36 29 54 33 41 || echo "keys failed"
sleep 2
timeout 25 adb shell input keyevent 66 || echo "enter failed"
sleep 8
shot 01-after-setup
say "wait for the update check, then read the home screen"
sleep 40
shot 02-home-with-strip
dump home
echo "--- strip on home:"; grep -o 'نسخة جديدة[^"<]*' strip/home.xml | head -3 || true

say "install the newest published build on top"
curl -sL -o /tmp/latest.apk "https://github.com/$REPO/releases/latest/download/study-planner.apk"
ls -l /tmp/latest.apk
timeout 180 adb install -r /tmp/latest.apk || echo "second install failed"
timeout 60 adb shell am start -W -n $ACT || true
sleep 30
shot 03-after-update-home
dump home2

say "open الإعدادات and read the update row"
dump settings
G=$(find_node "الإعدادات"); echo "gear at: ${G:-none}"
if [ -n "$G" ]; then timeout 25 adb shell input tap $G; sleep 6; fi
dump settings
G2=$(find_node "افحص")
if [ -z "$G2" ]; then
  echo "settings sheet not open, trying again"
  timeout 25 adb shell input tap 160 290 || true
  sleep 3
  dump settings
fi
shot 04-settings
dump settings
echo "--- update row:"; grep -oE '(إنت على آخر نسخة|فيه نسخة أحدث|جيت هاب رد|الفحص ما وصلش)[^"<]*' strip/settings.xml | head -5 || true
say "done"
ls -l strip

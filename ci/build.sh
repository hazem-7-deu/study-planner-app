#!/usr/bin/env bash
# Builds the debug APK and publishes it as the v1.0 release asset.
set -euo pipefail

gradle :app:assembleDebug --no-daemon --stacktrace

mkdir -p out
cp app/build/outputs/apk/debug/app-debug.apk out/study-planner-1.0.apk   # the name the workflow and the emulator check use
cp app/build/outputs/apk/debug/app-debug.apk out/study-planner-1.1.apk   # the name the release asset carries
ls -l out
echo "apk_size_mb=$(du -m out/study-planner-1.0.apk | cut -f1)"

gh release create v1.1 --title "مذاكرتي 1.1" --notes-file RELEASE_NOTES.md || true
gh release upload v1.1 out/study-planner-1.1.apk --clobber
gh release view v1.1 --json assets --jq '.assets[] | {name, size}'

#!/usr/bin/env bash
# Builds the debug APK and publishes it as the v1.0 release asset.
set -euo pipefail

gradle :app:assembleDebug --no-daemon --stacktrace

mkdir -p out
cp app/build/outputs/apk/debug/app-debug.apk out/study-planner-1.0.apk
ls -l out
echo "apk_size_mb=$(du -m out/study-planner-1.0.apk | cut -f1)"

gh release create v1.0 --title "مذاكرتي 1.0" --notes-file RELEASE_NOTES.md || true
gh release upload v1.0 out/study-planner-1.0.apk --clobber
gh release view v1.0 --json assets --jq '.assets[] | {name, size}'

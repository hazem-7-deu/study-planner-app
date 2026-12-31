#!/usr/bin/env bash
# Builds the debug APK and publishes it under two names:
#   study-planner-<version>.apk  - the versioned asset for this release
#   study-planner.apk            - the stable name the durable link uses:
#                                  releases/latest/download/study-planner.apk
set -euo pipefail

APP_VERSION=1.3
TAG="v$APP_VERSION"

gradle :app:assembleDebug --no-daemon --stacktrace

mkdir -p out
cp app/build/outputs/apk/debug/app-debug.apk out/study-planner-1.0.apk   # legacy name the workflow and the emulator check use
cp app/build/outputs/apk/debug/app-debug.apk "out/study-planner-$APP_VERSION.apk"
cp app/build/outputs/apk/debug/app-debug.apk out/study-planner.apk      # stable, unversioned name
ls -l out
echo "apk_size_mb=$(du -m out/study-planner-1.0.apk | cut -f1)"

gh release create "$TAG" --title "مذاكرتي $APP_VERSION" --notes-file RELEASE_NOTES.md || true
gh release upload "$TAG" "out/study-planner-$APP_VERSION.apk" out/study-planner.apk --clobber
gh release view "$TAG" --json assets --jq '.assets[] | {name, size}'

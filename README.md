# مذاكرتي — offline study planner

A small offline Android app for organising a study schedule, in Arabic (RTL), dark, one column.

**Download:** [study-planner-1.0.apk](https://github.com/hazem-7-deu/study-planner-app/releases/latest/download/study-planner-1.0.apk)
(Android 5.0 or newer)

## What it does

- **الرئيسية (home)** — subject cards with their icons and points, then the selected subject's tasks
  for the chosen day: numbered rows with a time and a checkbox, a progress bar and a percentage.
  Below: the day's completion ring, streak and average tiles, and a month calendar.
- **المواد (subjects)** — every subject with all of its tasks, its own progress and points; subjects
  and tasks can be added, renamed, recoloured and deleted.
- **التقويم (calendar)** — a month grid with a dot on every day that has tasks; tapping a day lists
  its tasks with their checkboxes.
- **الإحصائيات (statistics)** — average completion, streak, totals, and a progress row per subject.

## How it is built

- `app/src/main/assets/app/index.html` — the whole app: one page, plain DOM, no framework, with the
  Arabic webfont bundled under `assets/app/fonts/` so it never needs the network.
- `app/src/main/java/.../MainActivity.java` — a WebView shell that serves the page through
  `WebViewAssetLoader` on `https://appassets.androidplatform.net/assets/app/index.html`, plus a
  small `AndroidStore` bridge that mirrors every save to `planner.json` in the app's private files
  (localStorage alone is flushed on Chromium's own schedule, which can drop the last edit if the app
  is killed).
- The manifest has **no INTERNET permission**, so the app cannot reach the network at all.

## Tests

`.github/workflows/build.yml` builds the APK on a GitHub runner and publishes it to the `v1.0`
release, then boots an Android 14 emulator with the network off and runs two instrumented tests as
two separate runs with a force-stop in between: the first writes today's entry through the real UI,
the second starts in a new process and asserts the entry is still there.

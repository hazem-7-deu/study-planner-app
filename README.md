# مذاكرتي — offline study planner

A small offline Android app for organising a study schedule, in Arabic (RTL), with a light purple
card design. One column with a bottom bar on a phone, a sidebar and up to three columns on a wide
screen.

**Download:** [study-planner.apk](https://github.com/hazem-7-deu/study-planner-app/releases/latest/download/study-planner.apk)
(Android 5.0 or newer). That link always serves the newest build; each release also keeps its own
`study-planner-<version>.apk`.

## What it does

- **First run** — asks for a name and one of eight drawn cartoon avatars, then never appears again.
  Both can be changed later in the settings.
- **الرئيسية (home)** — subject cards with their icons and points, then the selected subject's tasks
  for the chosen day: numbered rows with a time and a checkbox, a progress bar and a percentage.
  Below: the day's completion ring, streak and average tiles, and a month calendar.
- **المواد (subjects)** — every subject with all of its tasks, its own progress and points; subjects
  and tasks can be added, renamed, recoloured and deleted.
- **الأسئلة (questions)** — a question bank, opened by choosing a subject. The question screen shows
  one question, its answers, «تخطي السؤال» and «التالي»; submitting reveals the correct answer and
  marks the attempt, and the star saves a question for later. **Nothing ships with questions**, so
  this screen opens on an honest empty state until a bank is added (see below).
- **الأخطاء (mistakes)** — six subject squares with counts, then the questions got wrong in that
  subject, each with «حل مرة أخرى»; skipped questions sit in their own «متخطاة» group.
- **أسئلة مميزة (starred)** — the same shape for the questions he starred.
- **التقويم (calendar)** and **الإحصائيات (statistics)** — a month grid with dots on days that have
  tasks, and average completion, streak, totals and per-subject progress. Both are reachable from
  the home screen.

Everything is stored on the device: no account, no sign-in, no network.

## Question bank

Questions are data, not code, so a bank can be dropped in without touching the screens:

```json
{"version":1,"questions":[
  {"id":"chem-1-1","subject":"كيمياء","section":"نموذج 1",
   "text":"Which ion has the highest number of unpaired electrons?",
   "choices":["Fe2+","Fe3+","Mn2+","Zn2+"],"correct":1,
   "why":"Fe3+ is 3d5, so it has five unpaired electrons."}
]}
```

- `subject` must match a subject name in the app for the squares to count it.
- `correct` is the 0-based index of the right choice; a question without a valid one is dropped.
- `section` and `why` are optional; `why` is shown after submitting.

Two places are read, in this order: `questions.json` in the app's private files directory (the way
the instrumented test supplies a bank, and the way a bank can be updated without a new build), then
the bank built into the page (`window.QUESTION_BANK`, empty in this repository).

## How it is built

- `app/src/main/assets/app/index.html` — the whole app: one page, plain DOM, no framework, with the
  Arabic webfont bundled under `assets/app/fonts/` so it never needs the network.
- `app/src/main/java/.../MainActivity.java` — a WebView shell that serves the page through
  `WebViewAssetLoader` on `https://appassets.androidplatform.net/assets/app/index.html`, plus a
  small `AndroidStore` bridge that mirrors every save to `planner.json` in the app's private files
  (localStorage alone is flushed on Chromium's own schedule, which can drop the last edit if the app
  is killed) and serves the optional question bank.
- The manifest has **no INTERNET permission**, so the app cannot reach the network at all.
- Layout: bottom bar and one column below 700px; a right-hand sidebar from 700px; three columns from
  1040px.

## Tests

`.github/workflows/build.yml` builds the APK on a GitHub runner and publishes it to the release for
the version in `ci/build.sh` under both `study-planner-<version>.apk` and the stable
`study-planner.apk`, then boots an Android 14 emulator with the network off and runs three
instrumented tests as separate runs with force-stops in between: the first fills in the first-run
screen and writes today's entry through the real UI, the second checks the three question screens are
honest about an empty bank, and the third starts in a new process and asserts the entry is still
there.

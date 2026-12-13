# Native Kotlin Android app (Variant A: Day Strip and Ledger)

The native Kotlin and Jetpack Compose app in `android-app/`. It talks to the same Worker routes
as the web app (`src/app-api.ts`) with a Bearer session from Google sign-in (`/api/app/auth/google`
returning `calorietracker://auth/callback#token=...`) or `/sign-in/email`. It only builds and
runs on GitHub-hosted runners, so this recipe reads a CI run; it never builds on the VPS.

## Sub-features

- Sign in with Google (`signin_google`, launching `/api/app/auth/google` and receiving the
  `calorietracker://auth/callback#token=...` deep link) or email and password; the session is
  sealed with Tink in DataStore and survives a relaunch.
- Today's hero card: eaten kcal, `of 2,000 kcal goal`, `X left` or `X over`, one bar, and
  Protein, Carbs and Fat rows.
- The 7-day strip from `GET /api/app/days?days=7`: one tap shows that day from
  `GET /api/app/day?date=`.
- The meal ledger: time, name, portion, source badge (`Claude`, `ChatGPT · Photo`, `CLI`,
  `Manual`) and kcal. Tap a row to edit it, or swipe it left to delete it.
- Add food from the `+` button, delete from the edit sheet, and Undo within 30 seconds.

## How to get to it (user POV)

- Install the debug APK attached to the latest `kotlin-android-<run>` GitHub release, or the
  `calorie-kotlin-debug-apk` artifact of a pull request's `Android Kotlin app` run.
- Open Calorie Tracker, sign in, and the app opens on today.

## Driving it with verifier/drive.mjs

`verifier/drive.mjs` drives the web bundle, not this APK. The Android proof comes from
`.github/workflows/android-kotlin.yml`:

- `kotlin-checks` runs ktlint, detekt, `:domain:test` (the pure reducer and value class tests),
  `:app:testDebugUnitTest` (Worker JSON parsing, the Ktor client against a mock engine and the
  repository against a fake API), then builds the debug APK.
- `kotlin-emulator-proof` boots an Android 14 emulator with KVM and runs
  `scripts/kotlin-emulator-proof.sh`. That script starts the Worker on the runner, seeds an
  account with `scripts/kotlin-seed.mjs` (a Claude meal today over MCP and a meal yesterday), runs
  the Compose UI test in `android-app/app/src/androidTest/` against that Worker, then relaunches
  the app and screenshots the signed-in day screen.
- Read the `kotlin-emulator-proof` artifact: the screenshot and the log with one `PASS` or `FAIL`
  line per step and the instrumentation output ending in `OK (1 test)`.

## Gotchas

- `adb shell am instrument -w` exits 0 when a test fails. The script judges the run by its
  output; trust the `PASS` and `FAIL` lines, not the step colour alone.
- The emulator build points at `http://10.0.2.2:8788` (`-PapiBaseUrl`). Cleartext is allowed for
  that host in debug builds only; the release build and the default debug APK use HTTPS to the
  live Worker.
- Every add from the app lands on today, because the Worker stamps `eaten_at` and `local_date`
  at write time. Adding while yesterday is selected switches the screen to today.
- The emulator runs with animations off, which the app reads as reduced motion: every motion
  token collapses to 0 ms there.

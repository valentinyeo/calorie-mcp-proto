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
- The update banner at the top of every screen (CAMC-5): when a newer `kotlin-android-<N>`
  release exists, "Version v<N> is ready" with `Update now` (`update_now_button`), then a
  download bar, `Open settings` (`update_permission_button`) if installs from the app are off,
  `Install now` (`update_install_button`), or `Retry` (`update_retry_button`). The download
  goes to the app cache and Android's own installer finishes the update in place.
- The installed version label (CAMC-6): `v<VERSION_NAME>` with test tag `app_version`, shown on
  the sign-in card beside the heading and under the "Calorie Tracker" title on the day screen,
  and below `Sign out` on the failed screen or at the bottom while loading. The Android UI test
  asserts it is displayed on both the sign-in screen and the home screen, so every screenshot
  carries the build it came from.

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
  line per step and the instrumentation output ending in `OK (6 tests)`: the day journey plus
  the five update banner states.
- `kotlin-checks` also prints the APK's versionCode (the run number) and its signing
  certificate. Every released APK must show the same certificate SHA-256, or it will not
  install over the previous one.

## Gotchas

- `adb shell am instrument -w` exits 0 when a test fails. The script judges the run by its
  output; trust the `PASS` and `FAIL` lines, not the step colour alone.
- The emulator build points at `http://10.0.2.2:8788` (`-PapiBaseUrl`). Cleartext is allowed for
  that host in debug builds only; the release build and the default debug APK use HTTPS to the
  live Worker.
- Every add from the app lands on today, because the Worker stamps `eaten_at` and `local_date`
  at write time. Adding while yesterday is selected switches the screen to today.
- The emulator build is versionCode 1 and checks for updates at
  `http://10.0.2.2:8788/__no_releases`, which the runner's Worker answers 404, so the banner
  stays hidden and the UI test never calls GitHub. The released APK checks the GitHub Releases
  API and ignores the legacy Capacitor `android-<N>` tags.
- APKs released before CAMC-5 were signed with a throwaway runner key and are versionCode 1.
  A phone with one of those must uninstall it once; every APK after that updates in place.
- The emulator runs with animations off, which the app reads as reduced motion: every motion
  token collapses to 0 ms there.

#!/usr/bin/env bash
# Runs inside the android-emulator-runner step of .github/workflows/android-kotlin.yml on a
# GitHub-hosted ubuntu-24.04 runner with KVM. Never runs on our server.
#
# 1. Starts the Worker on the runner host (the emulator reaches it at 10.0.2.2:8788).
# 2. Seeds a test account through the real OAuth and MCP path: a Claude meal today, a meal yesterday.
# 3. Installs the native Kotlin debug APK and its androidTest APK.
# 4. Runs the Compose UI test (sign in, today's total, switch day, add, delete, undo) against that Worker.
# 5. Relaunches the app, which opens signed in on today, and screenshots the Variant A day screen.
#
# Writes proof/kotlin-emulator.txt and proof/kotlin-variant-a.png. Exits non-zero if the UI test
# fails or the signed-in day screen never shows.
set -euo pipefail

APP_APK=android-app/app/build/outputs/apk/debug/app-debug.apk
TEST_APK=android-app/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
PACKAGE=ai.hypertask.calorie
RUNNER=ai.hypertask.calorie.test/androidx.test.runner.AndroidJUnitRunner
PROOF=proof/kotlin-emulator.txt
SHOT=proof/kotlin-variant-a.png

mkdir -p proof
: > "$PROOF"
note() { printf '%s\n' "$*" | tee -a "$PROOF"; }

# The emulator runner installs the SDK under ANDROID_SDK_ROOT; make sure its adb is on PATH.
if ! command -v adb > /dev/null 2>&1; then
  sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  if [ -n "$sdk" ] && [ -x "$sdk/platform-tools/adb" ]; then
    PATH="$sdk/platform-tools:$PATH"
    export PATH
  fi
fi
command -v adb > /dev/null 2>&1 || { echo "adb is not on PATH"; exit 1; }

note "CAMC-3 native Kotlin app (Variant A) on Android. Commit ${GITHUB_SHA:-local}. Run at $(date -u +%Y-%m-%dT%H:%M:%SZ)."

npx wrangler d1 migrations apply calorie-mcp-proto --local
npx wrangler dev --ip 0.0.0.0 --port 8788 \
  --var PUBLIC_URL:http://127.0.0.1:8788 \
  --var SIGNUP_OPEN:1 \
  --var AUTH_SIGNING_SECRET:ci-only-not-a-production-secret > /tmp/worker.log 2>&1 &
worker=$!
seed_env=$(mktemp)
instrument_log=$(mktemp)
trap 'kill "$worker" 2>/dev/null || true; rm -f "$seed_env" "$instrument_log"' EXIT

for _ in $(seq 1 120); do
  if curl -sf http://127.0.0.1:8788/health > /dev/null; then
    break
  fi
  sleep 1
done
if ! curl -sf http://127.0.0.1:8788/health > /dev/null; then
  note "FAIL: the Worker did not start"
  cat /tmp/worker.log
  exit 1
fi
note "PASS: the Worker answers /health on the runner"

BASE=http://127.0.0.1:8788 node scripts/kotlin-seed.mjs "$seed_env" | tee -a "$PROOF"
# shellcheck disable=SC1090
. "$seed_env"

adb wait-for-device
for _ in $(seq 1 150); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    break
  fi
  sleep 2
done
note "Device: $(adb shell getprop ro.product.model | tr -d '\r'), Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r'))"

adb install -r "$APP_APK"
adb install -r "$TEST_APK"
note "PASS: installed $PACKAGE and its UI test APK"

# am instrument exits 0 even when a test fails, so the verdict comes from its output.
set +e
adb shell "am instrument -w \
  -e testEmail '$TEST_EMAIL' -e testPassword '$TEST_PASSWORD' \
  -e today '$TODAY' -e yesterday '$YESTERDAY' \
  -e todayKcal '$TODAY_KCAL' -e yesterdayKcal '$YESTERDAY_KCAL' \
  -e todayMeal '$TODAY_MEAL' -e yesterdayMeal '$YESTERDAY_MEAL' \
  $RUNNER" > "$instrument_log" 2>&1
set -e
note "== Compose UI test against the CI Worker"
sed "s/$TEST_PASSWORD/<redacted>/g" "$instrument_log" | tee -a "$PROOF"
instrumented=fail
if grep -q '^OK (' "$instrument_log" && ! grep -qE 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' "$instrument_log"; then
  instrumented=pass
fi
note "$([ "$instrumented" = pass ] && echo PASS || echo FAIL): sign in, today's Claude meal, switch day, add, delete and undo on the device"

# The session the test signed in with is still stored, so the app opens straight on today.
adb shell am start -W -n "$PACKAGE/.MainActivity" > /dev/null
hero=""
for _ in $(seq 1 30); do
  adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1 || true
  hero=$(adb shell cat /sdcard/window.xml 2>/dev/null | grep -o 'text="[^"]*" resource-id="day_hero_kcal"' | head -n 1 || true)
  if [ -n "$hero" ]; then
    break
  fi
  sleep 2
done
sleep 1
adb exec-out screencap -p > "$SHOT"
if [ -n "$hero" ]; then
  note "PASS: relaunched app opens signed in on today, hero shows $hero kcal; screenshot $SHOT"
else
  note "FAIL: the signed-in day screen did not show after relaunch; screenshot $SHOT"
  tail -n 40 /tmp/worker.log | tee -a "$PROOF"
fi

if [ "$instrumented" != pass ] || [ -z "$hero" ]; then
  exit 1
fi
note "Kotlin emulator proof complete"

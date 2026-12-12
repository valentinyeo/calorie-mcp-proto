#!/usr/bin/env bash
# Runs inside the android-emulator-runner step on a GitHub-hosted macOS runner: starts the Worker
# on the runner host, installs the APK in the emulator and drives it over the WebView DevTools
# protocol. Never runs on our server.
set -euo pipefail

# `adb` is not always on PATH on the macOS image. The emulator runner installs the SDK under
# ANDROID_SDK_ROOT, so prepend its platform-tools once and both this script and the node driver
# (which shells out to `adb`) find it. Same code path on Linux, where adb is already on PATH.
if ! command -v adb > /dev/null 2>&1; then
  sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
  if [ -x "$sdk/platform-tools/adb" ]; then
    PATH="$sdk/platform-tools:$PATH"
    export PATH
  fi
fi
command -v adb > /dev/null 2>&1 || { echo "adb is not on PATH"; exit 1; }

npx wrangler d1 migrations apply calorie-mcp-proto --local
npx wrangler dev --ip 0.0.0.0 --port 8788 --var PUBLIC_URL:http://127.0.0.1:8788 --var SIGNUP_OPEN:1 --var AUTH_SIGNING_SECRET:ci-only-not-a-production-secret > /tmp/worker.log 2>&1 &
worker=$!
trap 'kill "$worker" 2>/dev/null || true' EXIT

# The emulator reaches the runner host's Worker on 10.0.2.2, so it must listen on all interfaces.
for _ in $(seq 1 120); do
  if curl -sf http://127.0.0.1:8788/health > /dev/null; then
    break
  fi
  sleep 1
done
if ! curl -sf http://127.0.0.1:8788/health > /dev/null; then
  echo "the Worker did not start"
  cat /tmp/worker.log
  exit 1
fi

adb wait-for-device
# Boot completion is separate from "device visible": wait for the framework to finish.
for _ in $(seq 1 150); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    break
  fi
  sleep 2
done
adb shell getprop sys.boot_completed

adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.calorie.tracker/.MainActivity
sleep 12
node scripts/drive-device.mjs

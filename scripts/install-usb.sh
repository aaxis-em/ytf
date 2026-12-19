#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
export ANDROID_HOME="${ANDROID_HOME:-/home/aaxis-em/Android/Sdk}"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

if [[ ! -f "$APK" ]]; then
  echo "APK missing. Building debug APK first..."
  (cd "$ROOT" && ./gradlew assembleDebug)
fi

echo "Waiting for a USB phone with USB debugging enabled..."
adb wait-for-device
adb devices -l
adb install -r "$APK"
adb shell am start -n app.ytf/.MainActivity
echo "YTF launched on the phone."

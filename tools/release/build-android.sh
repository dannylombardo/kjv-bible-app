#!/bin/bash
# Tests the Android app and builds dist/kjv-bible.apk on this computer (Linux, Java 17 or 21). About 4 minutes.
# Installs the Android SDK first when there is none.
# KJV_AUDIO is the folder made by tools/pack_audio.py. Without it the app has no voices.
set -euo pipefail
cd "$(dirname "$0")/../.."
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
if [ ! -d "$ANDROID_HOME/platforms/android-35" ]; then
  tmp="$(mktemp -d)"
  site=https://dl.google.com/android/repository
  zip="$(curl -fsSL $site/repository2-3.xml | grep -o 'commandlinetools-linux-[0-9]*_latest.zip' | sort -V | tail -1)"
  curl -fsSL "$site/$zip" -o "$tmp/tools.zip"
  unzip -q "$tmp/tools.zip" -d "$tmp"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  mv "$tmp/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  manager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  (yes || true) | "$manager" --licenses > /dev/null 2>&1 || true
  "$manager" "platforms;android-35" "build-tools;35.0.0" "platform-tools" > /dev/null
  rm -rf "$tmp"
fi
BUILD_NUMBER="$(tools/release/build-number.sh)"
export BUILD_NUMBER
./gradlew --no-daemon -I tools/release/mirror.gradle testDebugUnitTest assembleRelease
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/kjv-bible.apk
"$ANDROID_HOME"/build-tools/35.0.0/aapt2 dump badging dist/kjv-bible.apk | grep "^package"

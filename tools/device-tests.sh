#!/usr/bin/env bash
# Run the on-device tests (app/src/androidTest) on a connected TV or emulator without uninstalling the app
# afterwards (Gradle's connectedDebugAndroidTest would remove the signed-in debug app).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
adb=${ADB:-adb}
./gradlew -q :app:assembleDebug :app:assembleDebugAndroidTest
"$adb" install -r app/build/outputs/apk/debug/*-debug.apk >/dev/null
"$adb" install -r -t app/build/outputs/apk/androidTest/debug/*-androidTest.apk >/dev/null
out=$("$adb" shell am instrument -w -r org.homemedia.tv.debug.test/androidx.test.runner.AndroidJUnitRunner)
echo "$out" | grep -E "stack=|OK \(|FAILURES|Tests run" || true
echo "$out" | grep -q "OK (" 

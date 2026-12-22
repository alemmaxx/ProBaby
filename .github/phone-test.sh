#!/bin/bash
mkdir -p shots
adb logcat -c
gradle -p android assembleDebug assembleDebugAndroidTest --no-daemon -q || exit 1
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout 400 adb shell am instrument -w com.probaby.app.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb pull /sdcard/Android/data/com.probaby.app/files/. shots/
adb logcat -d | grep -E "AndroidRuntime|FATAL|probaby|DEBUG  " | tail -300 > shots/log.txt
grep -q "^OK (" shots/result.txt

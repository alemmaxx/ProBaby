#!/bin/bash
mkdir -p shots
adb logcat -c
npx -y firebase-tools@13 emulators:start --only firestore --project kukusanmy > shots/meet.txt 2>&1 &
for i in $(seq 60); do curl -s localhost:8080 >/dev/null && break; sleep 2; done
gradle -p android assembleDebug assembleDebugAndroidTest --no-daemon -q || exit 1
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout 600 adb shell am instrument -w com.probaby.app.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb pull /sdcard/Android/data/com.probaby.app/files/. shots/
adb logcat -d | grep -E "AndroidRuntime|FATAL|probaby|DEBUG  " | tail -300 > shots/log.txt
grep -q "^OK (" shots/result.txt

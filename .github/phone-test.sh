#!/bin/bash
mkdir -p shots
mkdir -p feed; head -c 3000000 /dev/urandom > feed/new.apk; echo '{"code":999,"file":"new.apk","mb":"3","sha256":"00"}' > feed/version.json; python3 -m http.server 8090 --directory feed >/dev/null 2>&1 &
adb shell settings put global hide_error_dialogs 1   # the emulator's own launcher sometimes hangs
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


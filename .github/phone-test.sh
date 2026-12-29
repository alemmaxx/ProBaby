#!/bin/bash
mkdir -p shots
mkdir -p feed; head -c 3000000 /dev/urandom > feed/new.apk; echo '{"code":999,"file":"new.apk","mb":"3","sha256":"00"}' > feed/version.json; python3 -m http.server 8090 --directory feed >/dev/null 2>&1 &
adb shell settings put global hide_error_dialogs 1   # the emulator's own launcher sometimes hangs
adb logcat -c
adb shell settings put system screen_off_timeout 1800000
echo 'TOYYIBPAY_SECRET_KEY=test' > functions/.secret.local; echo 'TOYYIB_URL=http://127.0.0.1:8091' > functions/.env.local
python3 .github/fake-toyyib.py >/dev/null 2>&1 &
(cd functions && npm install --no-audit --no-fund --silent)
npx -y firebase-tools@14 emulators:start --only firestore,functions,auth --project kukusanmy > shots/meet.txt 2>&1 &
for i in $(seq 90); do grep -q "All emulators ready" shots/meet.txt && break; sleep 2; done
G="gradle -p android assembleDebug assembleDebugAndroidTest --no-daemon -q"; $G || { sleep 60; $G; } || exit 1
adb install -r -g android/app/build/outputs/apk/debug/app-debug.apk
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout 1200 adb shell am instrument -w com.probaby.app.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb pull /sdcard/Android/data/com.probaby.app/files/. shots/
# the baby phone must go on after the app is swiped away
P=com.probaby.app
swipe() {
  adb root; sleep 3; adb wait-for-device
  adb shell dumpsys deviceidle whitelist +$P; adb shell am force-stop $P; for x in CAMERA RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$x; done
  D=/data/data/$P; U=$(adb shell stat -c %U $D | tr -d '\r')
  adb shell "rm -f $D/files/clips/*; echo '<map><int name=\"rec\" value=\"3\" /></map>' > $D/shared_prefs/pb.xml; chown $U:$U $D/shared_prefs/pb.xml"
  adb shell am start -W -n $P/.BabyActivity; sleep 12
  A=$(adb shell pidof $P); adb shell input keyevent HOME; sleep 2
  T=$(adb shell am stack list | grep -oE "taskId=[0-9]+: $P" | grep -oE "[0-9]+" | head -1); echo "task $T pid $A"
  adb shell am stack remove $T; sleep 25
  echo "left in recents: $(adb shell am stack list | grep -c "$P/")"
  B=$(adb shell pidof $P); S1=$(adb shell "cat $D/files/clips/*.part | wc -c" | tr -d '\r'); sleep 8; S2=$(adb shell "cat $D/files/clips/*.part | wc -c" | tr -d '\r')
  echo "pid after $B, recording $S1 -> $S2 bytes, listening: $(adb shell netstat -ltn 2>/dev/null | grep -c 47815)"
  [ -n "$B" ] && [ "$A" = "$B" ] && [ "$S2" -gt "$S1" ] && echo "SWIPE OK"
}
# nothing going on: swiping closes everything
idle() {
  D=/data/data/$P; U=$(adb shell stat -c %U $D | tr -d '\r')
  for w in Baby Parent; do
    adb shell am force-stop $P
    adb shell "echo '<map><string name=\"pair\">PROBABY1|abcdefgh|AAAAAAAAAAAAAAAAAAAAAA|10.0.2.99|47815</string></map>' > $D/shared_prefs/pb.xml; chown $U:$U $D/shared_prefs/pb.xml"
    adb shell am start -W -n $P/.${w}Activity >/dev/null; sleep 8
    R1=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*${w}Service"); adb shell input keyevent HOME; sleep 2
    T=$(adb shell am stack list | grep -oE "taskId=[0-9]+: $P" | grep -oE "[0-9]+" | head -1); adb shell am stack remove $T; sleep 5
    R2=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*${w}Service"); echo "$w idle: running before $R1, after swipe $R2"
    [ "$R1" -gt 0 ] && [ "$R2" = 0 ] && echo "IDLE $w OK"
  done
}
# a baby phone that has been paired waits for its parent, also after a swipe
waits() {
  D=/data/data/$P; U=$(adb shell stat -c %U $D | tr -d '\r'); adb shell am force-stop $P
  adb shell "echo '<map><boolean name=\"paired\" value=\"true\" /></map>' > $D/shared_prefs/pb.xml; chown $U:$U $D/shared_prefs/pb.xml"
  adb shell am start -W -n $P/.BabyActivity >/dev/null; sleep 8; adb shell input keyevent BACK; sleep 3
  R1=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); adb shell input keyevent HOME; sleep 2
  T=$(adb shell am stack list | grep -oE "taskId=[0-9]+: $P" | grep -oE "[0-9]+" | head -1); [ -n "$T" ] && adb shell am stack remove $T; sleep 8
  R2=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); echo "paired: after back $R1, after swipe $R2"
  [ "$R1" -gt 0 ] && [ "$R2" -gt 0 ] && echo "WAITS OK"
}
(swipe; idle; waits) 2>&1 | tee shots/swipe.txt
bash .github/owner-test.sh 2>&1 | tee shots/owner.txt
adb logcat -d | grep -E "AndroidRuntime|FATAL|probaby|DEBUG  " | tail -300 > shots/log.txt; adb logcat -d -s pbfar:I pb:I | tail -200 > shots/far.txt
# empty battery: the phone restarts and the baby phone goes back to work by itself, nobody touches it
boots() {
  D=/data/data/$P; U=$(adb shell stat -c %U $D | tr -d '\r'); adb shell am force-stop $P; adb shell appops set $P SYSTEM_ALERT_WINDOW allow
  adb shell "rm -f $D/files/clips/*; echo '<map><boolean name=\"paired\" value=\"true\" /><boolean name=\"napped\" value=\"true\" /><int name=\"rec\" value=\"3\" /></map>' > $D/shared_prefs/pb.xml; chown $U:$U $D/shared_prefs/pb.xml"
  adb shell am start -W -n $P/.BabyActivity >/dev/null; sleep 10; echo "before: $(adb shell cat $D/shared_prefs/pb.xml | grep -c 'babyOn. value=.true')"
  adb shell settings put system screen_off_timeout 15000; adb shell settings put global stay_on_while_plugged_in 0; adb shell sync; adb reboot; sleep 15; timeout 200 adb wait-for-device; for i in $(seq 1 80); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done
  sleep 60; adb root; sleep 3; timeout 60 adb wait-for-device; adb exec-out screencap -p > shots/boot.png
  adb shell settings put global stay_on_while_plugged_in 0; adb shell svc power stayon false; adb shell settings put system screen_off_timeout 15000      # the emulator sets it to "never" at every start
  for i in $(seq 1 24); do adb shell dumpsys power | grep -q "mWakefulness=Awake" || break; sleep 5; done
  adb shell dumpsys power | grep -E "mWakefulness=|mStayOn=|mScreenOffTimeoutSetting|WAKE_LOCK|mUserActivitySummary" > shots/power.txt; adb shell dumpsys window | grep -E "mHoldScreen|mCurrentFocus|KEEP_SCREEN" >> shots/power.txt; echo "waited $i"
  S1=$(adb shell "cat $D/files/clips/* | wc -c" | tr -d '\r'); sleep 10; S2=$(adb shell "cat $D/files/clips/* | wc -c" | tr -d '\r')
  R=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); W=$(adb shell dumpsys power | grep -o "mWakefulness=[A-Za-z]*" | head -1); echo "screen $W"; echo "after restart: service $R, recording $S1 -> $S2, listening $(adb shell netstat -ltn 2>/dev/null | grep -c 47815)"
  adb logcat -d | grep -E "AndroidRuntime|probaby" | tail -60 > shots/bootlog.txt
  # the phone freezes the app, then the alarm wakes it: it notices, and records again
  adb shell dumpsys alarm > shots/alarm.txt; K=$(grep -A14 "com.probaby.app.GUARD" shots/alarm.txt | grep -ci "alarm clock\|AlarmClockInfo"); echo "wake-up clock kind: $K"
  echo "guard set: $(adb shell dumpsys alarm | grep -c 'com.probaby.app.GUARD')"; I=$(adb shell pidof $P | tr -d '\r'); adb logcat -c; adb shell kill -STOP $I; sleep 60; adb shell kill -CONT $I; adb shell am broadcast -n $P/.Boot -a com.probaby.app.GUARD >/dev/null; sleep 12
  G=$(adb logcat -d | grep -c "baby: slept"); L=$(adb shell netstat -ltn 2>/dev/null | grep -c 47815); echo "frozen: noticed $G, listening $L"
  # the app is closed by the phone: it opens again by itself
  adb shell kill -9 $(adb shell pidof $P | tr -d '\r'); sleep 8; adb shell am broadcast -n $P/.Boot -a com.probaby.app.GUARD >/dev/null; sleep 25; N=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); S3=$(adb shell "cat $D/files/clips/* | wc -c" | tr -d '\r'); sleep 10; S4=$(adb shell "cat $D/files/clips/* | wc -c" | tr -d '\r'); echo "closed: service $N, recording $S3 -> $S4"
  adb exec-out screencap -p > shots/closed.png; adb logcat -d | grep -E "AndroidRuntime|ANR in|pbfar|WakeActivity|BabyService|Background activity" | tail -40 > shots/guardlog.txt
  # nothing came up right after the restart: the second try does it
  adb shell am force-stop $P; adb shell appops set $P SYSTEM_ALERT_WINDOW ignore; adb shell am broadcast --include-stopped-packages -n $P/.Boot -a android.intent.action.BOOT_COMPLETED >/dev/null; sleep 5; Z0=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); adb shell appops set $P SYSTEM_ALERT_WINDOW allow
  for i in $(seq 1 24); do adb shell dumpsys activity services $P | grep -q "ServiceRecord.*BabyService" && break; sleep 5; done; sleep 5; Z=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); echo "second try: before $Z0, after $Z ($((i * 5)) s)"
  # the phone blocked the start after a restart: opening the app is enough, and it says what to allow
  adb shell am force-stop $P; adb shell "sed -i -e 's/name=.runBoot. value=.[0-9]*./name=\"runBoot\" value=\"99\"/' -e 's/name=.seenBoot. value=.[0-9]*./name=\"seenBoot\" value=\"1\"/' $D/shared_prefs/pb.xml"; adb shell am start -n $P/.MainActivity >/dev/null; sleep 15
  adb exec-out screencap -p > shots/blocked.png; X=$(adb shell cat $D/shared_prefs/pb.xml | grep -c 'name="why" value="1"'); Y=$(adb shell dumpsys activity services $P | grep -c "ServiceRecord.*BabyService"); echo "blocked: known $X, running $Y"
  [ "$K" -gt 0 ] && [ "$Z" -gt 0 ] && [ "$X" -gt 0 ] && [ "$Y" -gt 0 ] && [ "$G" -gt 0 ] && [ "$L" -gt 0 ] && [ "$N" -gt 0 ] && [ "$S4" -gt "$S3" ] && [ "$R" -gt 0 ] && [ "$S2" -gt "$S1" ] && [[ "$W" != *Awake* ]] && echo "BOOT OK"
}
boots 2>&1 | tee shots/boot.txt
grep -q "^BOOT OK" shots/boot.txt && grep -q "^OK (" shots/result.txt && [ $(grep -c "OK$" shots/swipe.txt) = 4 ] && grep -q "^OWNER OK" shots/owner.txt

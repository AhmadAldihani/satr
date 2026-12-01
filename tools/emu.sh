#!/bin/bash
# Runs inside the Android emulator job: installs سطر, grants the two permissions like the setup
# tool does, runs the tests in English, then switches the whole TV to Arabic and runs them again.
set -x
# the test video for the built-in player, reachable from the emulator at 10.0.2.2:8000
python3 -m http.server 8000 --directory media > /dev/null 2>&1 < /dev/null &
SRV=$!
adb wait-for-device
adb shell wm size 1920x1080
adb shell wm density 320
adb install -r satr-tv.apk || exit 1
adb shell appops set com.satr.tv SYSTEM_ALERT_WINDOW allow
adb shell cmd notification allow_listener com.satr.tv/com.satr.tv.MediaListener
adb shell pm grant com.satr.tv android.permission.POST_NOTIFICATIONS
adb shell pm grant com.satr.tv android.permission.RECORD_AUDIO
adb shell appops set com.satr.tv PROJECT_MEDIA allow
adb logcat -c
adb forward tcp:8765 tcp:8765
adb shell am start -W -n com.satr.tv/.MainActivity
sleep 6
python3 tools/tv-test.py en 1; R1=$?

# Arabic system language (lesson 3)
adb root; sleep 4; adb wait-for-device
adb shell setprop persist.sys.locale ar-SA
adb shell setprop ctl.restart zygote
sleep 15; adb wait-for-device
for i in $(seq 1 60); do adb shell pm path com.satr.tv >/dev/null 2>&1 && [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 15
adb shell getprop persist.sys.locale
adb shell am get-config | grep -o "ar-r[A-Z]*" | head -1
adb shell wm size 1920x1080
adb shell wm density 320
adb forward tcp:8765 tcp:8765
adb shell am start -W -n com.satr.tv/.MainActivity
sleep 8
python3 tools/tv-test.py ar 0; R2=$?
adb logcat -d -s Satr:* SatrWeb:* SatrUpdate:* AndroidRuntime:* > logcat.txt
echo "english=$R1 arabic=$R2"
kill $SRV 2>/dev/null
exit $((R1 + R2))

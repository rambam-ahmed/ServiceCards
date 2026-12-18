#!/bin/bash
# Drives the built app on an emulator: seed a word, start, take a photo, pull the result.
P=com.ar.watermarkcamera
mkdir -p shots; adb root; sleep 4; adb wait-for-device
adb install -g "${TEST_APK:-apk/AR-Camera.apk}"
adb logcat -G 16M; adb logcat -c
tap(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
  xy=$(python3 - "$1" <<'PY'
import re,sys
m=re.search(r'resource-id="[^"]*:id/%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%sys.argv[1],open('u.xml').read())
a=list(map(int,m.groups())) if m else [0]*4
print((a[0]+a[2])//2,(a[1]+a[3])//2)
PY
); echo "tap $1 $xy"; adb shell input tap $xy; }
shot(){ adb exec-out screencap -p > shots/$1.png; }
adb shell am start -W -n $P/.MainActivity; sleep 12; shot 1-first-open
tap start; sleep 2; shot 2-empty-word
adb shell am force-stop $P
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r')
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="text">تصوير أحمد Nile</string><int name="color" value="-5317" /></map>\n' > mark.xml
adb shell mkdir -p /data/data/$P/shared_prefs; adb push mark.xml /data/data/$P/shared_prefs/mark.xml
adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -RF /data/data/$P"
adb shell am start -W -n $P/.MainActivity; sleep 10; shot 3-arabic-word
tap start; sleep 3; shot 4-camera
tap shutter; sleep 10; shot 5a-adjust
tap zoomIn; tap zoomIn; tap zoomIn; tap zoomIn
adb shell input swipe 700 1000 300 800 800; sleep 1; shot 5b-zoomed
tap done; sleep 8; shot 5c-review
tap caption; sleep 2; adb shell input text "Hello%sfrom%sCairo"; sleep 1; adb shell input keyevent 4; sleep 1; tap requester; adb shell input text "RequesterOmar"; sleep 2; shot 6-typing
tap share; sleep 5; shot 7-share-sheet
adb shell dumpsys activity activities | grep -iE "EXTRA_TEXT|SEND|Chooser" | head -20 > shots/intent.txt
adb shell input keyevent 4; sleep 2
tap save; sleep 5; shot 7b-saved
tap again; sleep 2; tap flip; sleep 6; tap shutter; sleep 10; tap done; sleep 8
tap again; sleep 2; shot 8-unsaved-warning; adb shell input keyevent 4; sleep 1
tap caption; adb shell input text "Draft%sAlex%s123"; sleep 1; adb shell input keyevent 3; sleep 3
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; sleep 10; shot 9-draft-restored
tap save; sleep 5; tap again; sleep 2
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; sleep 8; tap start; sleep 2
tap search; sleep 3; shot 10-search-empty
tap query; adb shell input text "nile%scairo"; sleep 3; shot 11-results
tap row; sleep 4; shot 12-record
tap detailShare; sleep 4; shot 13-record-share; adb shell input keyevent 4; sleep 2
tap detailDelete; sleep 2; shot 14-delete-ask; adb shell input keyevent 4; sleep 1
tap closeDetail; sleep 1; adb shell input text "zzz"; sleep 2; shot 15-no-results
{ echo "gallery:"; adb shell content query --uri content://media/external/images/media --projection _data
  echo "vault:"; adb shell ls -la /data/data/$P/files/vault /data/data/$P/databases
  echo "plain text or jpeg found in storage (want none):"
  adb shell "grep -rlE 'Cairo|Alex|RequesterOmar|Nile|JFIF' /data/data/$P/files /data/data/$P/databases"
  echo "end"; } > shots/files.txt 2>&1
adb logcat -d --pid=$(adb shell pidof $P | tr -d "\r") | tail -600 > shots/log.txt
adb logcat -d | grep -iE "camera|jpeg" | tail -300 > shots/hal.txt
exit 0

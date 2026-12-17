#!/bin/bash
# Drives the built app on an emulator: seed a word, start, take a photo, pull the result.
P=com.ar.watermarkcamera
mkdir -p shots; adb root; sleep 4; adb wait-for-device
adb install -g apk/AR-Camera.apk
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
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="text">تصوير أحمد</string><int name="color" value="-5317" /></map>\n' > mark.xml
adb shell mkdir -p /data/data/$P/shared_prefs; adb push mark.xml /data/data/$P/shared_prefs/mark.xml
adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -RF /data/data/$P"
adb shell am start -W -n $P/.MainActivity; sleep 10; shot 3-arabic-word
tap start; sleep 3; shot 4-camera
tap shutter; sleep 10; shot 5a-adjust
tap zoomIn; tap zoomIn; tap zoomIn; tap zoomIn
adb shell input swipe 700 1000 300 800 800; sleep 1; shot 5b-zoomed
tap done; sleep 8; shot 5c-review
tap caption; sleep 2; adb shell input text "Hello%sfrom%sCairo"; sleep 2; shot 6-typing
tap share; sleep 5; shot 7-share-sheet
adb shell dumpsys activity activities | grep -iE "EXTRA_TEXT|SEND|Chooser" | head -20 > shots/intent.txt
adb shell input keyevent 4; sleep 2; tap again; sleep 2
tap flip; sleep 6; tap shutter; sleep 10; tap zoomOut; shot 8-front-out; tap done; sleep 8
adb shell ls -la '/sdcard/DCIM/*/' | tee shots/files.txt
adb pull "/sdcard/DCIM/A-R Camera" shots/photos
adb logcat -d --pid=$(adb shell pidof $P | tr -d "\r") | tail -600 > shots/log.txt
adb logcat -d | grep -iE "camera|jpeg" | tail -300 > shots/hal.txt
exit 0

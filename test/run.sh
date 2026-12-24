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
tapn(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
  xy=$(python3 - "$1" "$2" <<'PY'
import re,sys
b=[re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n) for n in re.findall(r'<node [^>]*>',open('u.xml').read()) if re.search(sys.argv[1],n)]
i=int(sys.argv[2]); a=list(map(int,b[i].groups())) if i<len(b) else [0]*4
print((a[0]+a[2])//2,(a[1]+a[3])//2)
PY
); echo "tapn $1 $2 $xy"; adb shell input tap $xy; }
words(){ tap seriesText; sleep 1; adb shell input text "$1"; sleep 1; adb shell input keyevent 4; sleep 1; tap seriesLink; sleep 1; adb shell input text "$2"; sleep 1; adb shell input keyevent 4; sleep 1; }
if [ "$ONLY" = quick ]; then
rm -rf shots/quick; mkdir -p shots/quick; S=/data/data/$P/cache/share
adb shell am start -W -n $P/.MainActivity; sleep 8; tap start; sleep 2; shot q1-camera
tap noPhoto; sleep 2; tap caption; adb shell input text "No%sphoto%sperson"; adb shell input keyevent 4; sleep 1
tap number; adb shell input text "1234"; sleep 1; adb shell input keyevent 4; sleep 1; shot q2-short
tap number; adb shell input text "5%s6%s7%s8%s9%s0%s1%s2%s3%s4"; sleep 2; adb shell input keyevent 4; sleep 1; shot q3-fourteen
tap number; adb shell input text "5"; sleep 2; adb shell input keyevent 4; sleep 1; shot q4-fifteen; adb shell input keyevent 67; tap number; adb shell input keyevent 123; adb shell input keyevent 67; sleep 1; adb shell input keyevent 4; sleep 1
tap save; sleep 3; shot q5-saved; tap share; sleep 3; shot q6-share-text; adb shell input keyevent 4; sleep 2
tap again; sleep 2; tap search; sleep 3; shot q7-list; tap row; sleep 3; shot q8-record; tap detailEdit; sleep 3; shot q9-edit; tap again; sleep 2
tap series; sleep 3; tap seriesNoPhoto; sleep 2; tap seriesDigits; adb shell input text "12345678901234"; sleep 1; adb shell input keyevent 4; sleep 1; shot q10-series-ok
exit 0
fi
if [ "$ONLY" = restore ]; then
adb shell am start -W -n $P/.MainActivity; sleep 8; adb shell am force-stop $P
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r')
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map><string name="text">تصوير أحمد Nile</string><int name="color" value="-5317" /></map>\n' > mark.xml
adb shell mkdir -p /data/data/$P/shared_prefs; adb push mark.xml /data/data/$P/shared_prefs/mark.xml
adb shell "chown -R $U:$U /data/data/$P/shared_prefs; restorecon -RF /data/data/$P"
adb shell am start -W -n $P/.MainActivity; sleep 10
tap series; sleep 3; shot 39-series-camera; tap seriesNoPhoto; sleep 2; words "Second%sab%s4%s5" "Son%s7%s8%s9"; tap seriesDigits; adb shell input text "0%s1%s2%s3%s4%s5"; sleep 1; adb shell input keyevent 4; sleep 1; shot 40-digits
tap seriesNext; sleep 3; tap shutter; sleep 8; tap done; sleep 6; shot 41-empty-entry
tap seriesFinish; sleep 2; tap button2; sleep 8; shot 42-word; adb pull /data/data/$P/cache/share shots/word; adb shell input keyevent 4; sleep 2
tap series; sleep 3; tap seriesNoPhoto; sleep 2; words "Words%sonly" "None"
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; sleep 8; shot 49-no-photo-restored
tap seriesFinish; sleep 2; tap button1; sleep 8; adb shell input keyevent 4; sleep 2; tap series; sleep 3
for n in 1 2 3 4 5; do if [ $n = 3 ]; then tap seriesNoPhoto; sleep 2; else tap shutter; sleep 8; tap done; sleep 6; fi; words "Second%sperson" "Son%s$n"; tap seriesDigits; adb shell input text "1%s2%s3%s4%s5%s6%s7%s8%s9"; sleep 1; adb shell input keyevent 4; sleep 1; [ $n = 5 ] || tap seriesNext; sleep 3; done
tap seriesFinish; sleep 2; tap button1; sleep 8; adb shell input keyevent 4; sleep 2
mkdir -p shots/made; rm -rf shots/made/*; mv shots/word shots/made/; adb pull /data/data/$P/cache/share shots/made
tap word; sleep 1; adb shell input keyevent 67; sleep 1; tap start; sleep 2; shot 43-no-word
tap shutter; sleep 8; tap done; sleep 6; tap save; sleep 4; shot 44-saved-empty; tap again; sleep 2
tap shutter; sleep 8; tap done; sleep 6; tap caption; adb shell input text "Normal"; adb shell input keyevent 4; sleep 1; tap number; adb shell input text "9%s8%s7%s6"; sleep 1; adb shell input keyevent 4; sleep 1; shot 47-normal
tap share; sleep 4; shot 48-normal-share; adb shell input keyevent 4; sleep 2; tap save; sleep 4; tap again; sleep 2
tap search; sleep 3; shot 45-list; tap query; adb shell input text "1%s2%s3%s4%s5"; sleep 2; adb shell input keyevent 4; sleep 1; shot 46-digit-search; tap row; sleep 2
# ---- backup, delete, restore ----
tap closeDetail; sleep 1; tap backup; sleep 2; tapn 'class="android.widget.EditText"[^>]*password="true"' 0; adb shell input text "testpass1"; adb shell input keyevent 61; adb shell input text "testpass1"; sleep 1; shot 32-backup
tap button1; sleep 5; shot 33-backup-save; tapn 'text="(SAVE|Save)"' 0; sleep 10; shot 34-backup-done
tap row; sleep 2; tap detailDelete; sleep 2; tap button1; sleep 3; shot 35-file-deleted
tap restore; sleep 2; tapn 'class="android.widget.EditText"[^>]*password="true"' 0; adb shell input text "testpass1"; sleep 1; tap button1; sleep 5; shot 36-restore-pick
pick(){ adb shell dumpsys window | grep mCurrentFocus | grep -q documentsui; }
adb shell input touchscreen swipe 296 930 296 930 80; sleep 3
pick && { echo "emu touch"; adb emu event mouse 296 930 0 1; sleep 0.1; adb emu event mouse 296 930 0 0; sleep 3; }
pick && { echo "keys"; for n in 1 2 3 4 5 6 7 8 9 10 11 12; do pick && { adb shell input keyevent 61; adb shell input keyevent 66; sleep 1; }; done; }
sleep 2; shot 37a-toast; sleep 8; shot 37-restored; tap row; sleep 3; shot 38-restored-record
# ---- change the file: new number on photo 1, photo 2 removed, photo 3 taken again, one more added; then change a single photo ----
tap detailEdit; sleep 5; shot 50-edit-series
tap seriesDigits; adb shell input keyevent 123; adb shell input text "%s0%s0"; sleep 1; adb shell input keyevent 4; sleep 1
tap seriesNext; sleep 2; shot 51-edit-second; tap seriesDelete; sleep 2; tap button2; sleep 2; shot 52-after-delete
tap seriesRedo; sleep 3; shot 53-retake; tap shutter; sleep 8; tap done; sleep 6; shot 54-retaken
tap seriesNext; sleep 2; tap seriesNext; sleep 2; shot 55-last; tap seriesNext; sleep 3; tap shutter; sleep 8; tap done; sleep 6; words "Added%slater" "New"
tap seriesFinish; sleep 2; shot 56-finish-edit; adb shell rm -rf /data/data/$P/cache/share; tap button1; sleep 8; adb shell input keyevent 4; sleep 2
mkdir -p shots/made/edited; adb pull /data/data/$P/cache/share shots/made/edited
tap start; sleep 2; tap search; sleep 3; shot 57-list-after-edit
tap query; adb shell input text "normal"; sleep 2; adb shell input keyevent 4; sleep 1; tap row; sleep 3; shot 58-normal-record; tap detailEdit; sleep 4
tap caption; adb shell input keyevent 123; adb shell input text "%schanged"; sleep 1; adb shell input keyevent 4; sleep 1; shot 59-normal-edit; tap save; sleep 4; shot 60-normal-saved
adb logcat -d | grep -E 'ARCamera|AndroidRuntime' | tail -50 > shots/restore-log.txt
exit 0
fi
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
# ---- a linked series: two photos, the app killed in the middle, then a PDF; then a Word file ----
adb shell am force-stop $P; adb shell rm -rf /data/data/$P/cache/share; adb shell am start -W -n $P/.MainActivity; sleep 8; shot 20-panel
tap series; sleep 3; shot 21-series-camera
tap shutter; sleep 8; tap done; sleep 6; words "First%sperson" "Father"; shot 22-series-entry
tap seriesNext; sleep 3; shot 23-series-second
adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity; sleep 8; shot 24-series-restored
tap shutter; sleep 8; tap done; sleep 6; words "Second%sperson%swith%sa%slonger%sline%sof%stext" "Son"
tap seriesNext; sleep 3; tap flip; sleep 5; tap shutter; sleep 8; tap done; sleep 6; words "Third" "Friend"
tap seriesNext; sleep 3; tap shutter; sleep 8; tap done; sleep 6; words "Fourth" ""
tap seriesFinish; sleep 2; shot 25-choose; tap button1; sleep 10; shot 26-share-pdf
adb shell input keyevent 4; sleep 2
tap series; sleep 3; tap shutter; sleep 8; tap done; sleep 6; words "Only%sone" "Brother"
tap seriesFinish; sleep 2; tap seriesTitle; adb shell input text "WordTest"; adb shell input keyevent 4; sleep 1; tap button2; sleep 8; shot 27-share-word
adb shell input keyevent 4; sleep 2; mkdir -p shots/made; rm -f shots/made/*; adb pull /data/data/$P/cache/share shots/made
tap start; sleep 2; tap search; sleep 3; shot 28-search-all; tap scopeFiles; sleep 1; shot 29-search-files
tap query; adb shell input text "second%sson"; sleep 2; adb shell input keyevent 4; sleep 1; shot 30-files-result; tap row; sleep 3; shot 31-file-record
# ---- backup, delete, restore ----
tap closeDetail; sleep 1; tap backup; sleep 2; tapn 'class="android.widget.EditText"[^>]*password="true"' 0; adb shell input text "testpass1"; adb shell input keyevent 61; adb shell input text "testpass1"; sleep 1; shot 32-backup
tap button1; sleep 5; shot 33-backup-save; tapn 'text="(SAVE|Save)"' 0; sleep 10; shot 34-backup-done
tap row; sleep 2; tap detailDelete; sleep 2; tap button1; sleep 3; shot 35-file-deleted
tap restore; sleep 2; tapn 'class="android.widget.EditText"[^>]*password="true"' 0; adb shell input text "testpass1"; sleep 1; tap button1; sleep 5; shot 36-restore-pick
pick(){ adb shell dumpsys window | grep mCurrentFocus | grep -q documentsui; }
adb shell input touchscreen swipe 296 930 296 930 80; sleep 3
pick && { echo "emu touch"; adb emu event mouse 296 930 0 1; sleep 0.1; adb emu event mouse 296 930 0 0; sleep 3; }
pick && { echo "keys"; for n in 1 2 3 4 5 6 7 8 9 10 11 12; do pick && { adb shell input keyevent 61; adb shell input keyevent 66; sleep 1; }; done; }
sleep 2; shot 37a-toast; sleep 8; shot 37-restored; tap row; sleep 3; shot 38-restored-record
{ echo "gallery:"; adb shell content query --uri content://media/external/images/media --projection _data
  echo "vault:"; adb shell ls -la /data/data/$P/files/vault /data/data/$P/databases
  echo "plain text or jpeg found in storage (want none):"
  adb shell "grep -rlE 'Cairo|Alex|RequesterOmar|Nile|JFIF' /data/data/$P/files /data/data/$P/databases"
  echo "end"; } > shots/files.txt 2>&1
adb logcat -d --pid=$(adb shell pidof $P | tr -d "\r") | tail -600 > shots/log.txt
adb logcat -d | grep -iE "camera|jpeg" | tail -300 > shots/hal.txt
exit 0

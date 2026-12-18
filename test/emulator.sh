#!/bin/bash
# Installs the debug build on an emulator, signs in to the fake server and plays each kind of stream.
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
export PATH=$PATH:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin
sudo chmod 666 /dev/kvm
which ffmpeg >/dev/null || { sudo apt-get update -q; sudo apt-get install -yq ffmpeg; } >/dev/null 2>&1
sh test/media.sh /tmp/media
node test/mock.js /tmp/media & MOCK=$!
IMG="system-images;android-34;google_apis;x86_64"
yes | sdkmanager --install emulator "$IMG" 2>&1 | tail -c 200
echo no | avdmanager create avd -n t -k "$IMG" -d pixel_5 --force 2>&1 | tail -c 200
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >/tmp/emu.log 2>&1 & EMU=$!
up=0
for i in $(seq 1 90); do
  kill -0 $EMU 2>/dev/null || break
  [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { up=1; break; }
  sleep 3
done
if [ $up = 0 ]; then echo "emulator did not start"; df -h / | tail -1; avdmanager list avd; tail -40 /tmp/emu.log; kill $EMU $MOCK; exit 1; fi
sleep 15
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r app/build/outputs/apk/debug/app-debug.apk
timeout 400 node test/drive.js apk/check
echo "--- player log"; adb logcat -d -s ARPlayer:V AndroidRuntime:E | tail -60
kill $EMU $MOCK

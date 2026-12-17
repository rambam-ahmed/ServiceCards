#!/bin/bash
# Installs the debug build on an emulator, signs in to the fake server and plays each kind of stream.
export PATH=$PATH:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin
sudo chmod 666 /dev/kvm
which ffmpeg >/dev/null || { sudo apt-get update -q; sudo apt-get install -yq ffmpeg; } >/dev/null 2>&1
sh test/media.sh /tmp/media
node test/mock.js /tmp/media & MOCK=$!
IMG="system-images;android-34;google_apis;x86_64"
yes | sdkmanager --install emulator "$IMG" >/dev/null 2>&1
echo no | avdmanager create avd -n t -k "$IMG" -d pixel_5 --force >/dev/null
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >/tmp/emu.log 2>&1 & EMU=$!
timeout 400 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
sleep 15
adb install -r app/build/outputs/apk/debug/app-debug.apk
timeout 300 node test/drive.js apk/check
echo "--- player log"; adb logcat -d -s ARPlayer:V AndroidRuntime:E | tail -60
kill $EMU $MOCK

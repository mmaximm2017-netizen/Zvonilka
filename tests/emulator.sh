#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
sdkmanager --list > /tmp/available-sdk.txt
cat /tmp/available-sdk.txt | grep -E 'system-images;android-(35|36|37)(\.0)?;(default|google_apis);x86_64' | cut -c1-105 || true
system=$(awk '/system-images;android-(35|36|37)(\.0)?;default;x86_64[[:space:]]/ {print $1}' /tmp/available-sdk.txt | sort -V | tail -1)
if [[ -z "$system" ]]; then system="system-images;android-35;google_apis;x86_64"; fi
echo "Device: $system"
sdkmanager --install emulator platform-tools "$system" > /tmp/install.log 2>&1 || { tail -c 1000 /tmp/install.log; exit 1; }
echo no | avdmanager create avd --name smoke -k "$system" --device pixel_6 --force --path "$ANDROID_AVD_HOME/smoke.avd"
avdmanager list avd
if [[ ! -f "$ANDROID_AVD_HOME/smoke.ini" ]] && [[ -f "$ANDROID_AVD_HOME/smoke.avd/config.ini" ]]; then
   printf 'avd.ini.encoding=UTF-8\npath=%s/smoke.avd\ntarget=android-37\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/smoke.ini"
fi
ls -al "$ANDROID_AVD_HOME/"
emulator -list-avds
if [[ ! -w /dev/kvm ]]; then
  sudo chgrp "$(id -gn)" /dev/kvm
  sudo chmod g+rw /dev/kvm
fi
adb start-server
emulator -avd smoke -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader -cores 2 -memory 2500 -no-metrics > /tmp/device.log 2>&1 &
emu=$!
trap 'adb emu kill >/dev/null 2>&1 || true' EXIT
for n in $(seq 1 150); do
  kill -0 "$emu" || { tail -60 /tmp/device.log; exit 1; }
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then break; fi
  sleep 2
done
adb shell getprop ro.build.version.release
adb shell getprop ro.build.version.sdk
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell wm size 720x1520
adb shell wm density 320
adb install -r -t out/Sapphire-SMS-1.1.apk
adb install -r -t out/smoke.apk
adb shell am start -W -n ru.sapphire.sms/.MainActivity
adb shell cmd appops set ru.sapphire.sms SCHEDULE_EXACT_ALARM allow
adb shell pm grant ru.sapphire.sms android.permission.POST_NOTIFICATIONS
adb shell am instrument -w -r ru.sapphire.sms.tests/ru.sapphire.sms.Smoke > /tmp/smoke.txt
grep -v 'capture=' /tmp/smoke.txt
grep 'capture=' /tmp/smoke.txt | while IFS= read -r line; do
    echo "FRAME_BEGIN"
    echo "$line" | sed 's/^.*capture=//' | fold -w 1800
    echo "FRAME_END"
done || true
if ! grep -q SMS_SMOKE_OK /tmp/smoke.txt; then
    adb logcat -d -b crash | tail -90
    exit 1
fi

adb shell wm size 640x1350
adb shell cmd uimode night yes
sleep 1
adb shell am instrument -w -r -e compact 1 ru.sapphire.sms.tests/ru.sapphire.sms.Smoke > /tmp/compact.txt
grep -v 'capture=' /tmp/compact.txt
grep 'capture=' /tmp/compact.txt | while IFS= read -r line; do
    echo "FRAME_BEGIN"
    echo "$line" | sed 's/^.*capture=//' | fold -w 1800
    echo "FRAME_END"
done || true
grep -q SMS_COMPACT_OK /tmp/compact.txt

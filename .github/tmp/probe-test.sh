#!/usr/bin/env bash
# Tạm: thử :probe trên máy ảo Android TV. Xoá trước khi mở PR.
set -u
PKG=com.orbytedev.tvtimer.probe
SVC=$PKG/$PKG.ProbeService
APK=probe/build/outputs/apk/debug/probe-debug.apk
note() { local t="$1" body; body=$(sed 's/%/%25/g' | tail -c 3500 | awk '{printf "%s%%0A",$0}'); echo "::notice title=$t::$body"; }
overlay() { adb shell dumpsys window windows | grep -c 'ty=ACCESSIBILITY_OVERLAY'; }
adb logcat -c
adb install $APK
adb shell settings put secure enabled_accessibility_services $SVC
adb shell settings put secure accessibility_enabled 1
{ for i in 0 1 2 3; do echo "t=$i enabled: $(adb shell settings get secure enabled_accessibility_services)"; sleep 3; done; adb shell pidof $PKG; adb shell dumpsys accessibility | grep -E 'services:'; } | note setup
sleep 10
{ adb logcat -d -s TvProbe:V AndroidRuntime:V | cut -c1-200 | tail -25; adb logcat -d | grep -iE 'accessibilit' | cut -c1-220 | tail -15; adb shell dumpsys accessibility | grep -E 'services|Service\['; } | note logcat
adb forward tcp:8080 tcp:8080
{
  echo "GET /: $(curl -s -m 5 -o /dev/null -w '%{http_code}' localhost:8080/)"
  curl -s -m 5 -o /dev/null -X POST localhost:8080/show; sleep 2
  echo "overlay after /show: $(overlay)"
  adb shell input keyevent KEYCODE_HOME; adb shell input keyevent KEYCODE_BACK; sleep 2
  echo "overlay after HOME,BACK: $(overlay)"
  sleep 62; echo "overlay after 60s: $(overlay)"
  curl -s -m 5 -o /dev/null -X POST localhost:8080/home-show; sleep 3
  echo "overlay after /home-show: $(overlay)"
  curl -s -m 5 -o /dev/null -X POST localhost:8080/hide; sleep 2
  echo "overlay after /hide: $(overlay)"
} | note checks
curl -s -m 5 localhost:8080/log | note log-before
./gradlew -q :probe:assembleDebug -PprobeVersion=2
adb install -r $APK; sleep 10
{ echo "enabled: $(adb shell settings get secure enabled_accessibility_services)"; curl -s -m 5 localhost:8080/log | tail -5; } | note after-update
adb reboot; adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done; sleep 30
adb forward tcp:8080 tcp:8080
{ echo "enabled: $(adb shell settings get secure enabled_accessibility_services)"; curl -s -m 5 localhost:8080/log | tail -8; } | note after-reboot

#!/usr/bin/env bash
# Test cả app trên máy ảo Android TV đang chạy (job `emulator` trong CI). Cài lại app từ đầu và khởi
# động lại máy, nên đừng chạy trên TV đang dùng.
set -euo pipefail

PACKAGE=com.orbytedev.tvtimer
SERVICE=$PACKAGE/$PACKAGE.app.TimerAccessibilityService
OUT=build/e2e
mkdir -p "$OUT"

# Script gỡ app (mất PIN và dữ liệu), đổi múi giờ và khởi động lại máy, nên chỉ chạy trên máy ảo.
if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" != 1 ]; then
  echo "tv-e2e.sh chỉ chạy trên máy ảo Android TV, thiết bị đang nối không phải máy ảo." >&2
  exit 1
fi

collect() {
  code=$?
  set +e
  # Máy ảo chết thì đừng chờ mãi.
  timeout 60 adb wait-for-device
  adb logcat -d > "$OUT/logcat.txt"
  adb exec-out screencap -p > "$OUT/last-screen.png"
  adb pull /sdcard/e2e-failures "$OUT/"
  adb pull /sdcard/walkthrough.mp4 walkthrough.mp4
  exit "$code"
}
trap collect EXIT

fail() {
  echo "::error title=End-to-end::$1"
  exit 1
}

# Chờ tới 3 phút cho một lệnh thành công.
wait_for() {
  local what=$1
  shift
  for _ in $(seq 180); do
    if "$@" > /dev/null 2>&1; then return 0; fi
    sleep 1
  done
  fail "Timed out waiting for $what"
}

server_answers() { curl --fail --silent --max-time 5 http://127.0.0.1:8080/api/status; }
booted() { [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; }
boot_id() { timeout 10 adb shell cat /proc/sys/kernel/random/boot_id | tr -d '\r'; }
# Đúng khi máy đã sang lần khởi động khác với $1.
restarted() {
  local now
  now=$(boot_id) && [ -n "$now" ] && [ "$now" != "$1" ]
}
app_has_focus() { adb shell dumpsys window windows | grep -E "mCurrentFocus=.*$PACKAGE"; }

adb logcat -G 8M

# Test giờ đi ngủ cần TV đang ở buổi chiều (12:00 là giờ sớm nhất đặt được), nên chọn múi giờ để máy ảo
# đang khoảng 15:00, bất kể CI chạy lúc nào. Cũng tránh chuyển ngày giữa lúc test.
offset=$(( (15 - 10#$(date -u +%H) + 11 + 24) % 24 - 11 ))
zone=$(printf 'Etc/GMT%+d' "$((-offset))") # Tên múi Etc đảo dấu so với độ lệch.
adb shell service call alarm 3 s16 "$zone"
sleep 2
hour=$(adb shell date +%H | tr -d '\r')
# Vừa sang giờ mới giữa lúc tính và lúc đọc thì là 16.
[[ "$hour" == 1[56] ]] || fail "The TV's clock is at ${hour}h after setting the time zone $zone"

echo "== Các test trên máy"
./gradlew :app:connectedDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.notClass=$PACKAGE.app.EndToEndTest"

echo "== EndToEndTest trên bản cài mới"
# connectedDebugAndroidTest đã gỡ app, nên lần cài này bắt đầu từ lúc chưa có PIN.
./gradlew :app:installDebug :app:installDebugAndroidTest
report=$(adb shell am instrument -w -e class "$PACKAGE.app.EndToEndTest" \
  "$PACKAGE.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r')
echo "$report"
if ! passed=$(grep -E '^OK \([1-9][0-9]* tests?\)' <<< "$report"); then
  # Annotation là thứ đọc được mà không phải tải log, nên đưa phần lỗi đầu tiên vào đó.
  fail "$(grep -A12 -m1 -E '^(There w|Error in|INSTRUMENTATION|[0-9]+\) )' <<< "$report" | sed 's/%/%25/g' | awk '{printf "%s%%0A", $0}')"
fi
echo "::notice title=End-to-end tests::$passed"

# Đăng nhập như điện thoại, rồi gọi API: api <đường dẫn> [JSON để POST].
jar=$(mktemp)
api() {
  curl --fail --silent --max-time 10 -b "$jar" -c "$jar" -H 'Content-Type: application/json' \
    ${2:+-d "$2"} "http://127.0.0.1:8080$1"
}
login() { api /api/login '{"pin":"2468"}' > /dev/null; }

# Khởi động lại, rồi kiểm tra phiên mà TV hiện lại: reboot_and_expect <CHOOSING|LOCKED>.
reboot_and_expect() {
  # Cho cài đặt và dữ liệu kịp xuống đĩa.
  sleep 10
  adb shell sync
  local before
  before=$(boot_id)
  adb reboot
  # Ngay sau lệnh này máy cũ còn trả lời một lúc, nên chờ tới khi mã lần khởi động đổi.
  wait_for "the TV to restart" restarted "$before"
  wait_for "the TV to boot" booted
  adb forward tcp:8080 tcp:8080
  # Từ đây không ai bật gì: web server chỉ trả lời khi service tự chạy lại.
  wait_for "the service to start by itself" server_answers
  wait_for "the app's screen to be in front" app_has_focus
  adb exec-out screencap -p > "$OUT/after-reboot-$1.png"
  login
  state=$(api /api/state)
  grep -q "\"session\":\"$1\"" <<< "$state" || fail "After the reboot the TV is not $1: $state"
}

echo "== Khởi động lại TV"
# Instrumentation kết thúc là app bị dừng hẳn và service bị gỡ khỏi danh sách, nên bật lại như bố mẹ làm.
adb shell settings put secure enabled_accessibility_services "$SERVICE"
adb shell settings put secure accessibility_enabled 1
adb forward tcp:8080 tcp:8080
wait_for "the web server before the reboot" server_answers
login

# Rút điện không mở được TV đang khoá.
api /api/command '{"type":"LOCK_NOW"}' > /dev/null
reboot_and_expect LOCKED

# Không khoá thì khởi động lại hiện màn hình chọn.
api /api/command '{"type":"ENTER_PARENT_MODE"}' > /dev/null
api /api/command '{"type":"EXIT_PARENT_MODE"}' > /dev/null
reboot_and_expect CHOOSING
echo "::notice title=Reboot::Service tự chạy lại; TV khoá vẫn khoá, còn lại hiện màn hình chọn"

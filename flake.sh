# Temporary: repeat the overlay tests on the emulator and print logcat for each failing run.
adb logcat -G 16M
failed=0
for i in $(seq 1 60); do
  adb logcat -c
  out=$(adb shell am instrument -w -e class com.orbytedev.tvtimer.app.overlay.OverlayHostTest com.orbytedev.tvtimer.test/androidx.test.runner.AndroidJUnitRunner)
  if echo "$out" | grep -q "^OK ("; then echo "run $i ok"; continue; fi
  failed=$((failed+1))
  echo "::group::run $i FAILED"
  echo "$out"
  adb logcat -d -v threadtime | grep -E "FLAKE|TestRunner|InputDispatcher|InputReader|Input +:|WindowManager|ActivityManager|ActivityTaskManager" | tail -700
  echo "::endgroup::"
  [ $failed -ge 4 ] && break
done
echo "::notice title=Flake::$failed failing runs of $i"
[ $failed -eq 0 ]

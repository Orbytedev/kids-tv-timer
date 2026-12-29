# kids-tv-timer
Screen time limits for kids on Android TV / Google TV: a daily allowance per child, controlled by parents from a phone on the same Wi-Fi. Kotlin.

## Khóa ký APK

CI ký APK bằng khóa lấy từ secret `DEBUG_KEYSTORE_BASE64`, để bản mới cài đè được lên bản cũ mà không mất dữ liệu trên TV. Chỉ cần tạo một lần (macOS, Linux):

```sh
openssl req -x509 -newkey rsa:2048 -nodes -days 10000 -subj "/CN=Kids TV Timer" -keyout key.pem -out cert.pem
openssl pkcs12 -export -inkey key.pem -in cert.pem -name androiddebugkey -passout pass:android -out ~/kids-tv-timer.keystore
rm key.pem cert.pem
base64 < ~/kids-tv-timer.keystore | tr -d '\n' | pbcopy   # Linux: thay pbcopy bằng xclip
```

Dán vào [Settings > Secrets > Actions](https://github.com/Orbytedev/kids-tv-timer/settings/secrets/actions/new) với tên `DEBUG_KEYSTORE_BASE64`. Giữ file `~/kids-tv-timer.keystore` và đừng commit nó: mất khóa thì phải gỡ app trên TV rồi cài lại.

## Test

- `./gradlew test`: luật tính giờ, web server, giao diện TV.
- `cd web-tests && npm ci && npm test`: trang điện thoại trong trình duyệt, với TV giả.
- `scripts/tv-e2e.sh`: cả app trên máy ảo Android TV (CI chạy; đừng chạy trên TV đang dùng).

## Cài lên TV

Hướng dẫn đầy đủ (bật gỡ lỗi, IP cố định, PIN, gỡ khi bị kẹt): [docs/cai-dat-tren-tv.md](docs/cai-dat-tren-tv.md).

Tải `app-debug.apk` từ lần chạy CI, bật gỡ lỗi ADB trên TV, rồi:

```sh
adb connect <IP của TV>:5555
adb install -r app-debug.apk
adb shell settings put secure enabled_accessibility_services com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Lệnh thứ ba thay danh sách dịch vụ hỗ trợ tiếp cận đang bật; TV đang dùng dịch vụ khác thì nối thêm vào sau, cách nhau dấu `:`.

Bật xong, TV hiện màn hình "Cài đặt lần đầu". Điện thoại cùng Wi-Fi quét mã QR, nhập 6 số và tạo PIN. **Trước khi có PIN, TV bị che kín, nên cắm mạng cho TV trước khi bật**: TV không có mạng thì điện thoại không tạo được PIN, và remote không vào được Cài đặt để sửa mạng. Nếu điện thoại không mở được trang, tắt app bằng cách bỏ nó khỏi danh sách dịch vụ (đặt `accessibility_enabled 0` không đủ trên Android 9):

```sh
adb shell settings delete secure enabled_accessibility_services
```

TV còn dùng dịch vụ khác thì thay vì xoá, ghi lại danh sách không có app này bằng `settings put secure enabled_accessibility_services`.

### Thêm vào màn hình chính của điện thoại

Quét mã QR trên TV để mở trang bằng địa chỉ IP (gõ `http://tv.local:8080` cũng được, nhưng điện thoại có lúc dò tên chậm), rồi:

- iPhone (Safari): nút Chia sẻ, chọn "Thêm vào MH chính". Biểu tượng mở trang toàn màn hình; lần đầu có thể phải nhập PIN thêm một lần.
- Android (Chrome): menu ⋮, chọn "Thêm vào màn hình chính". Vì TV chỉ có HTTP, biểu tượng có thể mở trang trong một tab Chrome thay vì như app.

Thêm bằng địa chỉ IP thì khi TV đổi IP phải thêm lại, nên đặt IP cố định cho TV trên router.

### Đăng nhập trên điện thoại

- Sai PIN 5 lần thì riêng máy đó bị khoá 5 phút, đợt sau dài gấp đôi, tối đa 1 giờ. Tất cả các máy cộng lại sai 20 lần thì mọi máy bị khoá đăng nhập bằng PIN từ 1 giờ, tối đa 24 giờ.
- Đang bị khoá vẫn vào được bằng PIN kèm mã 6 số trong ứng dụng xác thực, nên hãy thêm mã này ngay khi cài đặt. Cách này cần TV đúng giờ. Khởi động lại TV cũng xoá các lượt khoá.
- Mã xác thực dùng một lần cho cả TV và điện thoại: vừa dùng mã ở một nơi thì chờ mã mới (tối đa 30 giây) rồi mới dùng ở nơi kia.
- Mất điện thoại: bấm "Đăng xuất mọi máy" ở cuối trang điều khiển. Nút này **không đổi mã xác thực**: nếu điện thoại mất có ứng dụng xác thực hoặc từng xem "Mã cho TV", mã của nó vẫn mở được chế độ bố mẹ trên TV.

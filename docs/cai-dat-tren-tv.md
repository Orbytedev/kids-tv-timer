# Cài lên TV Sony

Đã thử trên BRAVIA 4K GB, Android 9. Cần một máy tính có `adb` cùng mạng với TV, và điện thoại cùng Wi-Fi.

## Trước khi cài

1. Cắm mạng cho TV. Chưa có PIN thì TV bị che kín, không có mạng thì điện thoại không tạo được PIN và remote không vào được Cài đặt để sửa.
2. Đặt IP cố định cho TV trong trang quản trị router (mục đặt chỗ DHCP), để điện thoại không hiểu tên `tv.local` vẫn dùng được địa chỉ cũ.
3. Bật gỡ lỗi trên TV: Cài đặt → Tuỳ chọn thiết bị → Giới thiệu, bấm "Bản dựng" 7 lần, rồi vào Tuỳ chọn nhà phát triển → bật Gỡ lỗi USB.

## Cài

Tải artifact `app-debug` từ lần chạy CI mới nhất trên nhánh `main`. CI ký bằng một khoá cố định không nằm trong repo (xem [Khóa ký APK](../README.md#khóa-ký-apk)), nên bản mới cài đè được, không mất dữ liệu.

```sh
adb connect <IP của TV>:5555
adb install -r app-debug.apk
adb shell settings put secure enabled_accessibility_services com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Lần đầu TV hỏi cho phép gỡ lỗi thì chọn "Luôn cho phép". Lệnh thứ ba thay danh sách dịch vụ trợ năng đang bật; TV đang dùng dịch vụ khác thì nối thêm vào sau, cách nhau dấu `:`.

## Thiết lập lần đầu

1. TV hiện "Cài đặt lần đầu". Dùng điện thoại quét mã QR, nhập 6 số đang hiện trên TV và tạo PIN (4 đến 6 số).
2. Trang hiện "Mã cho TV": thêm vào ứng dụng xác thực (ví dụ Google Authenticator). Mã 6 số trong đó dùng để mở chế độ bố mẹ trên TV.
3. Điện thoại thứ hai mở cùng địa chỉ, nhập PIN, rồi bấm "Mã cho TV" để thêm mã.

## Địa chỉ trang điều khiển

Mở `http://tv.local:8080` trên điện thoại rồi lưu bookmark: địa chỉ này không đổi khi TV đổi IP. iPhone, iPad, Mac và Android từ 12 trở lên hiểu tên này. Quét mã QR (dùng IP) thì trang tự chuyển sang `tv.local` nếu điện thoại hiểu được; điện thoại đã đăng nhập bằng IP phải nhập PIN thêm một lần.

Không mở được thì dùng địa chỉ IP. Nguyên nhân thường gặp: điện thoại đang bật VPN, router chặn multicast giữa Wi-Fi và dây mạng, hoặc trong nhà có máy khác tên `tv` (khi đó TV chỉ hiện IP).

## Khi bị kẹt

Cài đặt, Google Play và màn hình gỡ app chỉ mở được ở chế độ bố mẹ. Từ máy tính:

- Tắt app, giữ nguyên dữ liệu: `adb shell settings delete secure enabled_accessibility_services` (TV còn dùng dịch vụ khác thì ghi lại danh sách không có app này). Đặt `accessibility_enabled 0` không đủ trên Android 9.
- Gỡ app: `adb uninstall com.orbytedev.tvtimer`
- Quên PIN: `adb shell pm clear com.orbytedev.tvtimer`. Mất cả cài đặt; chạy lại hai lệnh bật dịch vụ ở trên rồi thiết lập lại từ đầu.

## Cập nhật app trên TV

Google Play bị chặn ("Phần này của bố mẹ") khi không ở chế độ bố mẹ. Trên điện thoại bấm "Chế độ bố mẹ", cập nhật app trên TV, rồi bấm "Thoát bố mẹ". Thời gian trong chế độ bố mẹ không tính vào giờ của bé.

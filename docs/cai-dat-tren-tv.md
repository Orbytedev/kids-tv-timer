# Cài lên TV Sony

Đã thử trên BRAVIA 4K GB, Android 9. Cần một máy tính có `adb` cùng mạng với TV, và điện thoại cùng Wi-Fi.

## Trước khi cài

1. Cắm mạng cho TV. Chưa có PIN thì TV bị che kín, không có mạng thì điện thoại không tạo được PIN và remote không vào được Cài đặt để sửa.
2. Đặt IP cố định cho TV trong trang quản trị router (mục đặt chỗ DHCP), để trang đã lưu trên điện thoại (theo địa chỉ IP) vẫn mở được.
3. Bật gỡ lỗi trên TV: Cài đặt → Tuỳ chọn thiết bị → Giới thiệu, bấm "Bản dựng" 7 lần, rồi vào Tuỳ chọn nhà phát triển → bật Gỡ lỗi USB.

## Cài

Tải `app.apk` từ [bản phát hành mới nhất](https://github.com/Orbytedev/kids-tv-timer/releases/latest). CI ký bằng một khoá cố định không nằm trong repo (xem [Khóa ký APK](../README.vi.md#khóa-ký-apk)), nên bản mới cài đè được, không mất dữ liệu.

```sh
adb connect <IP của TV>:5555
adb install -r app.apk
adb shell settings put secure enabled_accessibility_services com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell appops set com.orbytedev.tvtimer REQUEST_INSTALL_PACKAGES allow
```

Lệnh cuối cho app tự cài bản cập nhật (xem [Cập nhật app này](#cập-nhật-app-này)). Bản cài bằng tay nên lấy từ [Releases](https://github.com/Orbytedev/kids-tv-timer/releases/latest) (`app.apk`).

Lần đầu TV hỏi cho phép gỡ lỗi thì chọn "Luôn cho phép". Lệnh thứ ba thay danh sách dịch vụ trợ năng đang bật; TV đang dùng dịch vụ khác thì nối thêm vào sau, cách nhau dấu `:`.

## Thiết lập lần đầu

1. TV hiện "Cài đặt lần đầu". Dùng điện thoại quét mã QR, nhập 6 số đang hiện trên TV và tạo PIN (4 đến 6 số).
2. Trang hiện "Mã cho TV": thêm vào ứng dụng xác thực (ví dụ Google Authenticator). Mã 6 số trong đó dùng để mở chế độ bố mẹ trên TV.
3. Điện thoại thứ hai mở cùng địa chỉ, nhập PIN, rồi bấm "Mã cho TV" để thêm mã.

## Địa chỉ trang điều khiển

Quét mã QR trên TV (dùng địa chỉ IP) rồi lưu trang hoặc thêm vào màn hình chính. Cũng có thể gõ `http://tv.local:8080` (iPhone, iPad, Mac và Android từ 12 trở lên hiểu tên này); tên không đổi khi TV đổi IP, nhưng điện thoại có lúc dò tên chậm và báo "Không kết nối được TV".

Không mở được thì dùng địa chỉ IP. Nguyên nhân thường gặp: điện thoại đang bật VPN, router chặn multicast giữa Wi-Fi và dây mạng, hoặc trong nhà có máy khác tên `tv` (khi đó TV chỉ hiện IP).

## Khi bị kẹt

Cài đặt, Google Play và màn hình gỡ app chỉ mở được ở chế độ bố mẹ. Từ máy tính:

- Tắt app, giữ nguyên dữ liệu: `adb shell settings delete secure enabled_accessibility_services` (TV còn dùng dịch vụ khác thì ghi lại danh sách không có app này). Đặt `accessibility_enabled 0` không đủ trên Android 9.
- Gỡ app: `adb uninstall com.orbytedev.tvtimer`
- Đổi PIN (lộ PIN hoặc mất điện thoại): trên trang điện thoại, Cài đặt → Đăng xuất → Tất cả các máy. Mã trong ứng dụng xác thực không đổi theo: nếu điện thoại bị mất có mã đó thì vẫn vào được chế độ bố mẹ trên TV, muốn bỏ phải làm như khi quên PIN.
- Quên PIN: `adb shell pm clear com.orbytedev.tvtimer`. Mất cả cài đặt; chạy lại hai lệnh bật dịch vụ ở trên rồi thiết lập lại từ đầu.

## Cập nhật app này

Mỗi lần `main` đổi và CI xanh, một bản mới được phát hành lên Releases. Trên điện thoại: Cài đặt → "Cập nhật lên …". TV hiện màn "Đang cập nhật" với phần trăm tải (đang xem thì bị che), tải xong thì dặn trước vài giây, rồi tự chuyển sang chế độ bố mẹ và hỏi cài; cầm remote bấm cài đặt. Cài xong TV về màn chọn bé, dữ liệu giữ nguyên. Sau 2 phút không bấm thì TV thôi chế độ bố mẹ; TV đang khoá thì phải mở khoá trước.

Nếu TV báo không cho cài ứng dụng từ nguồn này: bấm vào phần cài đặt trong hộp thoại và cho phép Kids TV Timer, hoặc chạy lệnh `appops` ở trên, rồi bấm cập nhật lại.

## Cập nhật app khác trên TV

Google Play bị chặn ("Phần này của bố mẹ") khi không ở chế độ bố mẹ. Trên điện thoại bấm "Chế độ bố mẹ", cập nhật app trên TV, rồi bấm "Thoát bố mẹ". Thời gian trong chế độ bố mẹ không tính vào giờ của bé.

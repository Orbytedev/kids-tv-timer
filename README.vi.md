<div align="center">

<img src="server/src/main/resources/web/icon-192.png" width="96" alt="">

# Kids TV Timer

**Giới hạn giờ xem TV mỗi ngày cho các bé trên Android TV / Google TV, bố mẹ điều khiển bằng điện thoại cùng Wi-Fi.**

[![CI](https://github.com/Orbytedev/kids-tv-timer/actions/workflows/ci.yml/badge.svg)](https://github.com/Orbytedev/kids-tv-timer/actions/workflows/ci.yml)
[![Bản mới nhất](https://img.shields.io/github/v/release/Orbytedev/kids-tv-timer?label=release)](https://github.com/Orbytedev/kids-tv-timer/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

[English](README.md) · Tiếng Việt

<img src="docs/screenshots/readme/tv-pick.png" width="800" alt="Màn hình TV hỏi ai đang xem">

</div>

Không tài khoản, không máy chủ bên ngoài, không trả phí. App được làm cho một gia đình: giao diện tiếng Việt, hai bé với tên cố định (Coca và Sóc). Muốn đổi tên thì sửa code theo [CLAUDE.md](CLAUDE.md#quy-ước-và-khi-sửa).

## Chức năng

- Mỗi bé một quỹ giờ, mức ngày thường và cuối tuần riêng.
- Màn hình "Ai đang xem?", tuỳ chọn bố mẹ duyệt.
- Báo trước 5 phút và 1 phút, hết giờ thì khoá. Giờ đi ngủ (mặc định tắt) khoá tới 06:00.
- Trên điện thoại: thêm bớt giờ, khoá hoặc mở, đổi bé, chuyển giờ tính nhầm, lịch sử 7 ngày.
- Chế độ bố mẹ trên TV mở bằng mã một lần. PIN không bao giờ nhập trên TV.
- Cập nhật từ điện thoại.

## Cài đặt

Cần TV Android 8.0 trở lên (mới thử trên Sony BRAVIA, Android 9), một máy tính có `adb` và điện thoại cùng mạng. Làm theo [hướng dẫn cài lên TV](docs/cai-dat-tren-tv.md). Lưu ý cắm mạng cho TV trước khi bật app.

## Phát triển

Lệnh build, test, cấu trúc project và các giới hạn bảo mật: xem [README tiếng Anh](README.md#development) và [CLAUDE.md](CLAUDE.md).

## Khóa ký APK

CI ký APK bằng khóa lấy từ secret `DEBUG_KEYSTORE_BASE64`, để bản mới cài đè được lên bản cũ mà không mất dữ liệu trên TV. Chỉ cần tạo một lần (macOS, Linux):

```sh
openssl req -x509 -newkey rsa:2048 -nodes -days 10000 -subj "/CN=Kids TV Timer" -keyout key.pem -out cert.pem
openssl pkcs12 -export -inkey key.pem -in cert.pem -name androiddebugkey -passout pass:android -out ~/kids-tv-timer.keystore
rm key.pem cert.pem
base64 < ~/kids-tv-timer.keystore | tr -d '\n' | pbcopy   # Linux: thay pbcopy bằng xclip
```

Dán vào [Settings > Secrets > Actions](https://github.com/Orbytedev/kids-tv-timer/settings/secrets/actions/new) với tên `DEBUG_KEYSTORE_BASE64`. Giữ file `~/kids-tv-timer.keystore` và đừng commit nó: mất khóa thì phải gỡ app trên TV rồi cài lại.

## Giấy phép

[MIT](LICENSE) © 2026 Orbytedev. Ai cũng được dùng, sửa và chia sẻ, kể cả thương mại, miễn giữ thông báo bản quyền. Phông Baloo 2 theo [SIL Open Font License](server/src/main/resources/web/fonts/OFL.txt).

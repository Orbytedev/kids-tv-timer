# Kết quả thử trên TV Sony (issue #2)

- Model: BRAVIA 4K GB ATV3
- Android: 9 (API 28)
- Ngày thử: 2026-12-27
- App thử: module `:probe`, đã xoá khỏi repo sau khi thử. Mã còn trong lịch sử của pull request này (commit `f7bf4a8`).

## Cách thử

1. `adb connect <ip-tv>:5555`, `adb install probe-v1.apk`.
2. Bật dịch vụ TV Probe (Trợ năng, hoặc ghi nối vào `enabled_accessibility_services`).
3. Trên điện thoại cùng Wi-Fi mở `http://<ip-tv>:8080`: **Phủ màn hình**, **Về Home rồi phủ**, **Gỡ lớp phủ**. Lớp phủ tự gỡ sau 60 giây.
4. `http://<ip-tv>:8080/log` ghi các phím đã nhận và các app vừa mở. `+Ns` là số giây từ lúc TV khởi động.

## Đã thử trên máy ảo Android TV 9 (không thay cho TV thật)

Dịch vụ bật được bằng `adb shell settings put`, máy chủ trả trang, lớp phủ hiện và tự gỡ sau 60 giây, dịch vụ chạy lại sau khi khởi động lại (khoảng 9 giây sau khi máy lên).
Máy ảo không có HDMI, truyền hình hay remote thật.

## Kết quả trên TV

| # | Câu hỏi | Đạt / Không | Ghi chú |
|---|---|---|---|
| 1 | Lớp phủ che được YouTube | Đạt | Che kín |
| 1 | Lớp phủ che được Netflix | Chưa thử | Nhà không dùng Netflix |
| 1 | Lớp phủ che được truyền hình | Đạt | Thử sau, bằng app thật (ghi ngày 2027-01-02): che kín, tắt tiếng, remote không bấm được trừ Nguồn; mở khoá thì ra màn Home |
| 1 | Lớp phủ che được HDMI | Đạt | Thử sau, bằng app thật (2026-12-29, issue #18): che, tắt tiếng, không đổi nguồn được; mở khoá thì ra màn Home |
| 2 | `/show`: tiếng còn phát? `/home-show`: tiếng dừng? | Đạt với `/home-show` | YouTube: `/show` vẫn còn tiếng, `/home-show` tắt tiếng. App thật phải về Home rồi mới phủ |
| 3 | Phím lọt: Home, Back, Input, Cài đặt, Netflix, YouTube, trợ lý giọng nói, Nguồn | Đạt (trừ Nguồn) | Nguồn vẫn tắt được TV khi đang phủ. Các phím còn lại không làm TV phản ứng. Nhật ký thấy Home (3), Back, D-pad và các phím riêng 189, 191, 196 đều tới bộ lọc khi đang phủ. Hộp âm lượng của Sony vẫn hiện |
| 4 | Service còn chạy sau khi tắt mở bằng remote | Đạt | Tắt khoảng 1 phút rồi bật lại: trang mở được, vẫn phủ được |
| 4 | Service còn chạy sau khi rút điện (mất bao lâu) | Đạt | Rút 30 giây: dịch vụ tự chạy lại khoảng 42 giây sau khi TV khởi động, điện thoại mở được trang, IP không đổi (TV dùng dây mạng) |
| 4 | Service còn chạy sau khi cập nhật app | Đạt | `adb install -r`: dịch vụ tự chạy lại sau vài giây, không phải bật lại |
| 5 | Package của Cài đặt, cài đặt nhanh, Google Play, màn hình gỡ app | Thiếu cài đặt nhanh | Cài đặt `com.android.tv.settings`, Google Play `com.android.vending`, gỡ app `com.google.android.packageinstaller`. Launcher `com.google.android.tvlauncher`, YouTube `com.google.android.youtube.tv`, hộp âm lượng `com.sony.dtv.sonysystemservice` (không được chặn) |
| 6 | Điện thoại mở được trang khi TV vừa bật lại, và khi đang chờ | Đạt khi vừa bật lại | Lúc TV đang chờ: chưa xác nhận |

## Kết luận

**Làm tiếp**, xét theo YouTube là mục đích chính. Mục 1 (che màn hình) và mục 4 (sống qua tắt mở, rút điện, cập nhật) đều đạt.

Truyền hình và HDMI đã thử sau bằng app thật, đều đạt. Chưa thử: Netflix (nhà không dùng).

Việc rút ra cho app thật:
- Khoá màn hình phải về Home, xin audio focus, rồi mới phủ (Task 13). Chỉ phủ thì tiếng vẫn phát.
- Remote của TV gửi cả các phím riêng (189, 191, 196) qua bộ lọc phím, nên `KeyPolicy` phải chặn cả phím không biết.
- Nút Nguồn vẫn tắt được TV.
- TV chạy Android 9 (API 28): test máy ảo trong CI (Task 17) nên có API 28.

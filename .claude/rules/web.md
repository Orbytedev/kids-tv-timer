---
paths:
  - "server/**"
  - "web-tests/**"
  - "scripts/splash.js"
---

# Trang điện thoại và API

- Đổi API: sửa cùng `Api.kt`/`Dto.kt`, `app.js`, server giả `server/src/test/.../DevServer.kt` (viết tay, `DevServerTest` kiểm) và TV giả `web-tests/fake-tv.js`.
- TV phục vụ `/` và `/index.html` là một trang nhúng sẵn `style.css` và `app.js` (`PhonePage.kt`), điện thoại giữ trang này 30 ngày. `index.html` phải giữ đúng một lần thẻ `<link>` tới CSS, khối nạp `app.js` và `<meta name="app-version">`; CSS/JS không được chứa `</style`, `</script`. Đổi cách ghép thì sửa cả `web-tests/fake-tv.js`. Server giả không nhúng.
- Trang phải chạy trên iOS trước 16 (không dùng `AbortSignal.timeout`). TV đóng kết nối rảnh sau 45 giây, nên lần gửi đầu có thể lỗi (xem `wake`/`login` trong `app.js`).
- API chỉ nhận `Host` là địa chỉ IP, `localhost` hoặc `tv.local` (chống DNS rebinding). Kết nối là HTTP trong mạng nhà; cookie không có `Secure`.
- `/api/state` bị hỏi mỗi 2 giây, nên dữ liệu lớn để ở API riêng (như `GET /api/history`, chỉ hỏi khi mở màn lịch sử).
- Sửa màn "Đang tìm TV" trong `index.html` thì chạy `node scripts/splash.js` (cần gói `playwright`) để tạo lại `web/splash/*.png`.

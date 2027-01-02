---
paths:
  - "app/**"
---

# App trên TV

- `FileStateStore` và `FileAuthStore` chỉ được tạo một đối tượng mỗi loại. `load()` ném `IOException` thì TV khoá, không được ghi đè.
- `state.json` chỉ giữ 7 ngày lịch sử gần nhất, cũ hơn ở `history.json` (`FileStateStore` tách và ghép lại).
- Che màn hình không dừng tiếng: `OverlayHost` gửi phím Pause cho app trong `PAUSABLE` (hiện chỉ YouTube TV), app khác thì về Home. Chỉ thêm app sau khi thử trên TV thật.
- `KeyPolicy` chặn mọi phím không nằm trong danh sách cho qua, kể cả phím lạ (remote Sony gửi 189, 191, 196). Nút Nguồn vẫn tắt được TV.
- `SettingsGuard` chặn Cài đặt, Google Play, trình cài gói khi không ở chế độ bố mẹ. Không chặn hộp âm lượng Sony.
- Chưa có PIN thì TV bị che kín: trước khi cài lên TV thật, TV phải có mạng.

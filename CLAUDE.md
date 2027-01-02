# kids-tv-timer

Giới hạn giờ xem TV cho hai bé trên Android TV: bé Coca = `ChildId.CHI`, bé Sóc = `ChildId.EM`. Bố mẹ điều khiển bằng trang web trên điện thoại cùng Wi-Fi. TV đang dùng thật là Sony BRAVIA, Android 9 (API 28). Repo **public**: không commit khoá ký (`*.keystore`, `*.jks`).

**Merge vào `main` là đưa bản mới tới TV:** CI xanh thì tự phát hành release, kể cả khi chỉ đổi tài liệu.

## Lệnh

Cần JDK 17+. `app` và `tvui` cần Android SDK có `platforms;android-37.1` (`ANDROID_HOME` hoặc `local.properties`).

```sh
./gradlew test lint :app:assembleDebug                    # như job build của CI
./gradlew :core:test :server:test --configure-on-demand   # không cần Android SDK
./gradlew :tvui:testDebugUnitTest --tests '*PickScreenTest'
./gradlew :server:runDev                                  # trang điện thoại với TV giả, http://localhost:8080
./gradlew :server:runDev --args="setup clockBehind"       # màn cài đặt lần đầu / đồng hồ TV chạy lùi
(cd web-tests && npm ci && npx playwright install chromium && npm test)   # trang điện thoại trong Chromium
./gradlew :app:connectedDebugAndroidTest                  # cần máy ảo (CI: Android TV API 28), giờ máy từ 12:00
scripts/tv-e2e.sh                                         # cả app trên máy ảo; XOÁ dữ liệu, đừng chạy trên TV thật
```

- Test báo `InvalidPathException` (tên test tiếng Việt) thì đặt `LC_ALL=C.UTF-8`.
- Đổi giao diện TV: test không so ảnh, phải mở ảnh trong `tvui/build/outputs/roborazzi/` và đối chiếu với `tv-giao-dien/ui/`.
- Build để cài đè lên bản release cần `DEBUG_KEYSTORE_FILE`; không có thì dùng debug key của máy.

## Bố cục

`core` (Kotlin JVM, luật giờ) ← `server` (Ktor cổng 8080, trang điện thoại HTML/CSS/JS không bước build) và `tvui` (Compose) ← `app` (`TimerAccessibilityService` nối mọi thứ).

Mọi lệnh, từ remote hay điện thoại, đi qua `TimerRuntime.dispatch` → `reduce()`. Điện thoại tự hỏi `GET /api/state` mỗi 2 giây, TV không đẩy gì.

## Quy ước

- `core` và `server` không import `android.*`. Luật giờ nằm ở `core`, không nằm ở `server` hay `app`.
- `tvui` không giữ trạng thái phiên; thêm hành vi qua `TvScreen`/`TvAction`.
- Đo thời lượng bằng đồng hồ đơn điệu (`SystemClock.elapsedRealtime`), không bằng giờ hệ thống: đồng hồ TV có thể sai (1970) lúc mới bật.
- Ngoài việc tự cập nhật từ GitHub Releases, app không tải gì từ Internet.
- Commit kiểu `feat(web): …`, `fix(web): …`, `docs: …`. Chữ giao diện, comment, tên test phần lớn tiếng Việt; làm theo file đang sửa.
- Đổi hành vi thì cập nhật [tài liệu thiết kế](tv-giao-dien/2026-12-27-gioi-han-gio-tv-design.md). Đổi `README.md` thì đổi cả `README.vi.md`.
- Không sửa bản cũ ở gốc repo (`2026-12-27-gioi-han-gio-tv-design_1.md`, `tv-giao-dien.zip`).

## Dễ gây mất dữ liệu hoặc hỏng cập nhật

- Trường mới trong `PersistedState` / `AuthData` / `DayUsage` phải có giá trị mặc định. File không giải mã được bị coi như chưa có dữ liệu, tức mất cài đặt hoặc PIN.
- Đổi `applicationId`, khoá ký hoặc để `versionCode` không tăng thì TV không cập nhật được.
- Đổi tên file release thì sửa cả `ci.yml` và `app/update/GitHubReleases.kt`.

## Chỗ phải sửa cùng nhau

| Thay đổi | Cùng sửa |
|---|---|
| Thêm `Command` | `Command.kt`, `reduce()`, `allowedWithoutData()` trong `TimerRuntime.kt`; nếu điện thoại gửi thì `CommandDto` và `app.js` |
| Thêm `Session` hoặc `TvScreen` | `ScreenMapper.kt`, `toDto()`, `TvScreenContent.kt`, `app.js` |
| Đổi tên bé | `ScreenMapper.kt`, `tvui/.../ChildNames.kt`, `Dto.kt`, `app.js`, `index.html`, `DevServer.kt` |
| Đổi màu bé | `tvui/.../theme/Colors.kt` và `web/style.css` |

Quy tắc riêng cho trang điện thoại và cho app Android nằm ở `.claude/rules/`, tự nạp khi đụng tới file tương ứng.

## Đọc khi cần

- [docs/cai-dat-tren-tv.md](docs/cai-dat-tren-tv.md): cài lên TV, gỡ khi bị kẹt, cập nhật.
- [docs/tv-sony-findings.md](docs/tv-sony-findings.md): hành vi đã đo trên TV thật.
- [README.vi.md](README.vi.md#khóa-ký-apk): tạo khoá ký APK.
- [Plan](docs/plans/2026-12-27-kids-tv-timer.md): ràng buộc chung, quyết định D1 đến D9. Chữ ký API trong đó đã cũ, lấy theo source.

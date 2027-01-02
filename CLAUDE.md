# kids-tv-timer

Giới hạn giờ xem TV cho hai bé trên Android TV / Google TV. Mỗi bé một quỹ giờ mỗi ngày, bố mẹ điều khiển bằng trang web trên điện thoại cùng Wi-Fi. TV đang dùng thật là Sony BRAVIA, Android 9 (API 28). Repo là **public**.

Tài liệu:
- [docs/cai-dat-tren-tv.md](docs/cai-dat-tren-tv.md): cài lên TV, thiết lập, gỡ khi bị kẹt, cập nhật.
- [README.md](README.md) (tiếng Anh) và [README.vi.md](README.vi.md#khóa-ký-apk): giới thiệu, tạo khoá ký APK. Đổi một bản thì đổi cả bản kia.
- [Thiết kế](tv-giao-dien/2026-12-27-gioi-han-gio-tv-design.md) và ảnh chuẩn `tv-giao-dien/ui/*.png`.
- [docs/tv-sony-findings.md](docs/tv-sony-findings.md): hành vi đã đo trên TV thật.
- [Plan](docs/plans/2026-12-27-kids-tv-timer.md): ràng buộc chung và các quyết định D1 đến D9. Chữ ký API trong plan đã cũ, lấy theo source.

## Chức năng chính

- TV che màn hình để chọn bé (Coca = `ChildId.CHI`, Sóc = `ChildId.EM`), mỗi lần một bé. Tuỳ chọn "Cần bố mẹ duyệt".
- Trừ giờ khi đang xem, báo trước 5 và 1 phút, hết giờ thì khoá. Mức ngày thường và cuối tuần riêng.
- Giờ đi ngủ (mặc định tắt): khoá tới 06:00.
- Điện thoại: thêm bớt giờ, chuyển giờ đã xem giữa hai bé, chọn người xem, khoá/mở, chế độ bố mẹ, lịch sử xem theo tuần, tháng, năm và tải file CSV (giữ mọi ngày).
- Trên TV vào chế độ bố mẹ bằng mã TOTP. Chế độ bố mẹ tự thoát sau 30 phút không thao tác.
- App tự cập nhật từ GitHub Releases khi bấm trên điện thoại.

## Kiến trúc

| Module | Loại | Việc | Phụ thuộc |
|---|---|---|---|
| `core` | Kotlin JVM | Luật giờ (`SessionRules.kt`: `reduce`, `tick`, `restore`; `BudgetRules.kt`; `Bedtime.kt`), kiểu dữ liệu, PIN/TOTP, interface (`Contracts.kt`) | |
| `server` | Kotlin JVM | Ktor CIO cổng 8080 (`Api.kt`, `Dto.kt`), mDNS `tv.local`, trang điện thoại ở `src/main/resources/web/` (HTML/CSS/JS thuần, không bước build) | `core` |
| `tvui` | Android library | Màn hình Compose không giữ trạng thái: vào `TvScreen`, ra `TvAction` | `core` |
| `app` | Android app | `TimerAccessibilityService` nối mọi thứ; `runtime/`, `overlay/`, `guard/`, `storage/`, `update/` | cả ba |

Luồng dữ liệu:
- Lệnh: remote → `TvPresenter`, hoặc điện thoại → `POST /api/command` → `TimerRuntime.dispatch` → `reduce()`. Mọi lệnh và nhịp 1 giây đi qua một mutex.
- Hiển thị TV: `TimerRuntime.state` → `toScreen()` (`ScreenMapper.kt`) → `TvScreenContent` trong cửa sổ overlay. `null` nghĩa là không che.
- Hiển thị điện thoại: `app.js` hỏi `GET /api/state` mỗi 2 giây, TV không đẩy gì.
- Lưu trữ: `state.json` và `auth.json` (kèm `.bak`) trong `filesDir`, ghi qua `AtomicJsonFile`. `state.json` chỉ giữ 7 ngày lịch sử gần nhất, cũ hơn ở `history.json` (`FileStateStore` tách và ghép lại).
- Lịch sử dài: điện thoại chỉ hỏi `GET /api/history` khi mở màn lịch sử, vì `/api/state` bị hỏi mỗi 2 giây.
- `AppGraph` là singleton của tiến trình.

## Stack

Phiên bản nằm ở `gradle/libs.versions.toml`: AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, Ktor 3.6.3, coroutines 1.11.0, Robolectric 4.18.1, Roborazzi 1.84.0. Gradle 9.9.4 (wrapper). Java target 17 (CI dùng JDK 17). `compileSdk 37.1`, `targetSdk 34`, `minSdk 26`.

## Cài đặt và chạy

Cần JDK 17 trở lên. Build `app`/`tvui` cần Android SDK có `platforms;android-37.1`, chỉ đường dẫn bằng `ANDROID_HOME` hoặc `sdk.dir` trong `local.properties`.

```sh
./gradlew :server:runDev                                  # trang điện thoại với dữ liệu giả, http://localhost:8080
./gradlew :server:runDev --args="setup clockBehind"       # màn cài đặt lần đầu / đồng hồ TV chạy lùi
./gradlew :app:assembleDebug                              # app/build/outputs/apk/debug/app-debug.apk
```

PIN, mã cài đặt, mã xác thực của server giả được in ra khi chạy. Cài APK lên TV: xem [docs/cai-dat-tren-tv.md](docs/cai-dat-tren-tv.md).

## Test và lint

```sh
./gradlew test lint :app:assembleDebug                    # giống job build của CI
./gradlew :core:test :server:test --configure-on-demand   # không cần Android SDK
./gradlew :tvui:testDebugUnitTest --tests '*PickScreenTest'
# cần máy ảo/thiết bị (CI dùng Android TV API 28); test giờ đi ngủ cần giờ trên máy từ 12:00 trở đi
./gradlew :app:connectedDebugAndroidTest
(cd web-tests && npm ci && npx playwright install chromium && npm test)
                                                          # trang điện thoại trong Chromium, với TV giả
scripts/tv-e2e.sh                                         # cả app trên máy ảo đang chạy (job emulator); xoá dữ liệu, đừng chạy trên TV thật
```

- Nếu test báo `InvalidPathException` (tên test tiếng Việt), đặt `LC_ALL=C.UTF-8`.
- Ảnh chụp của `tvui` được ghi ra `tvui/build/outputs/roborazzi/`. Test không so ảnh, phải tự mở xem và đối chiếu với `tv-giao-dien/ui/`.
- Repo không cấu hình formatter hay linter Kotlin; `lint` là Android lint.

Đã chạy ngày 2026-12-29 ở commit `a791bf8` (Linux, JDK 21, Gradle 9.9.4 cài sẵn thay cho wrapper vì mạng chặn tải): dòng 1 và 2 của khối trên, lệnh `--tests`, `runDev`. **Chưa kiểm chứng ở lần đó:** `connectedDebugAndroidTest` (không có máy ảo), `./gradlew` tự tải Gradle, các lệnh `adb`, `scripts/splash.js`.

## CI và phát hành

[`.github/workflows/ci.yml`](.github/workflows/ci.yml): job `build`, `emulator` và `web` chạy cho mọi PR. Push lên `main` mà cả ba xanh và APK ký bằng khoá cố định thì **tự phát hành** release `build-<run_number>` (`app.apk`, `version.json`), TV sẽ thấy bản mới. Tức là merge vào `main` là đưa bản mới tới TV.

## Biến môi trường

Chạy và test trên máy không cần biến nào ngoài Android SDK.

| Tên | Mục đích |
|---|---|
| `ANDROID_HOME` | Đường dẫn Android SDK |
| `VERSION_CODE` | CI đặt cho `versionCode`/`versionName`. Không đặt thì là 1 / `0.1.0` |
| `DEBUG_KEYSTORE_FILE` | Đường dẫn khoá ký APK. Không đặt thì dùng debug key của máy, APK đó không cài đè được bản release |
| `DEBUG_KEYSTORE_BASE64` | Secret của GitHub Actions, CI giải mã ra file trên |

Không commit khoá (`*.keystore`, `*.jks`).

## Quy ước và khi sửa

- `core` và `server` không import `android.*`. Luật giờ nằm ở `core`, không nằm ở `server` hay `app`.
- `tvui` không giữ trạng thái phiên; thêm hành vi qua `TvScreen`/`TvAction`.
- Đo thời lượng bằng đồng hồ đơn điệu (`SystemClock.elapsedRealtime`), không bằng giờ hệ thống.
- Ngoài việc tự cập nhật (GitHub Releases), app không tải gì từ Internet; phông Baloo 2 đóng gói sẵn.
- Commit kiểu `feat(web): …`, `fix(web): …`, `docs: …`. Chữ trên giao diện, comment và tên test phần lớn bằng tiếng Việt; làm theo file đang sửa.
- Đổi hành vi thì cập nhật tài liệu thiết kế trong `tv-giao-dien/`. Hai bản ở gốc repo (`2026-12-27-gioi-han-gio-tv-design_1.md`, `tv-giao-dien.zip`) là bản cũ, không sửa.

Chỗ phải sửa cùng nhau:

| Thay đổi | Cùng sửa |
|---|---|
| Thêm `Command` | `Command.kt`, `reduce()`, `allowedWithoutData()` trong `TimerRuntime.kt`; nếu điện thoại gửi thì `CommandDto` và `app.js` |
| Thêm `Session` hoặc `TvScreen` | `ScreenMapper.kt`, `toDto()`, `TvScreenContent.kt`, `app.js` |
| Đổi API điện thoại | `Api.kt`/`Dto.kt`, `app.js`, server giả `server/src/test/.../DevServer.kt` (viết tay, `DevServerTest` kiểm) và TV giả `web-tests/fake-tv.js` |
| Đổi cách ghép trang (`PhonePage.kt`) | `web-tests/fake-tv.js` ghép trang y như vậy |
| Đổi tên bé | `ScreenMapper.kt`, `tvui/.../ChildNames.kt`, `Dto.kt`, `app.js`, `index.html`, `DevServer.kt` |
| Đổi màu bé | `tvui/.../theme/Colors.kt` và `web/style.css` |
| Sửa màn "Đang tìm TV" trong `index.html` | chạy `node scripts/splash.js` (cần gói `playwright`) để tạo lại `web/splash/*.png` |
| Đổi tên file release | `ci.yml` và `app/update/GitHubReleases.kt` |

## Dễ gây lỗi

- **Đổi `PersistedState` / `AuthData` / `DayUsage`:** trường mới phải có giá trị mặc định. File không giải mã được bị coi như chưa có dữ liệu, tức mất cài đặt hoặc PIN.
- `FileStateStore` và `FileAuthStore` chỉ được tạo một đối tượng mỗi loại. `load()` ném `IOException` thì TV khoá, không được ghi đè.
- Đổi `applicationId`, khoá ký hoặc để `versionCode` không tăng thì TV không cập nhật được.
- Che màn hình không dừng tiếng: `OverlayHost` gửi phím Pause cho app trong `PAUSABLE` (hiện chỉ YouTube TV), app khác thì về Home. Chỉ thêm app sau khi thử trên TV.
- `KeyPolicy` chặn mọi phím không nằm trong danh sách cho qua, kể cả phím lạ (remote Sony gửi 189, 191, 196). Nút Nguồn vẫn tắt được TV.
- `SettingsGuard` chặn Cài đặt, Google Play, trình cài gói khi không ở chế độ bố mẹ. Không chặn hộp âm lượng Sony.
- Chưa có PIN thì TV bị che kín. Trước khi cài lên TV thật, TV phải có mạng.
- Đồng hồ TV có thể sai (1970) lúc mới bật: ngày lùi không làm mới quỹ, năm trước 2026 thì bỏ qua giờ đi ngủ.
- API chỉ nhận `Host` là địa chỉ IP, `localhost` hoặc `tv.local` (chống DNS rebinding). Giữ kết nối là HTTP trong mạng nhà; cookie không có `Secure`.
- TV phục vụ `/` và `/index.html` là một trang đã nhúng sẵn `style.css` và `app.js` (`PhonePage.kt`), điện thoại giữ trang này 30 ngày. `index.html` phải giữ đúng một lần thẻ `<link>` tới CSS, khối nạp `app.js` và `<meta name="app-version">`; CSS/JS không được chứa `</style`, `</script`. Server giả không nhúng.
- Trang điện thoại phải chạy trên iOS trước 16 (không dùng `AbortSignal.timeout`). TV đóng kết nối rảnh sau 45 giây, nên lần gửi đầu có thể lỗi (xem `wake`/`login` trong `app.js`).
- Chưa thử trên TV thật: che Netflix (nhà không dùng). Che truyền hình (issue #2) và HDMI (issue #18) đã đạt; mở khoá xong TV ở màn Home.

# Plan làm app Kids TV Timer

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Một APK cài được lên TV Sony (Android TV / Google TV), giới hạn giờ xem cho từng bé và điều khiển từ điện thoại cùng Wi-Fi. Trước khi lên TV thật, app chạy được trên máy ảo Android TV.

**Architecture:** Luật giờ là Kotlin thuần (`:core`). Web server (`:server`) cũng chạy trên JVM, nên thử được trên máy tính. Giao diện TV (`:tvui`) là các màn hình Compose không giữ trạng thái. `:app` nối ba phần lại trong một Accessibility Service: phủ màn hình, chặn phím, đếm giờ.

**Tech Stack:** Kotlin, Gradle, Jetpack Compose, Ktor (CIO), kotlinx.serialization, ZXing core, JUnit, Robolectric, Roborazzi, GitHub Actions.

**Spec:** `tv-giao-dien/2026-12-27-gioi-han-gio-tv-design.md` (giống hệt bản `_1.md` ở thư mục gốc). Ảnh chuẩn: `tv-giao-dien/ui/*.png`.

## Global Constraints

- Package `com.orbytedev.tvtimer`. `minSdk 26`, `targetSdk 34`, JDK 17.
- Phiên bản tra ngày 2026-12-27: AGP 9.5.3 (cần Gradle từ 9.6.0), Gradle 9.9.4, Kotlin 2.5.0, Compose BOM 2026.12.00, Ktor 3.6.3, coroutines 1.11.0, ZXing core 3.6.0, Robolectric 4.18.1, Roborazzi 1.84.0. Chưa build thử cùng nhau; Task 1 được đổi phiên bản nếu xung đột và ghi lại ở `gradle/libs.versions.toml`.
- `:core` và `:server` không được import `android.*`. Luật giờ không nằm trong `:server`.
- PIN không bao giờ nhập trên TV. Mã một lần (TOTP) dùng rồi thì không dùng lại được.
- Đo thời lượng bằng đồng hồ đơn điệu (`SystemClock.elapsedRealtime`), không bằng giờ hệ thống.
- Phông Baloo 2 đóng gói kèm app. Không tải gì từ Internet lúc chạy.
- Màu: nền TV `#17163A`, nền hết giờ `#0F0E2B`, thẻ `#2A2866`, thẻ đang chọn `#4A3F8F`, viền thẻ `#3B3885`, chữ `#FFF8EC`, chữ phụ `#CFCBF5`, vàng `#FFD23F`.
- Chữ trên giao diện chép đúng theo ảnh trong `ui/`. `ui/source/*.dc.html` chỉ để tra số đo và hình SVG, không dùng lại làm mã.
- Mức mặc định (ngày thường / cuối tuần): Chị 60 / 90 phút, Em 30 / 45 phút. Cuối tuần là thứ Bảy và Chủ nhật. Bước chỉnh là 15 phút.

## Quyết định tạm (spec chưa chốt, đổi được)

| # | Chuyện | Plan đang làm theo |
|---|---|---|
| D1 | Bé chọn hồ sơ của bé kia | Không chặn ở bản đầu. Muốn chặt thì bật "Cần bố mẹ duyệt" |
| D2 | Sao khi lẻ phút hoặc được cộng thêm | Số sao sáng = làm tròn lên (phút còn / 15). Tổng số sao = số lớn hơn giữa mức ngày / 15 (làm tròn lên) và số sao sáng, tối đa 8. Chữ "Còn N phút" làm tròn lên |
| D3 | Bị từ chối duyệt | Về màn hình chọn, có dòng "Bố mẹ bảo chưa được, lát nữa mình thử lại nhé" (mockup thì khoá TV) |
| D4 | Đổi người giữa chừng | Mở biểu tượng app trên TV thì về màn hình chọn. Chưa làm phím tắt |
| D5 | Đặt PIN lần đầu | TV hiện mã cài đặt 6 số. Trên điện thoại nhập mã đó rồi tạo PIN 4 đến 6 số |
| D6 | Khoá ngay | Dùng bố cục màn hình hết giờ, chữ "Bố mẹ tạm khoá TV rồi", chỉ có nút "Bố mẹ mở khoá" |
| D7 | Nhập mã trên TV | Từ màn hình chờ duyệt: duyệt cho bé xem, vẫn tính giờ. Từ chỗ khác: vào chế độ bố mẹ |
| D8 | Chế độ bố mẹ tự thoát sau 30 phút không thao tác | Làm đúng spec. Lưu ý: bố mẹ xem phim quá 30 phút không bấm remote sẽ bị hỏi lại |
| D9 | Đổi mức ngày khi đang dùng | Áp dụng ngay cho hôm nay, giữ nguyên số phút đã xem và đã cộng |

## Điều đã kiểm tra trước khi viết

- Quyền Accessibility cho app cài bằng adb: mã nguồn AOSP chỉ gắn "restricted settings" cho gói cài từ file tải về hoặc file cục bộ, nên cài bằng `adb install` không rơi vào nhóm này. Cần xác nhận trên TV Sony (Task 2).
- Phủ màn hình **không dừng phim phía sau**, tiếng vẫn phát. Khi khoá, app phải về Home (`GLOBAL_ACTION_HOME`) và chiếm audio focus, rồi mới phủ (Task 13). Spec chưa nói đến việc này.
- Chưa tìm được tài liệu nào khẳng định lớp phủ che được HDMI hoặc chặn được phím Home trên TV Sony. Chỉ thử trên TV thật mới biết.
- Action `android-emulator-runner` hỗ trợ target `android-tv` và `google-tv`, nên CI chạy được máy ảo TV. Máy ảo không có HDMI.

## Môi trường chạy thử

| Môi trường | Thử được gì | Lệnh |
|---|---|---|
| JVM | Luật giờ, mã, API | `./gradlew :core:test :server:test` |
| Trình duyệt trên máy tính | Trang điện thoại với dữ liệu giả | `./gradlew :server:runDev` rồi mở `http://localhost:8080` |
| Máy ảo Android TV | Cả app, trừ HDMI và phím riêng của Sony | Android Studio, hoặc CI ở Task 17 |
| TV Sony | Tất cả | `adb install`, xem Task 18 |

## Thứ tự làm

| Đợt | Task | Kết quả |
|---|---|---|
| M0 Nền | 1, 2 | Project build được; biết TV Sony có cho làm theo cách này không |
| M1 Các phần độc lập | 3 đến 14 | Từng phần có test riêng, làm song song được |
| M2 Ráp lại | 15, 16 | **APK chạy được trên máy ảo và TV** |
| M3 Kiểm chứng | 17, 18 | Test tự động trên máy ảo; nghiệm thu trên TV Sony |

Sau Task 1, tám việc bắt đầu được cùng lúc: 2, 3, 5, 6, 7, 8, 9, 13. Nếu Task 2 cho thấy TV Sony không phủ được màn hình hoặc không giữ được service, **dừng Task 13 đến 18 và thiết kế lại**; `:core` và `:server` vẫn dùng được.

## Review Focus

1. TV vừa bật, giờ hệ thống còn sai (1970) rồi mới đồng bộ: quỹ không được làm mới hai lần (Task 3).
2. Rút điện khi đang xem: mất tối đa 15 giây đã tính; file hỏng thì không cho xem thả ga (Task 6).
3. TV đổi IP hoặc mất Wi-Fi: mã QR đổi theo, bé vẫn xem và vẫn bị tính giờ (Task 16).
4. Bé bấm liên tục hoặc giữ phím lúc màn hình khoá hiện lên: không phím nào lọt xuống app phía sau (Task 13).
5. Hai điện thoại bố mẹ cùng bấm: lệnh xử lý lần lượt, không mất lệnh nào (Task 15).

---

### Task 1: Dựng project 4 module, interface chung và CI

**Đợt:** M0 · **Phụ thuộc:** không · **Nhãn:** app

Mọi task sau dựa vào các kiểu dưới đây, nên phải chép đúng tên.

**Files:**
- Create: `settings.gradle.kts`, `gradle/libs.versions.toml`, Gradle wrapper, `build.gradle.kts` của `:core`, `:server` (JVM), `:tvui` (Android library), `:app` (Android application)
- Create: `core/src/main/kotlin/com/orbytedev/tvtimer/core/{Model,Command,Contracts}.kt`
- Create: `tvui/src/main/kotlin/com/orbytedev/tvtimer/tvui/TvScreen.kt`
- Create: `app/src/main/AndroidManifest.xml`, `app/.../MainActivity.kt` (tạm hiện chữ "Kids TV Timer")
- Create: `.github/workflows/ci.yml`

**Produces, `:core`:**

```kotlin
@Serializable enum class ChildId { CHI, EM }
@Serializable data class DailyLimit(val weekdayMin: Int, val weekendMin: Int)
@Serializable data class Settings(val limits: Map<ChildId, DailyLimit>, val approvalRequired: Boolean = false)
@Serializable data class Budget(val day: String /* yyyy-MM-dd */, val usedSec: Map<ChildId, Long>, val bonusSec: Map<ChildId, Long>)

sealed interface Session {
    data object Choosing : Session
    data class WaitingApproval(val viewers: Set<ChildId>) : Session
    data class Watching(val viewers: Set<ChildId>) : Session
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : Session
    data object Locked : Session
    data class ParentMode(val idleSec: Long = 0) : Session
}
enum class Notice { DENIED }
data class TimerState(val settings: Settings, val budget: Budget, val session: Session,
                      val notice: Notice? = null, val clockBehind: Boolean = false)

sealed interface Command {
    data class Select(val viewers: Set<ChildId>) : Command
    data object Approve : Command
    data object Deny : Command
    data class AdjustTime(val child: ChildId, val deltaMin: Int) : Command
    data class TransferUsed(val from: ChildId, val to: ChildId, val minutes: Int) : Command
    data class SetLimit(val child: ChildId, val limit: DailyLimit) : Command
    data class SetApprovalRequired(val on: Boolean) : Command
    data object LockNow : Command
    data object Unlock : Command
    data object EnterParentMode : Command
    data object ExitParentMode : Command
    data object ParentActivity : Command
    data object ChangeViewer : Command
    data object ScreenOff : Command
    data object ScreenOn : Command
    data object ResetDay : Command
}
enum class RejectReason { RECEIVER_NOT_ENOUGH, NOT_ENOUGH_USED, NOT_ALLOWED_NOW }
sealed interface CommandResult { data object Ok : CommandResult; data class Rejected(val reason: RejectReason) : CommandResult }

interface TimerController {
    val state: StateFlow<TimerState>
    val warnings: SharedFlow<Int>               // 5 hoặc 1 (phút)
    suspend fun dispatch(command: Command): CommandResult
}

@Serializable data class PersistedState(val settings: Settings, val budget: Budget, val locked: Boolean)
interface StateStore { fun load(): PersistedState?; fun save(state: PersistedState) }

@Serializable data class AuthData(val pinHash: String? = null, val pinSalt: String? = null, val tokenHashes: List<String> = emptyList(),
                                  val totpSecretBase32: String, val lastTotpStep: Long = -1)
interface AuthStore { fun load(): AuthData?; fun save(data: AuthData) }

sealed interface LoginResult { data class Ok(val token: String) : LoginResult; data object Wrong : LoginResult; data class LockedOut(val seconds: Long) : LoginResult }
interface PinAuth {
    fun isPinSet(): Boolean
    fun setupCode(): String?                    // null khi đã có PIN
    fun setUp(code: String, pin: String, client: String): LoginResult   // client: địa chỉ IP máy gọi
    fun login(pin: String, client: String): LoginResult
    fun loginWithCode(pin: String, code: String, client: String): LoginResult   // PIN kèm mã TOTP, khi bị khoá
    fun isValidToken(token: String): Boolean
    fun revokeAllTokens()
}
enum class CodeResult { OK, WRONG, REUSED, LOCKED_OUT }
interface CodeAuth { fun verify(code: String): CodeResult; fun enrollmentUri(): String }
```

**Produces, `:tvui`:**

```kotlin
data class KidCard(val id: ChildId, val name: String, val minutesLeft: Int, val litStars: Int, val totalStars: Int)
enum class CodeError { WRONG, REUSED, LOCKED_OUT }
sealed interface TvScreen {
    data class Setup(val code: String, val url: String?) : TvScreen
    data class Pick(val kids: List<KidCard>, val url: String?, val notice: String? = null) : TvScreen
    data class Waiting(val viewers: Set<ChildId>) : TvScreen
    data class ParentCode(val error: CodeError? = null) : TvScreen
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : TvScreen
    data object Locked : TvScreen
}
sealed interface TvAction {
    data class Start(val viewers: Set<ChildId>) : TvAction
    data object OpenParentCode : TvAction
    data class SubmitCode(val code: String) : TvAction
    data object Back : TvAction
    data object PickAgain : TvAction
}
```

- [ ] Tạo wrapper, version catalog và 4 module. `:server` và `:tvui` phụ thuộc `:core`; `:app` phụ thuộc cả ba.
- [ ] Thêm các kiểu ở trên, và `fun defaultSettings(): Settings` với mức mặc định trong Global Constraints.
- [ ] Test `DefaultSettingsTest`: Chị 60/90, Em 30/45, `approvalRequired == false`.
- [ ] Manifest: `android.software.leanback` required=true, `android.hardware.touchscreen` required=false, `LEANBACK_LAUNCHER`, banner 320×180, quyền `INTERNET` và `ACCESS_NETWORK_STATE`.
- [ ] CI chạy cho mỗi pull request: `./gradlew test lint :app:assembleDebug`, rồi tải `app-debug.apk` lên làm artifact.

**Xong khi:** CI xanh; tải APK từ CI về, cài lên máy ảo Android TV thì thấy app trên màn hình chính.

### Task 2: App thử nghiệm trên TV Sony, trả lời 4 câu hỏi ở mục 6 của spec

**Đợt:** M0 · **Phụ thuộc:** Task 1 · **Nhãn:** needs-tv

Quyết định cả hướng đi. Code ở đây chỉ để thử, bỏ sau khi có kết quả. **Cần người ngồi trước TV.**

**Files:**
- Create: module `:probe` (`applicationId com.orbytedev.tvtimer.probe`) gồm `ProbeService.kt` (AccessibilityService) và `ProbeServer.kt`
- Create: `docs/tv-sony-findings.md`

**Cách hoạt động:** Service phủ một lớp `TYPE_ACCESSIBILITY_OVERLAY` kín màn hình, nhận focus, tự gỡ sau 60 giây để không bị kẹt. Lớp phủ hiện tên và mã phím vừa bấm. Service khai báo `canRequestFilterKeyEvents` và nuốt mọi phím trừ âm lượng. Server ở cổng 8080: `GET /` trả giờ hiện tại, `POST /show` bật lớp phủ, `POST /home-show` về Home rồi bật lớp phủ, `GET /log` trả các package vừa mở và các phím đã nhận.

- [ ] Viết `:probe`, thử trên máy ảo.
- [ ] Cài: `adb connect <ip>:5555`, `adb install probe.apk`, rồi bật service trong Cài đặt. Nếu không bật được thì dùng `adb shell settings put secure enabled_accessibility_services <component>` (ghi nối, không ghi đè service có sẵn).
- [ ] Điền bảng trong `docs/tv-sony-findings.md`, mỗi dòng ghi Đạt hoặc Không và ghi chú:
  1. Lớp phủ che được: YouTube, Netflix, truyền hình, HDMI.
  2. Với `/show`, tiếng còn phát không? Với `/home-show`, tiếng có dừng không? Ghi cho từng nguồn ở trên.
  3. Phím nào vẫn lọt: Home, Back, Input, Cài đặt, Netflix, YouTube, trợ lý giọng nói, Nguồn.
  4. Service còn chạy sau khi: tắt mở bằng remote, rút điện, cập nhật app. Bao lâu sau khi bật TV thì service chạy lại?
  5. Tên package của Cài đặt, cài đặt nhanh, Google Play, màn hình gỡ app (lấy từ `/log`).
  6. Điện thoại mở được trang khi TV vừa bật lại từ chế độ chờ không? Khi TV đang chờ thì sao?
- [ ] Ghi model TV và phiên bản Android (`adb shell getprop ro.product.model`, `ro.build.version.release`).

**Xong khi:** bảng đủ kết quả và có kết luận Làm tiếp hoặc Thiết kế lại. Mục 1 (che màn hình) hoặc mục 4 (sống qua tắt mở) không đạt thì là Thiết kế lại.

### Task 3: Luật quỹ giờ theo ngày

**Đợt:** M1 · **Phụ thuộc:** Task 1 · **Nhãn:** core

**Files:** Create `core/.../core/BudgetRules.kt`; Test `core/src/test/kotlin/.../BudgetRulesTest.kt`

**Produces:**

```kotlin
fun remainingSec(settings: Settings, budget: Budget, child: ChildId): Long   // max(0, mức hôm nay + bonus - used)
fun charge(settings: Settings, budget: Budget, viewers: Set<ChildId>, elapsedSec: Long): Budget
fun adjust(settings: Settings, budget: Budget, child: ChildId, deltaMin: Int): Budget
fun transferUsed(settings: Settings, budget: Budget, from: ChildId, to: ChildId, minutes: Int): Pair<Budget, CommandResult>
fun rollDay(budget: Budget, today: LocalDate): Budget
fun isClockBehind(budget: Budget, today: LocalDate): Boolean
fun starsFor(remainingSec: Long, limitMin: Int): Pair<Int, Int>               // sáng, tổng (D2)
```

- [ ] Viết test, chạy `./gradlew :core:test --tests '*BudgetRulesTest'` và thấy fail:
  - Thứ Sáu 2027-01-01: Chị còn 3600 giây. Thứ Bảy 2027-01-02: còn 5400 giây.
  - Xem chung 600 giây: cả hai bé đều bị trừ 600.
  - `charge` quá số còn lại: còn 0, không âm; sau đó cộng 15 phút thì còn đúng 900 giây (`charge` không ghi used vượt quỹ).
  - Bớt 15 phút khi chỉ còn 10 phút: còn 0; cộng lại 15 phút thì còn 15 phút.
  - Chuyển 15 phút Chị sang Em khi Em còn 10 phút: `RECEIVER_NOT_ENOUGH`, quỹ không đổi. Khi Chị mới xem 5 phút: `NOT_ENOUGH_USED`.
  - Sang ngày mới: used và bonus về 0. Giờ thừa hôm trước không cộng dồn.
  - Ngày lùi (2027-01-02 về 2027-01-01, hoặc về 1970-01-01): quỹ giữ nguyên, `isClockBehind == true`; quay lại 2027-01-02 vẫn không làm mới.
  - Sao: (2700 giây, 60) là 3/4. (2760, 60) là 4/4. (4500, 60) là 5/5. (0, 30) là 0/2. (36000, 60) là 8/8.
- [ ] Viết code cho test xanh, commit `feat(core): daily budget rules`.

**Xong khi:** toàn bộ test trên xanh.

### Task 4: Luật phiên xem: chọn người, duyệt, khoá, hết giờ, chế độ bố mẹ

**Đợt:** M1 · **Phụ thuộc:** Task 3 · **Nhãn:** core

**Files:** Create `core/.../core/SessionRules.kt`; Test `core/src/test/kotlin/.../SessionRulesTest.kt`

**Produces:**

```kotlin
data class Reduction(val state: TimerState, val result: CommandResult, val warnings: List<Int> = emptyList())
fun reduce(state: TimerState, command: Command, today: LocalDate): Reduction
data class TickResult(val state: TimerState, val warnings: List<Int>)
fun tick(state: TimerState, elapsedSec: Long, today: LocalDate): TickResult
fun restore(saved: PersistedState?, today: LocalDate): TimerState             // null thì dùng defaultSettings()
```

**Bảng chuyển trạng thái** (lệnh không có trong bảng: `NOT_ALLOWED_NOW`, state giữ nguyên):

| Lệnh | Điều kiện | Kết quả |
|---|---|---|
| Select(v) | Choosing, v khác rỗng | có bé hết giờ: TimeUp; cần duyệt: WaitingApproval(v); còn lại: Watching(v) |
| Approve / Deny | WaitingApproval | Watching / Choosing kèm `Notice.DENIED` |
| ChangeViewer | mọi lúc trừ Locked | Choosing |
| LockNow / Unlock | mọi lúc / Locked | Locked / người đang xem lúc khoá (Choosing nếu lúc đó không ai xem, hoặc TV đã tắt) |
| EnterParentMode / ExitParentMode | mọi lúc / ParentMode | ParentMode(0) / Choosing |
| ParentActivity | ParentMode | idleSec về 0 |
| ScreenOff, ScreenOn | mọi lúc | Choosing; riêng Locked giữ nguyên |
| AdjustTime, TransferUsed, SetLimit, SetApprovalRequired | mọi lúc | sửa quỹ hoặc cài đặt; phiên giữ nguyên |
| ResetDay | `clockBehind` và giờ TV đã đồng bộ (từ năm 2026) | `budget.day = today`, used và bonus về 0 |

- [ ] Viết test cho từng dòng của bảng, và thêm:
  - Chỉ `Watching` bị trừ giờ; `ParentMode`, `Choosing`, `WaitingApproval`, `Locked` thì không.
  - Đang xem chung, Em về 0: `TimeUp(expired={EM}, canContinue={CHI})`. Chỉ Chị xem và về 0: `canContinue` rỗng.
  - Cảnh báo tính theo bé còn ít nhất trong số đang xem: từ 301 xuống 299 giây phát `[5]`, từ 61 xuống 59 phát `[1]`, mỗi mốc một lần. Tick 400 giây từ 310 về 0 thì vào TimeUp và không phát cảnh báo.
  - `ParentMode` sau 1800 giây không có `ParentActivity`: Choosing.
  - Qua 0 giờ khi đang xem: quỹ làm mới, vẫn Watching.
  - Giảm mức ngày làm quỹ của bé đang xem về 0: tick kế tiếp vào TimeUp.
  - `notice` mất sau lệnh `Select` kế tiếp.
  - `restore`: luôn về Choosing, trừ `locked == true` thì về Locked.
- [ ] Viết code cho test xanh, commit `feat(core): session rules`.

**Xong khi:** mỗi dòng của bảng có ít nhất một test xanh.

### Task 5: PIN, phiên đăng nhập điện thoại và mã một lần (TOTP)

**Đợt:** M1 · **Phụ thuộc:** Task 1 · **Nhãn:** core

**Files:** Create `core/.../core/auth/{DefaultPinAuth,TotpCodeAuth,AttemptLimiter}.kt`; Test cùng tên trong `core/src/test`

**Produces:** `class DefaultPinAuth(store: AuthStore, random: SecureRandom, epochSec: () -> Long, monotonicSec: () -> Long) : PinAuth`; `class TotpCodeAuth(store: AuthStore, epochSec: () -> Long, monotonicSec: () -> Long) : CodeAuth`; `fun newAuthData(random: SecureRandom): AuthData`

**Quy định:** PIN 4 đến 6 chữ số, băm PBKDF2-HMAC-SHA256 với salt 16 byte, 100.000 vòng. Token 32 byte ngẫu nhiên, chỉ lưu SHA-256. TOTP theo RFC 6238: SHA-1, 6 số, 30 giây, chấp nhận lệch 1 bước, secret 20 byte. `enrollmentUri()` là `otpauth://totp/Kids%20TV%20Timer?secret=...&issuer=Kids%20TV%20Timer`. Sai 5 lần liên tiếp thì khoá. PIN và mã cài đặt đếm riêng theo máy: 300 giây, gấp đôi mỗi đợt, tối đa 1 giờ. Mọi máy cộng lại sai 20 lần thì khoá chung 1 giờ, tối đa 24 giờ. Đăng nhập bằng PIN kèm TOTP không chịu giới hạn chung, có giới hạn riêng theo máy. Mã TOTP nhập trên TV: khoá 60 giây. So sánh bằng `MessageDigest.isEqual`.

- [ ] Viết test:
  - Vector RFC 6238 (SHA-1, secret ASCII `12345678901234567890`), lấy 6 số cuối: t=59 là `287082`, t=1111111109 là `081804`, t=2000000000 là `279037`.
  - Cùng một mã nhập lần hai: `REUSED`. Mã của bước cũ hơn bước đã dùng: cũng `REUSED`. Tạo lại `TotpCodeAuth` từ store: vẫn `REUSED`.
  - Máy A bị khoá, máy B vẫn vào được; bị khoá chung thì PIN kèm TOTP vẫn vào được.
  - Sai 5 lần rồi nhập đúng: `LOCKED_OUT`; sau 60 giây (TOTP) hoặc 300 giây (PIN) thì được.
  - `setUp` sai mã: `Wrong`. Đúng mã: trả token dùng được, `setupCode()` thành null. Gọi `setUp` khi đã có PIN: `Wrong`.
  - PIN `123` hoặc `12a4`: `Wrong`, không lưu gì.
  - Dữ liệu trong store không chứa PIN hay token dạng thô.
- [ ] Viết code cho test xanh, commit `feat(core): parent authentication`.

**Xong khi:** test xanh, kể cả ba vector RFC.

### Task 6: Lưu dữ liệu trên TV, chịu được rút điện

**Đợt:** M1 · **Phụ thuộc:** Task 1 · **Nhãn:** app

**Files:** Create `app/.../app/storage/{FileStateStore,FileAuthStore,AtomicJsonFile}.kt`; Test `app/src/test/kotlin/.../storage/AtomicJsonFileTest.kt`

**Produces:** `class FileStateStore(dir: File) : StateStore`, `class FileAuthStore(dir: File) : AuthStore`. File là `state.json` và `auth.json` trong `filesDir`.

**Cách làm:** ghi ra file tạm, `fsync`, rồi đổi tên đè lên file chính; giữ bản trước ở `*.bak`. `allowBackup="false"` để PIN và quỹ không bị khôi phục từ bản sao lưu.

- [ ] Viết test với thư mục tạm:
  - Lưu rồi đọc lại ra dữ liệu giống hệt.
  - `state.json` bị cắt cụt: đọc bản `.bak`. Cả hai hỏng: trả `null`, không ném lỗi.
  - Còn sót file tạm từ lần ghi dở: vẫn đọc bản chính.
  - JSON có thêm trường lạ (từ bản app mới hơn): vẫn đọc được.
- [ ] Viết code cho test xanh, commit `feat(app): crash-safe storage`.

**Xong khi:** test xanh. `auth.json` hỏng cả hai bản thì app trở về bước cài đặt lần đầu; ghi rõ điều này trong KDoc.

### Task 7: Web server và API cho điện thoại

**Đợt:** M1 · **Phụ thuộc:** Task 1 · **Nhãn:** server

**Files:** Create `server/.../server/{Api,Dto,ParentServer}.kt`, `server/src/test/kotlin/.../FakeController.kt`, `ApiTest.kt`

**Produces:** `class ParentServer(controller: TimerController, pin: PinAuth, code: CodeAuth, port: Int = 8080) { fun start(); fun stop() }` và `fun Application.parentApi(controller: TimerController, pin: PinAuth, code: CodeAuth)`

**API** (hợp đồng chung với Task 8):

| Đường dẫn | Cần đăng nhập | Gửi | Trả về |
|---|---|---|---|
| `GET /` và file tĩnh | không | | trang trong `server/src/main/resources/web/` |
| `GET /api/status` | không | | `{"pinSet":true}` |
| `POST /api/setup` | không | `{"code":"123456","pin":"2468"}` | 204 kèm cookie, 401, 429 |
| `POST /api/login` | không | `{"pin":"2468"}`, khi bị khoá thêm `"code":"654321"` từ ứng dụng xác thực | 204 kèm cookie, 401, 429 `{"retryAfterSec":300}` |
| `POST /api/logout-all` | có | `{}` | 204, xoá mọi phiên đăng nhập |
| `GET /api/state` | có | | 200 StateDto |
| `POST /api/command` | có | CommandDto | 200 StateDto, 409 `{"reason":"RECEIVER_NOT_ENOUGH"}` |
| `GET /api/totp` | có | | `{"uri":"otpauth://...","secret":"BASE32"}` |

```json
{"session":"WATCHING","viewers":["CHI"],"approvalRequired":false,"clockBehind":false,
 "kids":[{"id":"CHI","name":"Chị","remainingSec":2700,"limitTodayMin":60,"weekdayMin":60,"weekendMin":90}]}
```

`session` là một trong `CHOOSING, WAITING_APPROVAL, WATCHING, TIME_UP, LOCKED, PARENT_MODE`. CommandDto có dạng `{"type":"ADJUST_TIME","child":"CHI","deltaMin":15}`. Các `type` khác: `APPROVE`, `DENY`, `LOCK_NOW`, `UNLOCK`, `ENTER_PARENT_MODE`, `EXIT_PARENT_MODE`, `TRANSFER_USED` (`from`, `to`, `minutes`), `SET_LIMIT` (`child`, `weekdayMin`, `weekendMin`), `SET_APPROVAL_REQUIRED` (`on`), `RESET_DAY`. Các lệnh chỉ dành cho TV (`Select`, `ChangeViewer`, `ScreenOn`, `ScreenOff`, `ParentActivity`) không có trong API.

**Cookie:** `kt_session`, HttpOnly, SameSite=Strict, Path=/, Max-Age 1 năm. Không đặt Secure vì chạy HTTP. Mọi `POST` có header `Origin` khác `Host` thì trả 403.

- [ ] Viết `ApiTest` bằng `testApplication`: chưa đăng nhập gọi `/api/state` trả 401; đăng nhập rồi thì 200 và khớp JSON; từng `type` tạo đúng `Command` trong `FakeController`; `type` lạ trả 400; `deltaMin` ngoài khoảng -240 đến 240 trả 400; mức ngày ngoài khoảng 0 đến 1440 trả 400; `Origin` lạ trả 403; khoá đăng nhập trả 429.
- [ ] Viết code cho test xanh, commit `feat(server): parent API`.

**Xong khi:** test xanh và `:server` không import `android.*`.

### Task 8: Trang điện thoại cho bố mẹ

**Đợt:** M1 · **Phụ thuộc:** Task 1 (dùng bảng API ở Task 7, không cần chờ code) · **Nhãn:** server

**Files:** Create `server/src/main/resources/web/{index.html,app.js,style.css}`, phông Baloo 2 dạng woff2; `server/src/test/kotlin/.../DevServer.kt` (server giả, giữ dữ liệu trong bộ nhớ, trả đúng bảng API) và Gradle task `:server:runDev`

**Ảnh chuẩn:** `ui/09-dt-pin.png`, `ui/10-dt-dieu-khien.png`, rộng 390. HTML, CSS và JS thuần, không framework, không CDN.

- [ ] Viết `DevServer` với PIN `2468`, mã cài đặt `123456`, dữ liệu như ảnh 10 (đang chờ duyệt).
- [ ] Màn hình cài đặt lần đầu (chưa có mockup, theo kiểu ảnh 09): ô "Mã trên TV", ô "Tạo PIN (4 đến 6 số)", nút "Tạo PIN". Xong thì hiện bước ứng dụng xác thực: nút mở `uri` và chuỗi `secret` để chép tay.
- [ ] Màn hình PIN. Sai thì hiện "PIN chưa đúng". 429 thì hiện "Thử lại sau N phút".
- [ ] Trang điều khiển đủ các khối trong ảnh 10. Hỏi `/api/state` mỗi 2 giây khi trang đang mở, dừng khi trang ẩn. Nút mờ đi trong lúc chờ để không bấm hai lần.
- [ ] Thêm hai chỗ mockup chưa có: link "Mã cho TV" mở lại bước ứng dụng xác thực; khi `clockBehind` thì hiện "Giờ trên TV đang sai" và nút "Làm mới quỹ hôm nay". Lệnh bị từ chối khi giờ TV chưa đồng bộ (trước 2026), nên lúc đó trang cần giải thích thay vì chỉ đưa nút.
- [ ] Câu trạng thái: "TV đang chờ duyệt", "Đang tính giờ cho Chị", "Đang tính giờ cho Chị và Em", "TV đang khoá", "Chế độ bố mẹ, không tính giờ", "Đang chọn người xem", "Hết giờ". Mất kết nối: "Không kết nối được TV". 409 `RECEIVER_NOT_ENOUGH`: "Bé nhận không đủ 15 phút". 409 `NOT_ENOUGH_USED`: "Bé này chưa xem đủ 15 phút".

**Xong khi:** `./gradlew :server:runDev` mở được trên máy tính, bấm hết các nút thấy số đổi đúng; đính kèm ảnh chụp ở bề rộng 390 đặt cạnh ảnh 09 và 10 trong pull request.

### Task 9: Nền giao diện TV: màu, phông, hình vẽ, viền focus

**Đợt:** M1 · **Phụ thuộc:** Task 1 · **Nhãn:** tvui

**Files:** Create `tvui/.../tvui/theme/{Colors,Type,TvTheme}.kt`, `tvui/.../tvui/component/{FocusFrame,StarRow,PillButton,SpaceBackground}.kt`, `tvui/src/main/res/font/baloo2*.ttf` kèm giấy phép OFL, `tvui/src/main/res/drawable/{ic_rabbit,ic_dino,ic_rabbit_sleep,ic_dino_sleep,ic_rocket,ic_home,ic_planet}.xml`; Test `ComponentScreenshotTest.kt`

**Produces:** `@Composable fun TvTheme(content: @Composable () -> Unit)`; `@Composable fun StarRow(lit: Int, total: Int)`; `@Composable fun PillButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier)`; `fun Modifier.focusFrame(focused: Boolean, shape: Shape): Modifier`; `@Composable fun SpaceBackground()`

**Focus khác với đã chọn:** đã chọn thì viền vàng 8 và dấu ✓ (theo mockup). Đang focus thì thêm viền vàng thứ hai cách ra 6 và phóng to 1,05 lần. Phải nhận ra được khi một thẻ vừa chọn vừa focus.

**Kích thước:** mockup là 1280×720, còn Android TV thường là 960×540 dp. Đặt `LocalDensity` trong `TvTheme` để khung luôn rộng 1280 đơn vị, rồi dùng thẳng số đo của mockup.

- [ ] Chuyển SVG trong `ui/source/{Main,TimeUp,Waiting,Warning}.dc.html` thành vector drawable.
- [ ] Viết các composable và `@Preview`.
- [ ] Test Roborazzi: thẻ ở 4 trạng thái (thường, chọn, focus, cả hai), `StarRow(3, 4)`, `StarRow(0, 2)`, hai kiểu nút.

**Xong khi:** ảnh chụp trong test khớp màu và hình của mockup; bốn trạng thái phân biệt được bằng mắt.

### Task 10: Màn hình "Ai đang xem nào?"

> Đã đổi theo issue #43: chỉ chọn một bé, bấm thẻ là vào luôn, không còn nút xác nhận, dấu ✓ và "cả hai cùng xem". Tên hiển thị là Coca (Chị) và Sóc (Em). Các bước bên dưới là bản gốc.

**Đợt:** M1 · **Phụ thuộc:** Task 9 · **Nhãn:** tvui

**Files:** Create `tvui/.../tvui/screen/PickScreen.kt`, `tvui/.../tvui/component/QrCode.kt`; Test `PickScreenTest.kt`

**Produces:** `@Composable fun PickScreen(screen: TvScreen.Pick, onAction: (TvAction) -> Unit)`; `@Composable fun QrCode(content: String, modifier: Modifier = Modifier)`

**Ảnh chuẩn:** `ui/01-tv-ai-dang-xem.png`, `ui/02-tv-ca-hai-cung-xem.png`

- [ ] Viết test Compose điều khiển bằng phím D-pad:
  - Mở lên: focus ở thẻ Chị, chưa chọn ai, nút ghi "Chọn bạn đã nhé" và bấm không có tác dụng.
  - Chọn Chị: "Xem thôi!". Chọn thêm Em: "Hai chị em cùng xem!". Bấm nút thì phát `Start({CHI, EM})`.
  - Chọn Bố mẹ: bỏ chọn hai bé, nút ghi "Nhập mã bố mẹ", bấm thì phát `OpenParentCode`.
  - Đi hết các mục được chỉ bằng D-pad. Phím Back không làm gì.
  - `url == null`: hiện "TV chưa có mạng", không vẽ QR. `notice` khác null thì hiện dưới tiêu đề.
- [ ] Viết code cho test xanh, thêm ảnh chụp Roborazzi 1280×720, commit `feat(tvui): pick screen`.

**Xong khi:** test xanh và mã QR quét được bằng điện thoại từ ảnh chụp.

### Task 11: Màn hình chờ duyệt, hết giờ, bị khoá và dải báo trước

**Đợt:** M1 · **Phụ thuộc:** Task 9 · **Nhãn:** tvui

**Files:** Create `tvui/.../tvui/screen/{WaitingScreen,TimeUpScreen,WarningBanner}.kt`; Test `StatusScreensTest.kt`

**Produces:** `@Composable fun WaitingScreen(screen: TvScreen.Waiting, onAction: (TvAction) -> Unit)`; `@Composable fun TimeUpScreen(screen: TvScreen.TimeUp, onAction: (TvAction) -> Unit)`; `@Composable fun LockedScreen(onAction: (TvAction) -> Unit)`; `@Composable fun WarningBanner(minutes: Int)`

**Ảnh chuẩn:** 03, 05, 06, 07, 08 trong `ui/`

- [ ] Viết test cho phần chữ và nút:
  - Chờ duyệt: "Chị đã sẵn sàng cất cánh." hoặc "Hai chị em đã sẵn sàng cất cánh.". Hai nút phát `OpenParentCode` và `Back`.
  - Hết giờ, `canContinue` rỗng: "Đi ngủ thôi nào!", nút "Đổi người xem" phát `PickAgain`, nút "Bố mẹ mở khoá" phát `OpenParentCode`. Hình thỏ, riêng khi chỉ Em hết giờ thì hình khủng long.
  - Em hết trước: "Em hết giờ rồi" và "Chị vẫn còn giờ. Chọn lại để xem tiếp nhé.". Chị hết trước thì đổi tên và hình ngược lại.
  - Bị khoá: "Bố mẹ tạm khoá TV rồi", chỉ có nút "Bố mẹ mở khoá" (D6).
  - Dải báo: 5 là "Còn 5 phút nữa!", 1 là "Còn 1 phút thôi!". Dải này không nhận focus.
- [ ] Viết code cho test xanh, thêm ảnh chụp Roborazzi, commit `feat(tvui): status screens`.

**Xong khi:** test xanh và ảnh chụp khớp 5 ảnh chuẩn.

### Task 12: Màn hình nhập mã bố mẹ và màn hình cài đặt lần đầu

**Đợt:** M1 · **Phụ thuộc:** Task 9 (`QrCode` lấy từ Task 10; nếu chưa có thì tạm để ô trống) · **Nhãn:** tvui

**Files:** Create `tvui/.../tvui/screen/{ParentCodeScreen,SetupScreen}.kt`; Test `ParentCodeScreenTest.kt`

**Produces:** `@Composable fun ParentCodeScreen(screen: TvScreen.ParentCode, onAction: (TvAction) -> Unit)`; `@Composable fun SetupScreen(screen: TvScreen.Setup)`

**Ảnh chuẩn:** `ui/04-tv-ma-bo-me.png`. Màn hình cài đặt chưa có mockup: tiêu đề "Cài đặt lần đầu", mã 6 số cỡ lớn, mã QR và địa chỉ, câu "Quét mã bằng điện thoại của bố mẹ, rồi nhập 6 số này."

- [ ] Viết test:
  - Nhập bằng D-pad hoặc phím số trên remote. Đủ 6 số thì tự phát `SubmitCode("123456")` một lần.
  - Nút xoá bớt một số, nút C xoá hết. Mở lên thì focus ở phím 1.
  - Lỗi: WRONG "Mã chưa đúng, thử lại nhé", REUSED "Mã này đã dùng rồi, chờ mã mới nhé", LOCKED_OUT "Sai nhiều lần quá, chờ 1 phút nhé". Có lỗi thì các ô trống lại.
  - "Quay lại" và phím Back phát `Back`. Chỉ hiện chấm tròn, không hiện số.
- [ ] Viết code cho test xanh, thêm ảnh chụp Roborazzi, commit `feat(tvui): parent code and setup screens`.

**Xong khi:** test xanh và ảnh chụp khớp ảnh 04.

### Task 13: Lớp phủ trong Accessibility Service, chặn phím và dừng phim

**Đợt:** M1 · **Phụ thuộc:** Task 1; đọc kết quả Task 2 trước khi merge · **Nhãn:** app

**Files:** Create `app/.../app/overlay/{OverlayHost,OverlayLifecycleOwner,KeyPolicy}.kt`, `app/.../app/TimerAccessibilityService.kt`, `app/src/main/res/xml/accessibility_service.xml`; Test `KeyPolicyTest.kt`, `OverlayHostTest.kt` (androidTest)

**Produces:**

```kotlin
class OverlayHost(service: AccessibilityService) {
    fun showBlocking(content: @Composable () -> Unit)   // kín màn hình, nhận focus, giữ màn hình sáng
    fun showBanner(content: @Composable () -> Unit)     // FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE
    fun hideBlocking(); fun hideBanner()
    val isBlocking: Boolean
}
enum class KeyDecision { CONSUME, PASS }
fun decideKey(keyCode: Int, blocking: Boolean): KeyDecision
```

**Cách làm:** `TYPE_ACCESSIBILITY_OVERLAY` với `ComposeView`; phải tự gắn `LifecycleOwner` và `SavedStateRegistryOwner`, thiếu thì Compose crash. Mỗi lần chuyển từ không phủ sang phủ kín: `performGlobalAction(GLOBAL_ACTION_HOME)`, xin audio focus `AUDIOFOCUS_GAIN`, rồi phủ. Gỡ lớp phủ thì trả audio focus. Gọi `showBlocking` khi đang phủ chỉ đổi nội dung, không về Home lần nữa.

- [ ] Test `KeyPolicyTest`: đang phủ thì D-pad, Enter, Back, phím số, âm lượng, nguồn là `PASS`; mọi phím khác (Home, Input, Settings, Assist, phím app, phím không biết) là `CONSUME`. Không phủ thì mọi phím là `PASS`.
- [ ] Test trên máy ảo: phủ kín thì phím không tới activity phía sau, kể cả khi đang giữ phím lúc lớp phủ hiện lên; `showBanner` thì activity phía sau vẫn nhận phím; gọi `showBlocking` hai lần chỉ có một cửa sổ.
- [ ] Viết code cho test xanh, commit `feat(app): blocking overlay`.

**Xong khi:** test xanh. Nếu Task 2 cho thấy phải làm khác (ví dụ về Home không dừng HDMI), cập nhật cách làm theo `docs/tv-sony-findings.md`.

### Task 14: Chặn vào Cài đặt, Google Play và gỡ app

**Đợt:** M1 · **Phụ thuộc:** Task 1, Task 2 (danh sách package) · **Nhãn:** app

**Files:** Create `app/.../app/guard/SettingsGuard.kt`; Test `SettingsGuardTest.kt`

**Produces:** `class SettingsGuard(private val blocked: Set<String>) { fun shouldBlock(packageName: String, parentMode: Boolean): Boolean }` và `val DEFAULT_BLOCKED: Set<String>`

**Danh sách khởi đầu:** `com.android.tv.settings`, `com.android.settings`, `com.android.vending`, `com.google.android.packageinstaller`, `com.android.packageinstaller`; thêm các package của Sony từ Task 2. Google Play bị chặn cả app khi không ở chế độ bố mẹ. Khi bị chặn: về Home và hiện "Phần này của bố mẹ" 3 giây. Task 16 nối phần này vào `onAccessibilityEvent` (`TYPE_WINDOW_STATE_CHANGED`).

- [ ] Viết test: từng package bị chặn khi `parentMode == false`, không bị chặn khi `true`; YouTube và launcher không bao giờ bị chặn; chính app `com.orbytedev.tvtimer` không bị chặn.
- [ ] Viết code cho test xanh, commit `feat(app): settings guard`.

**Xong khi:** test xanh và danh sách có đủ package ghi trong `docs/tv-sony-findings.md`.

### Task 15: Bộ đếm giờ chạy trên TV

**Đợt:** M2 · **Phụ thuộc:** Task 4, Task 6 · **Nhãn:** app

**Files:** Create `app/.../app/runtime/{TimerRuntime,ScreenStateReceiver}.kt`; Test `TimerRuntimeTest.kt`

**Produces:** `class TimerRuntime(store: StateStore, elapsedMs: () -> Long, today: () -> LocalDate, scope: CoroutineScope) : TimerController { fun start(); fun stop() }`

**Cách làm:** phát cả `reduce(...).warnings` và `tick(...).warnings`. `store.load()` ném lỗi thì TV khoá, không ghi đè dữ liệu, chỉ cho vào chế độ bố mẹ, và thử đọc lại mỗi giây. Cả app chỉ tạo một `FileStateStore` và một `FileAuthStore`. Mọi `dispatch` và tick chạy lần lượt qua một `Mutex`. Tick mỗi giây, lấy hiệu `elapsedMs`, giữ phần lẻ dưới 1 giây cho tick sau. Lưu ngay sau mỗi lệnh thành công, và mỗi 15 giây khi đang xem. `ScreenStateReceiver` đăng ký `ACTION_SCREEN_OFF` và `ACTION_SCREEN_ON`, gửi `ScreenOff` và `ScreenOn`.

- [ ] Viết test với đồng hồ ảo:
  - 60 tick, mỗi tick 1016 ms: trừ đúng 60 giây (60,96 giây, phần lẻ giữ lại).
  - Đổi `today` lùi một ngày khi đang xem: số giờ còn lại không tăng.
  - Tắt màn hình 2 tiếng rồi bật: không trừ thêm, phiên là Choosing.
  - Tạo lại runtime từ store sau 14 giây chưa lưu: mất không quá 15 giây.
  - 100 lệnh `AdjustTime(CHI, +15)` và `AdjustTime(CHI, -15)` gửi từ nhiều coroutine cùng lúc: đủ 100 kết quả, quỹ cuối đúng.
  - `store.save` ném lỗi: bộ đếm vẫn chạy, có ghi log.
- [ ] Viết code cho test xanh, commit `feat(app): timer runtime`.

**Xong khi:** test xanh.

### Task 16: Ráp thành app chạy được

**Đợt:** M2 · **Phụ thuộc:** Task 5, 7, 8, 10, 11, 12, 13, 14, 15 · **Nhãn:** app

**Files:** Create `app/.../app/{AppGraph,ScreenMapper,LanAddress}.kt`; Modify `TimerAccessibilityService.kt`, `MainActivity.kt`; Test `ScreenMapperTest.kt`

**Produces:** `fun toScreen(state: TimerState, setupCode: String?, codeEntry: CodeEntry?, url: String?, today: LocalDate): TvScreen?` (null là không phủ gì); `data class CodeEntry(val approve: Boolean, val error: CodeError?)`

**Hành vi:**
- Chưa có PIN: hiện Setup, che hết. Có PIN rồi thì theo `session`; `Watching` và `ParentMode` không phủ.
- Mã đúng khi đang chờ duyệt: gửi `Approve`; từ màn hình khác: gửi `EnterParentMode` (D7).
- Cảnh báo 5 phút và 1 phút: `WarningBanner` trong 10 giây.
- Mỗi phím bấm trong `ParentMode` gửi `ParentActivity`.
- Mở biểu tượng app khi service đang chạy: gửi `ChangeViewer` rồi đóng activity. Service chưa bật: hiện hướng dẫn bật và lệnh adb.
- `LanAddress` theo dõi `ConnectivityManager`, đưa ra `http://<IPv4>:8080` hoặc null.
- Service gọi `SettingsGuard` cho mỗi cửa sổ mới.

- [ ] Viết `ScreenMapperTest`: mỗi `Session` ra đúng `TvScreen`; `setupCode` khác null thì luôn ra Setup; `codeEntry` khác null thì ra ParentCode; `KidCard` của Chị còn 2700 giây là 45 phút, sao 3/4; đổi `url` thì `Pick.url` đổi theo; `url == null` không ảnh hưởng việc đang xem.
- [ ] Nối các phần, chạy trên máy ảo Android TV. Điện thoại giả lập bằng trình duyệt máy tính sau `adb forward tcp:8080 tcp:8080`.
- [ ] Đi hết luồng: cài đặt PIN, chọn Chị, bớt giờ cho tới khi còn dưới 5 phút, thấy dải báo, hết giờ, màn hình khoá, cộng 15 phút từ điện thoại, chọn lại và xem tiếp.
- [ ] Commit `feat(app): wire everything together`.

**Xong khi:** quay được video luồng trên từ máy ảo và đính kèm trong pull request. **Đây là bản đầu tiên cài được lên TV.**

### Task 17: Test tự động cả app trên máy ảo Android TV trong CI

**Đợt:** M3 · **Phụ thuộc:** Task 16 · **Nhãn:** app

**Files:** Create `.github/workflows/tv-emulator.yml`, `app/src/androidTest/kotlin/.../EndToEndTest.kt`

**Cách làm:** `ReactiveCircus/android-emulator-runner@v2`, `target: android-tv`, `api-level: 34`, `arch: x86`, bật KVM theo README của action. Nếu không có image này thì chọn API gần nhất có `android-tv`. Bật service bằng `adb shell settings put secure enabled_accessibility_services`. Test gọi API thật qua HTTP và dùng UiAutomator để đọc màn hình.

- [ ] `EndToEndTest`: cài đặt PIN; chọn Chị rồi thấy màn hình chọn biến mất; `LOCK_NOW` thì thấy "Bố mẹ tạm khoá TV rồi"; bấm Home và mở Cài đặt khi đang khoá vẫn thấy màn hình khoá; `UNLOCK` rồi về màn hình chọn; mở Cài đặt khi đang xem thì bị đưa về Home.
- [ ] Khởi động lại máy ảo: service tự chạy lại và hiện màn hình chọn.
- [ ] Workflow chạy khi có pull request vào `main`, tải ảnh chụp và logcat lên khi fail.

**Xong khi:** workflow xanh hai lần liên tiếp trên cùng một commit.

### Task 18: Cài lên TV Sony và nghiệm thu

**Đợt:** M3 · **Phụ thuộc:** Task 16 · **Nhãn:** needs-tv

**Cần người ngồi trước TV.**

**Files:** Create `docs/cai-dat-tren-tv.md`; Modify `README.md`

- [ ] Viết hướng dẫn: bật gỡ lỗi trên TV, `adb connect`, `adb install -r`, bật service, đặt IP cố định trên router, tạo PIN, thêm mã vào ứng dụng xác thực. Kèm cách gỡ khi bị kẹt: `adb uninstall com.orbytedev.tvtimer`, và cách đặt lại PIN khi quên: `adb shell pm clear com.orbytedev.tvtimer` (mất cả cài đặt).
- [ ] Dùng khoá ký riêng cố định cho bản cài lên TV, để cập nhật không phải gỡ app. Khoá không đưa vào repo.
- [ ] Nghiệm thu, mỗi dòng ghi Đạt hoặc Không:
  - Bật TV thì hiện "Ai đang xem nào?". Ghi số giây từ lúc có hình.
  - Hết giờ khi đang xem YouTube, truyền hình, HDMI: màn hình bị che và tiếng dừng.
  - Khi đang khoá, thử 5 phút với mọi phím trên remote, kể cả giọng nói: không xem được gì.
  - Không vào được Cài đặt, Google Play, màn hình gỡ app khi không ở chế độ bố mẹ.
  - Rút điện khi đang xem rồi cắm lại: số giờ còn lại lệch không quá 15 giây.
  - Cả hai điện thoại của bố mẹ đăng nhập và điều khiển được.
  - Để TV chờ qua đêm: sáng ra quỹ đã làm mới, điện thoại vào được trang.
  - Dùng thật 3 ngày: ghi lại mỗi lần bố mẹ thấy phiền.

**Xong khi:** mọi dòng Đạt, hoặc dòng Không đạt đã có issue riêng.

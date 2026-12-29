package com.orbytedev.tvtimer.app

import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.EmulatorDevice.await
import com.orbytedev.tvtimer.app.EmulatorDevice.shell
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Session
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import java.time.LocalTime

private const val PICK = "Ai đang xem nào?"
private const val LOCKED = "Bố mẹ tạm khoá TV rồi"
private const val BEDTIME = "Đến giờ đi ngủ rồi!"
private const val WAITING = "Chờ bố mẹ một chút nhé!"
private const val SETUP = "Cài đặt lần đầu"

/** Dòng mở đầu một cửa sổ của app trong `dumpsys window windows`. */
private val PACKAGE_WINDOW = Regex("""Window #\d+ Window\{\S+ \S+ com\.orbytedev\.tvtimer\}""")

/** Ảnh chụp lúc test hỏng, để CI lấy về. */
private const val FAILURES = "/sdcard/e2e-failures"

/**
 * Từng luật của app trên bản đã ráp: điện thoại là các lời gọi HTTP, remote là phím bơm vào,
 * còn màn hình TV được đọc bằng chữ đang hiện.
 *
 * Trong CI (`scripts/tv-e2e.sh`) test chạy trên bản vừa cài, nên phần đặt PIN cũng được đi qua.
 */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
    private val graph = AppGraph.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private val phone = Phone()
    private val session get() = graph.runtime.state.value.session

    companion object {
        // Một service cho cả lớp: tắt bật giữa các test thì test sau có thể nói chuyện với web server
        // của service cũ đang tắt dở.
        @JvmStatic
        @AfterClass
        fun turnTheServiceOff() = EmulatorDevice.restoreSettings()
    }

    @get:Rule
    val device = TestRule { base, description ->
        object : Statement() {
            override fun evaluate() {
                try {
                    EmulatorDevice.enableService()
                    base.evaluate()
                } catch (e: Throwable) {
                    shell("mkdir -p $FAILURES")
                    shell("screencap -p $FAILURES/${description.methodName}.png")
                    throw AssertionError("${e.message}\nOn the TV: ${TvScreenReader.texts()}", e)
                }
            }
        }
    }

    /** Mỗi test bắt đầu ở màn hình chọn, đủ giờ, không giờ đi ngủ, không cần duyệt. */
    @Before
    fun aNewDayAtThePickScreen() {
        val setupCode = graph.pin.shownSetupCode.value
        if (setupCode != null) {
            sees(SETUP)
            sees("Mã cài đặt " + setupCode.toList().joinToString(" "))
        }
        phone.signIn(setupCode)
        await("the TV's address") { graph.lan.url.value != null }
        phone.command("ENTER_PARENT_MODE")
        phone.command("SET_BEDTIME", "on" to false)
        phone.command("SET_APPROVAL_REQUIRED", "on" to false)
        // Test trước có thể đã xem hết, mà hết giờ thì bấm thẻ không vào xem được.
        ChildId.entries.forEach { give(it, 30 - minutesLeft(it)) }
        phone.command("EXIT_PARENT_MODE")
        pickScreen()
        assertFalse(TvScreenReader.shows(SETUP))
    }

    @Test
    fun aKidPicksAndThePickScreenGoesAway() {
        pickCoca()
    }

    @Test
    fun theParentLockHoldsUntilThePhoneUnlocks() {
        phone.command("LOCK_NOW")
        sees(LOCKED)

        press(KeyEvent.KEYCODE_HOME)
        sees(LOCKED)
        openSettings()
        sentHome()
        sees(LOCKED)
        assertEquals(Session.Locked, session)

        phone.command("UNLOCK")
        pickScreen()

        // Khoá lúc đang xem thì mở ra là xem tiếp.
        pickCoca()
        phone.command("LOCK_NOW")
        sees(LOCKED)
        phone.command("UNLOCK")
        watching(ChildId.CHI)
        gone(LOCKED)
    }

    @Test
    fun theParentUnlocksWithTheCodeOnTheRemote() {
        phone.command("LOCK_NOW")
        sees(LOCKED)
        focusedOn("Bố mẹ mở khoá")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        sees("Mã của bố mẹ")
        focusedOn("1") // bàn phím số đã nhận phím
        phone.totp().forEach { press(KeyEvent.KEYCODE_0 + (it - '0'), pause = 300) }
        await("parent mode") { session is Session.ParentMode }
        gone(LOCKED)
    }

    @Test
    fun settingsIsSentHomeWhileWatching() {
        pickCoca()

        openSettings()
        await("Settings to be blocked") {
            onMain { TimerAccessibilityService.instance!!.lastBlocked }.orEmpty().contains("settings")
        }
        // Dải "Phần này của bố mẹ" không nhận chạm nên không có trong cây accessibility. Đang xem thì app
        // không phủ gì, nên cửa sổ duy nhất của nó là dải này.
        await("the parents-only notice") { noticeIsUp() }
        sentHome()
        watching(ChildId.CHI)
    }

    @Test
    fun bedtimeLocksTheTvUntilThePhoneUnlocks() {
        // Giờ đi ngủ sớm nhất đặt được là 12:00, nên CI chỉnh múi giờ máy ảo sang buổi chiều.
        val now = LocalTime.now()
        check(now.hour >= 12 || now.hour < 6) { "Set the device's clock to the afternoon, it is $now" }
        pickCoca()

        phone.command("SET_BEDTIME", "on" to true, "bedtimeMin" to 12 * 60)
        sees(BEDTIME)

        phone.command("UNLOCK")
        watching(ChildId.CHI)
        gone(BEDTIME)
        assertTrue(JSONObject(phone.get("/api/state")).getBoolean("bedtimeSkipped"))
    }

    @Test
    fun whenAskingFirstTheParentSaysNoOrYes() {
        phone.command("SET_APPROVAL_REQUIRED", "on" to true)

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        sees(WAITING)
        phone.command("DENY")
        pickScreen()
        sees("Bố mẹ bảo chưa được")

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        sees(WAITING)
        phone.command("APPROVE")
        watching(ChildId.CHI)
        gone(WAITING)
    }

    @Test
    fun timeUpGoesBackToThePickScreenWhenThePhoneGivesTime() {
        pickCoca()

        give(ChildId.CHI, -minutesLeft(ChildId.CHI))
        sees("Coca giỏi lắm")

        give(ChildId.CHI, 15)
        pickScreen()
    }

    @Test
    fun whenOneKidIsOutTheRemoteGoesBackToThePickScreen() {
        pickCoca()
        give(ChildId.CHI, -minutesLeft(ChildId.CHI))
        sees("Coca giỏi lắm")

        focusedOn("Bố mẹ mở khoá")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        focusedOn("Đổi người xem")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        // Coca hết giờ nên focus sang thẻ Sóc: bấm OK là Sóc xem.
        pickScreen(focused = "Sóc")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        watching(ChildId.EM)
    }

    @Test
    fun fiveMinutesLeftIsAnnouncedOverTheVideo() {
        pickCoca()
        assertFalse(noticeIsUp())

        give(ChildId.CHI, 5 - minutesLeft(ChildId.CHI))

        await("the warning") { noticeIsUp() }
        watching(ChildId.CHI)
    }

    @Test
    fun turningTheTvOffAndOnAsksWhoIsWatchingAgain() {
        pickCoca()
        turnTheTvOffAndOn()
        pickScreen()

        // Khoá thì tắt bật vẫn khoá.
        phone.command("LOCK_NOW")
        sees(LOCKED)
        turnTheTvOffAndOn()
        sees(LOCKED)
        assertEquals(Session.Locked, session)
    }

    @Test
    fun thePhonePicksTheViewerAndSeesTheTimeWatched() {
        // Góc màn hình chọn ghi bản app đang chạy, để bố mẹ biết TV đã cập nhật chưa.
        sees("v${graph.versionName}")
        // Trang lấy từ APK: CSS và script nằm luôn trong đó, kèm mã bản để điện thoại biết trang đã cũ.
        val page = phone.get("/")
        assertTrue(Regex("""name="app-version" content="[0-9a-f]{16}"""").containsMatchIn(page))
        assertTrue("<style>" in page && "async function boot()" in page)
        assertTrue(JSONObject(phone.get("/api/update")).getString("current").startsWith("0.1."))

        phone.command("SWITCH_VIEWER", "child" to "EM")
        watching(ChildId.EM)
        gone(PICK)

        await("today's watching in the history") {
            val state = JSONObject(phone.get("/api/state"))
            val history = state.getJSONArray("history")
            val today = history.getJSONObject(history.length() - 1)
            state.getString("session") == "WATCHING" && today.getJSONObject("usedSec").getLong("EM") > 0
        }
    }

    /** Chỉ dùng khi đang xem: lúc đó cửa sổ duy nhất app có thể có là một dải thông báo. */
    private fun noticeIsUp() = PACKAGE_WINDOW.containsMatchIn(shell("dumpsys window windows"))

    private fun turnTheTvOffAndOn() {
        val power = InstrumentationRegistry.getInstrumentation().targetContext
            .getSystemService(PowerManager::class.java)
        press(KeyEvent.KEYCODE_SLEEP)
        await("the screen to go off") { !power.isInteractive }
        await("the app to hear it") { graph.runtime.state.value.screenOff }
        press(KeyEvent.KEYCODE_WAKEUP)
        await("the screen to come on") { power.isInteractive }
        await("the app to hear it") { !graph.runtime.state.value.screenOff }
    }

    private fun give(child: ChildId, minutes: Int) {
        phone.command("ADJUST_TIME", "child" to child.name, "deltaMin" to minutes)
    }

    /** Số phút còn lại như điện thoại thấy, làm tròn lên. */
    private fun minutesLeft(child: ChildId): Int {
        val kids = JSONObject(phone.get("/api/state")).getJSONArray("kids")
        val kid = (0 until kids.length()).map(kids::getJSONObject).single { it.getString("id") == child.name }
        return ((kid.getLong("remainingSec") + 59) / 60).toInt()
    }

    private fun pickScreen(focused: String = "Coca") {
        sees(PICK)
        focusedOn(focused)
    }

    /**
     * Chữ hiện ra trước khi màn hình kịp đặt focus, nhất là trên máy ảo chậm, nên chờ đúng nút được focus
     * rồi mới bấm.
     */
    private fun focusedOn(text: String) {
        await("the overlay to have focus") { onMain { TimerAccessibilityService.instance!!.overlay.blockingHasFocus } }
        await("\"$text\" to be focused") { TvScreenReader.focusedTexts().any { text in it } }
    }

    private fun pickCoca() {
        press(KeyEvent.KEYCODE_DPAD_CENTER) // thẻ Coca đang được focus, xem pickScreen()
        watching(ChildId.CHI)
        gone(PICK)
    }

    private fun watching(child: ChildId) {
        await("$child to be watching") { session == Session.Watching(setOf(child)) }
        await("the screen to be uncovered") { onMain { !TimerAccessibilityService.instance!!.overlay.isBlocking } }
    }

    private fun sees(text: String) = await("\"$text\" on the TV") { TvScreenReader.shows(text) }

    private fun gone(text: String) = await("\"$text\" to leave the TV") { !TvScreenReader.shows(text) }

    private fun openSettings() {
        shell("am start -a android.settings.SETTINGS")
        // Cho Cài đặt kịp mở, kẻo kiểm tra lúc nó còn chưa lên.
        SystemClock.sleep(2000)
    }

    private fun press(code: Int, pause: Long = 700) {
        shell("input keyevent $code")
        // Cũng để qua 500 ms Android bỏ phím sau một lần bấm Home (issue #37).
        SystemClock.sleep(pause)
    }

    /** Cài đặt không còn ở trước mặt. Lúc đang chuyển app thì dumpsys có thể chưa ghi app nào, nên chờ. */
    private fun sentHome() = await("Settings to be sent home") {
        val resumed = shell("dumpsys activity activities").lineSequence().firstOrNull { "mResumedActivity" in it }
        resumed != null && !resumed.contains("settings", ignoreCase = true)
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}

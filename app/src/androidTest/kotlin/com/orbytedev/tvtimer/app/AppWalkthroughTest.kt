package com.orbytedev.tvtimer.app

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.EmulatorDevice.await
import com.orbytedev.tvtimer.app.EmulatorDevice.shell
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.remainingSec
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val VIDEO = "/sdcard/walkthrough.mp4"

/** Đủ lâu để người xem video đọc được màn hình. */
private const val LOOK_MS = 2500L

/**
 * Đi hết luồng trên app đã ráp: remote bấm trên TV, "điện thoại" là các lời gọi HTTP tới web server
 * của app. Quay lại màn hình vào [VIDEO] để CI lấy về.
 */
@RunWith(AndroidJUnit4::class)
class AppWalkthroughTest {
    private val graph = AppGraph.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private var recording: ParcelFileDescriptor? = null
    private val phone = Phone()

    private val session get() = graph.runtime.state.value.session
    private val chiSec get() = graph.runtime.state.value.let { remainingSec(it.settings, it.budget, ChildId.CHI) }

    @Before
    fun setUp() {
        recording = EmulatorDevice.automation.executeShellCommand("screenrecord --bit-rate 3000000 $VIDEO")
        EmulatorDevice.enableService()
    }

    @After
    fun tearDown() {
        shell("pkill -INT screenrecord")
        // Đọc tới hết là screenrecord đã ghi xong file.
        recording?.let { ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() } }
        EmulatorDevice.restoreSettings()
    }

    @Test
    fun aDayWithTheTimer() {
        val setupCode = graph.pin.shownSetupCode.value
        if (setupCode != null) covered()
        phone.signIn(setupCode)
        assertTrue(phone.get("/").contains("<html", ignoreCase = true))
        await("the TV's address") { graph.lan.url.value != null }

        // Đưa về màn hình chọn, Coca còn 30 phút.
        phone.command("ENTER_PARENT_MODE")
        phone.command("EXIT_PARENT_MODE")
        phone.command("SET_APPROVAL_REQUIRED", "on" to false)
        adjustChi(30 - minutesLeft())
        covered()

        pickChi()

        adjustChi(5 - minutesLeft())
        look() // dải "Còn 5 phút nữa!"
        adjustChi(-minutesLeft())
        await("time to be up") { session is Session.TimeUp }
        covered()

        // Bấm Home thì màn hình hết giờ vẫn còn. Phím bơm từ test không đi qua bộ lọc phím của service,
        // nên việc nuốt phím được kiểm ở unit test và trên TV thật.
        press(KeyEvent.KEYCODE_HOME)
        covered()
        assertTrue(session is Session.TimeUp)

        // Cộng giờ từ điện thoại thì màn hình hết giờ tự về màn hình chọn.
        adjustChi(15)
        await("the pick screen") { session == Session.Choosing }
        covered()
        pickChi()

        // Đang xem mà mở Cài đặt thì bị đưa về Home.
        shell("am start -a android.settings.SETTINGS")
        await("Settings to be blocked") {
            onMain { TimerAccessibilityService.instance!!.lastBlocked }.orEmpty().contains("settings")
        }
        look()
        val resumed = resumedActivity()
        assertTrue("no resumed activity found", resumed.isNotEmpty())
        assertFalse(resumed, resumed.contains("settings", ignoreCase = true))

        // Bố mẹ khoá từ điện thoại, rồi mở bằng mã trên TV.
        phone.command("LOCK_NOW")
        covered()
        press(KeyEvent.KEYCODE_DPAD_CENTER) // "Bố mẹ mở khoá"
        look()
        phone.totp().forEach { press(KeyEvent.KEYCODE_0 + (it - '0'), pause = 300) }
        await("parent mode") { session is Session.ParentMode }
        look()

        // Mở biểu tượng app là đổi người xem.
        shell("am start -n com.orbytedev.tvtimer/.app.MainActivity")
        await("the pick screen again") { session == Session.Choosing }
        covered()
        assertEquals(Session.Choosing, session)
    }

    private fun pickChi() {
        press(KeyEvent.KEYCODE_DPAD_CENTER) // thẻ Coca đang được focus
        await("Coca to be watching") { session == Session.Watching(setOf(ChildId.CHI)) }
        look()
    }

    private fun covered() {
        await("the overlay to have focus") { onMain { TimerAccessibilityService.instance!!.overlay.blockingHasFocus } }
        look()
    }

    private fun minutesLeft() = ((chiSec + 59) / 60).toInt()

    private fun adjustChi(minutes: Int) {
        phone.command("ADJUST_TIME", "child" to "CHI", "deltaMin" to minutes)
    }

    private fun press(code: Int, pause: Long = 700) {
        shell("input keyevent $code")
        SystemClock.sleep(pause)
    }

    private fun look() = SystemClock.sleep(LOOK_MS)

    private fun resumedActivity() =
        shell("dumpsys activity activities").lineSequence().firstOrNull { "mResumedActivity" in it }.orEmpty()

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}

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
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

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
    private var cookie: String? = null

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
        phoneSignsIn()
        assertTrue(request("GET", "/").second.contains("<html", ignoreCase = true))
        await("the TV's address") { graph.lan.url.value != null }

        // Đưa về màn hình chọn, Chị còn 30 phút.
        command("ENTER_PARENT_MODE")
        command("EXIT_PARENT_MODE")
        command("SET_APPROVAL_REQUIRED", "on" to false)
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

        adjustChi(15)
        look()
        press(KeyEvent.KEYCODE_DPAD_CENTER) // "Đổi người xem"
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
        command("LOCK_NOW")
        covered()
        press(KeyEvent.KEYCODE_DPAD_CENTER) // "Bố mẹ mở khoá"
        look()
        totp(request("GET", "/api/totp").second).forEach { press(KeyEvent.KEYCODE_0 + (it - '0'), pause = 300) }
        await("parent mode") { session is Session.ParentMode }
        look()

        // Mở biểu tượng app là đổi người xem.
        shell("am start -n com.orbytedev.tvtimer/.app.MainActivity")
        await("the pick screen again") { session == Session.Choosing }
        covered()
        assertEquals(Session.Choosing, session)
    }

    private fun pickChi() {
        press(KeyEvent.KEYCODE_DPAD_CENTER) // thẻ Chị đang được focus
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        await("Chị to be watching") { session == Session.Watching(setOf(ChildId.CHI)) }
        look()
    }

    private fun covered() {
        await("the overlay to have focus") { onMain { TimerAccessibilityService.instance!!.overlay.blockingHasFocus } }
        look()
    }

    private fun minutesLeft() = ((chiSec + 59) / 60).toInt()

    private fun adjustChi(minutes: Int) {
        command("ADJUST_TIME", "child" to "CHI", "deltaMin" to minutes)
    }

    private fun phoneSignsIn() {
        val setupCode = graph.pin.shownSetupCode.value
        await("the web server") { runCatching { request("GET", "/api/status") }.isSuccess }
        if (setupCode != null) {
            covered()
            post("/api/setup", JSONObject().put("code", setupCode).put("pin", "2468"))
        } else {
            post("/api/login", JSONObject().put("pin", "2468"))
        }
        check(cookie != null) { "The phone did not get a session cookie" }
    }

    private fun command(type: String, vararg fields: Pair<String, Any>) {
        val body = JSONObject().put("type", type)
        fields.forEach { (name, value) -> body.put(name, value) }
        post("/api/command", body)
    }

    private fun post(path: String, body: JSONObject) {
        val (status, text) = request("POST", path, body.toString())
        check(status in 200..299) { "$path $body: $status $text" }
    }

    private fun request(method: String, path: String, body: String? = null): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:8080$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            cookie?.let { connection.setRequestProperty("Cookie", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            connection.getHeaderField("Set-Cookie")?.let { cookie = it.substringBefore(';') }
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.use { it.readBytes().decodeToString() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    /** Mã 6 số hiện tại, như ứng dụng xác thực trên điện thoại (RFC 6238). */
    private fun totp(json: String): String {
        val secret = JSONObject(json).getString("secret")
        var buffer = 0
        var bits = 0
        val key = ArrayList<Byte>()
        for (char in secret) {
            buffer = (buffer shl 5) or "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(char)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                key.add((buffer shr bits).toByte())
            }
        }
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key.toByteArray(), "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(System.currentTimeMillis() / 30_000).array())
        val value = ByteBuffer.wrap(hash, hash.last().toInt() and 0x0F, 4).int and Int.MAX_VALUE
        return "%06d".format(value % 1_000_000)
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

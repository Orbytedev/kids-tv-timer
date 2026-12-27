package com.orbytedev.tvtimer.app.overlay

import android.app.UiAutomation
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.KeyRecorderActivity
import com.orbytedev.tvtimer.app.TimerAccessibilityService
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class OverlayHostTest {
    companion object {
        private var previousServices: String? = null
        private var previousEnabled: String? = null

        /** The device may be a real TV with other accessibility services, so put its settings back. */
        @AfterClass
        @JvmStatic
        fun restoreSettings() {
            val automation = InstrumentationRegistry.getInstrumentation()
                .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            fun restore(key: String, value: String?) {
                value ?: return
                // "settings put" rejects an empty value, so an empty setting is deleted like an unset one.
                val unset = value.isEmpty() || value == "null"
                val command = if (unset) "delete secure $key" else "put secure $key $value"
                ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("settings $command"))
                    .use { it.readBytes() }
            }
            restore("enabled_accessibility_services", previousServices)
            restore("accessibility_enabled", previousEnabled)
        }
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    // The default UiAutomation switches every accessibility service off, ours included.
    private val automation: UiAutomation =
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    private lateinit var overlay: OverlayHost

    @Before
    fun setUp() {
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        if (previousServices == null) {
            previousServices = shell("settings get secure enabled_accessibility_services").trim()
            previousEnabled = shell("settings get secure accessibility_enabled").trim()
        }
        val name = "com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService"
        shell("settings put secure enabled_accessibility_services $name")
        shell("settings put secure accessibility_enabled 1")
        await("the accessibility service") { TimerAccessibilityService.instance != null }
        overlay = TimerAccessibilityService.instance!!.overlay
    }

    @After
    fun tearDown() {
        onMain {
            overlay.hideBlocking()
            overlay.hideBanner()
        }
        shell("input keyevent KEYCODE_HOME")
    }

    @Test
    fun keysDoNotReachTheAppBehindTheBlockingOverlay() {
        cover()
        startRecorder()
        SystemClock.sleep(500)
        KeyRecorderActivity.events.clear()

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        press(KeyEvent.KEYCODE_BACK)
        press(KeyEvent.KEYCODE_5)

        assertEquals(emptyList<KeyEvent>(), KeyRecorderActivity.events.toList())
        assertTrue(onMain { overlay.blockingHasFocus })
    }

    @Test
    fun aKeyHeldWhileTheOverlayAppearsDoesNotReachTheAppBehind() {
        startRecorder()
        await("the recorder to have focus") { KeyRecorderActivity.focused }
        KeyRecorderActivity.events.clear()
        val downTime = SystemClock.uptimeMillis()
        inject(downTime, KeyEvent.ACTION_DOWN, repeat = 0)
        await("the key to arrive") { KeyRecorderActivity.events.isNotEmpty() }

        cover()
        KeyRecorderActivity.events.clear()
        inject(downTime, KeyEvent.ACTION_DOWN, repeat = 1)
        inject(downTime, KeyEvent.ACTION_DOWN, repeat = 2)
        inject(downTime, KeyEvent.ACTION_UP, repeat = 0)
        SystemClock.sleep(500)

        // A cancelled release only tells the app to forget the key.
        assertEquals(emptyList<KeyEvent>(), KeyRecorderActivity.events.filterNot { it.isCanceled })
    }

    @Test
    fun theAppStillGetsKeysUnderABanner() {
        startRecorder()
        onMain { overlay.showBanner { } }
        await("the recorder to have focus") { KeyRecorderActivity.focused }
        KeyRecorderActivity.events.clear()

        press(KeyEvent.KEYCODE_DPAD_CENTER)

        await("both halves of the press") { KeyRecorderActivity.events.size == 2 }
    }

    @Test
    fun showingTwiceMakesOneWindow() {
        cover()
        val shown = AtomicBoolean(false)
        onMain { overlay.showBlocking { shown.set(true) } }
        await("the new content") { shown.get() }

        val overlays = automation.windows.count { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
        assertEquals(1, overlays)
    }

    private fun cover() {
        onMain { overlay.showBlocking { } }
        await("the overlay to have focus") { onMain { overlay.blockingHasFocus } }
    }

    private fun startRecorder() {
        // From the shell, because the system delays other app switches for 5s after Home.
        val before = KeyRecorderActivity.resumes
        shell("am start -W -n com.orbytedev.tvtimer/.app.KeyRecorderActivity")
        await("the recorder to start") { KeyRecorderActivity.resumes > before }
    }

    private fun press(code: Int) {
        val downTime = SystemClock.uptimeMillis()
        inject(downTime, KeyEvent.ACTION_DOWN, 0, code)
        inject(downTime, KeyEvent.ACTION_UP, 0, code)
        instrumentation.waitForIdleSync()
    }

    private fun inject(downTime: Long, action: Int, repeat: Int, code: Int = KeyEvent.KEYCODE_DPAD_CENTER) {
        val event = KeyEvent(
            downTime, SystemClock.uptimeMillis(), action, code, repeat, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        assertTrue(automation.injectInputEvent(event, true))
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(100)
        }
    }
}

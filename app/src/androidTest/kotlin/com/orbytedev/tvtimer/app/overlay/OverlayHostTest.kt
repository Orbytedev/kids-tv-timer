package com.orbytedev.tvtimer.app.overlay

import android.app.UiAutomation
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.EmulatorDevice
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

/**
 * For 500ms after a Home press, Android drops a key that is still waiting to be delivered when that
 * time runs out, and injecting it returns false. So wait that long, with room to spare, after Home.
 */
private const val APP_SWITCH_MS = 1000L

@RunWith(AndroidJUnit4::class)
class OverlayHostTest {
    companion object {
        @AfterClass
        @JvmStatic
        fun restoreSettings() = EmulatorDevice.restoreSettings()
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private val automation: UiAutomation = EmulatorDevice.automation

    private lateinit var overlay: OverlayHost

    @Before
    fun setUp() {
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        EmulatorDevice.enableService()
        overlay = TimerAccessibilityService.instance!!.overlay
        EmulatorDevice.uncoverTheApp()
        waitOutTheAppSwitch() // tearDown of the test before pressed Home
        await("the app to uncover the screen") { onMain { !overlay.isBlocking } }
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
    fun aSlowAppStillGetsKeysRightAfterCovering() {
        cover()
        // Busy past Android's app switch deadline, so the second key has to wait in the system.
        Handler(Looper.getMainLooper()).post { SystemClock.sleep(1000) }
        val downTime = SystemClock.uptimeMillis()
        inject(downTime, KeyEvent.ACTION_DOWN, repeat = 0, sync = false)

        inject(downTime, KeyEvent.ACTION_UP, repeat = 0)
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
        waitOutTheAppSwitch() // covering presses Home
    }

    private fun waitOutTheAppSwitch() = SystemClock.sleep(APP_SWITCH_MS)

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

    private fun inject(downTime: Long, action: Int, repeat: Int, code: Int = KeyEvent.KEYCODE_DPAD_CENTER, sync: Boolean = true) {
        val event = KeyEvent(
            downTime, SystemClock.uptimeMillis(), action, code, repeat, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD,
        )
        assertTrue(automation.injectInputEvent(event, sync))
    }

    private fun shell(command: String) = EmulatorDevice.shell(command)

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun await(what: String, condition: () -> Boolean) = EmulatorDevice.await(what, condition)
}

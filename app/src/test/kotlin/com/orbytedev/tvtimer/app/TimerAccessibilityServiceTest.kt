package com.orbytedev.tvtimer.app

import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import com.orbytedev.tvtimer.tvui.TvScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimerAccessibilityServiceTest {
    private val service = Robolectric.buildService(TimerAccessibilityService::class.java).create().get()

    private var refusals = 0

    /** Như hệ thống đã thu quyền vẽ: [refusals] lần thêm cửa sổ tiếp theo bị từ chối. */
    private fun refuseWindows(times: Int) {
        val real = service.getSystemService(WindowManager::class.java)
        refusals = times
        service.windowManagerForTest = object : WindowManager by real {
            override fun addView(view: View, params: ViewGroup.LayoutParams) {
                if (refusals > 0) {
                    refusals--
                    throw WindowManager.BadTokenException("no window")
                }
                real.addView(view, params)
            }
        }
    }

    private fun waitOneSecond() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    @Test
    fun aScreenThatCannotBeCoveredIsTriedAgain() {
        refuseWindows(2)
        service.show(TvScreen.Locked())
        assertFalse(service.overlay.isBlocking)
        waitOneSecond()
        assertFalse(service.overlay.isBlocking)
        waitOneSecond()
        assertTrue(service.overlay.isBlocking)
    }

    @Test
    fun noRetryOnceTheScreenIsNoLongerWanted() {
        refuseWindows(1)
        service.show(TvScreen.Locked())
        service.show(null)
        waitOneSecond()
        assertFalse(service.overlay.isBlocking)
    }

    @Test
    fun noRetryOnceTheServiceIsDestroyed() {
        refuseWindows(1)
        service.show(TvScreen.Locked())
        service.onDestroy()
        waitOneSecond()
        assertFalse(service.overlay.isBlocking)
    }

    @Test
    fun aBannerThatCannotBeAddedIsSkipped() {
        refuseWindows(1)
        service.showBanner(1_000, warning = true) { }
    }

    private fun press(code: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = service.onKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        val up = service.onKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        assertEquals("both halves of a press go the same way", down, up)
        return down
    }

    @Test
    fun keysAreOnlyFilteredWhileTheScreenIsCovered() {
        assertFalse(press(KeyEvent.KEYCODE_HOME))
        service.overlay.showBlocking { }
        assertTrue(press(KeyEvent.KEYCODE_HOME))
        service.overlay.hideBlocking()
        assertFalse(press(KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun destroyingTheServiceRemovesTheOverlay() {
        service.overlay.showBlocking { }
        service.onDestroy()
        assertFalse(service.overlay.isBlocking)
    }
}

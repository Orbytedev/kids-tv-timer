package com.orbytedev.tvtimer.app

import android.os.SystemClock
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimerAccessibilityServiceTest {
    private val service = Robolectric.buildService(TimerAccessibilityService::class.java).create().get()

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

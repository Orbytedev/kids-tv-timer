package com.orbytedev.tvtimer.app.overlay

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyPolicyTest {
    private val allowed = listOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_TV_POWER,
    ) + (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) + (KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9)

    // 189, 191, 196: phím riêng của remote Sony, thấy trong nhật ký thử TV.
    private val others = listOf(
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_SETTINGS,
        KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_MENU,
        KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_UNKNOWN, 189, 191, 196, 9999,
    )

    @Test
    fun blockingPassesOnlyNavigationDigitsVolumeAndPower() {
        for (key in allowed) assertEquals("key $key", KeyDecision.PASS, decideKey(key, blocking = true))
        for (key in others) assertEquals("key $key", KeyDecision.CONSUME, decideKey(key, blocking = true))
    }

    @Test
    fun notBlockingPassesEveryKey() {
        for (key in allowed + others) assertEquals("key $key", KeyDecision.PASS, decideKey(key, blocking = false))
    }

    private fun consumed(key: Int, downTime: Long = 200, since: Long? = 100, focused: Boolean = true) =
        shouldConsume(key, downTime, since, focused)

    @Test
    fun aKeyAlreadyHeldWhenTheOverlayAppearsIsConsumedUntilReleased() {
        assertTrue(consumed(KeyEvent.KEYCODE_DPAD_CENTER, downTime = 50))
        assertFalse(consumed(KeyEvent.KEYCODE_DPAD_CENTER, downTime = 200))
    }

    @Test
    fun navigationKeysAreConsumedUntilTheOverlayHasFocus() {
        assertTrue(consumed(KeyEvent.KEYCODE_DPAD_CENTER, focused = false))
        assertTrue(consumed(KeyEvent.KEYCODE_BACK, focused = false))
    }

    @Test
    fun volumeAndPowerAlwaysPass() {
        assertFalse(consumed(KeyEvent.KEYCODE_VOLUME_UP, downTime = 50, focused = false))
        assertFalse(consumed(KeyEvent.KEYCODE_POWER, downTime = 50, focused = false))
    }

    @Test
    fun nothingIsConsumedWhenNotBlocking() {
        assertFalse(consumed(KeyEvent.KEYCODE_HOME, since = null, focused = false))
    }

    private val gate = KeyGate()

    private fun send(action: Int, since: Long?, focused: Boolean = true, downTime: Long = 200) =
        gate.onKey(action, KeyEvent.KEYCODE_DPAD_CENTER, downTime, since, focused)

    @Test
    fun aPressConsumedOnDownStaysConsumedWhenFocusArrives() {
        assertTrue(send(KeyEvent.ACTION_DOWN, since = 100, focused = false))
        assertTrue(send(KeyEvent.ACTION_DOWN, since = 100))
        assertTrue(send(KeyEvent.ACTION_UP, since = 100))
        assertFalse(send(KeyEvent.ACTION_DOWN, since = 100, downTime = 300))
    }

    @Test
    fun aPressPassedOnDownStaysPassedWhenFocusIsLost() {
        assertFalse(send(KeyEvent.ACTION_DOWN, since = 100))
        assertFalse(send(KeyEvent.ACTION_DOWN, since = 100, focused = false))
        assertFalse(send(KeyEvent.ACTION_UP, since = 100, focused = false))
        assertTrue(send(KeyEvent.ACTION_DOWN, since = 100, focused = false, downTime = 300))
    }

    @Test
    fun aPressThatBeganOnTheOverlayDoesNotReachTheAppAfterItIsGone() {
        assertFalse(send(KeyEvent.ACTION_DOWN, since = 100))
        assertTrue(send(KeyEvent.ACTION_DOWN, since = null))
        assertTrue(send(KeyEvent.ACTION_UP, since = null))
        assertFalse(send(KeyEvent.ACTION_DOWN, since = null, downTime = 300))
    }

    @Test
    fun aPressThatNeverMetTheOverlayIsLeftAlone() {
        assertFalse(send(KeyEvent.ACTION_DOWN, since = null))
        assertFalse(send(KeyEvent.ACTION_UP, since = null))
    }
}

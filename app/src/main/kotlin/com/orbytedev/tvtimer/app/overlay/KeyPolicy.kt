package com.orbytedev.tvtimer.app.overlay

import android.view.KeyEvent

enum class KeyDecision { CONSUME, PASS }

/** Volume and power work even while the screen is covered. */
private val ALWAYS_PASS = setOf(
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_TV_POWER,
)

/** Keys the covering screen itself needs. */
private val SCREEN_KEYS: Set<Int> = setOf(
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_BACK,
) + (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) + (KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9)

/** While covering, everything not listed is consumed, including keys we do not know. */
fun decideKey(keyCode: Int, blocking: Boolean): KeyDecision =
    if (!blocking || keyCode in ALWAYS_PASS || keyCode in SCREEN_KEYS) KeyDecision.PASS else KeyDecision.CONSUME

/**
 * [decideKey] plus the two moments where a passed key could still reach the app behind:
 * a key held since before the screen was covered, and a key pressed before the overlay has focus.
 *
 * @param downTime `KeyEvent.downTime` of the event.
 * @param blockedSince uptime at which the screen was covered, or null if it is not covered.
 */
fun shouldConsume(keyCode: Int, downTime: Long, blockedSince: Long?, overlayFocused: Boolean): Boolean {
    if (blockedSince == null) return false
    if (decideKey(keyCode, blocking = true) == KeyDecision.CONSUME) return true
    if (keyCode in ALWAYS_PASS) return false
    return downTime < blockedSince || !overlayFocused
}

/** Keeps one press, from its DOWN to its UP, on one side of the overlay. */
class KeyGate {
    private class Press(val downTime: Long, val consumed: Boolean)

    private val presses = mutableMapOf<Int, Press>()

    /** Whether to consume this event. Arguments are as for [shouldConsume]. */
    fun onKey(action: Int, keyCode: Int, downTime: Long, blockedSince: Long?, overlayFocused: Boolean): Boolean {
        if (keyCode in ALWAYS_PASS) return false
        val seen = presses[keyCode]?.takeIf { it.downTime == downTime }
        val consume = if (blockedSince != null) {
            seen?.consumed == true || shouldConsume(keyCode, downTime, blockedSince, overlayFocused)
        } else {
            // The overlay saw this press, so the app behind must not get the rest of it.
            seen != null
        }
        if (action == KeyEvent.ACTION_UP) {
            presses.remove(keyCode)
        } else if (blockedSince != null || seen != null) {
            presses[keyCode] = Press(downTime, consume)
        }
        return consume
    }
}

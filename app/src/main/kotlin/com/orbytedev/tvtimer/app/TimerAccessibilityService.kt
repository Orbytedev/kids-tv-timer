package com.orbytedev.tvtimer.app

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.orbytedev.tvtimer.app.overlay.KeyGate
import com.orbytedev.tvtimer.app.overlay.OverlayHost

class TimerAccessibilityService : AccessibilityService() {
    val overlay: OverlayHost by lazy { OverlayHost(this) }

    private val keys = KeyGate()

    override fun onServiceConnected() {
        instance = this
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean =
        keys.onKey(event.action, event.keyCode, event.downTime, overlay.blockedSince, overlay.blockingHasFocus)

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        overlay.hideBlocking()
        overlay.hideBanner()
        super.onDestroy()
    }

    companion object {
        /** The service while the system has it running, for code in the same process. */
        @Volatile
        var instance: TimerAccessibilityService? = null
            private set
    }
}

package com.orbytedev.tvtimer.app.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView

/** The two windows drawn over other apps. Use from the main thread only. */
class OverlayHost(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val audioManager = service.getSystemService(AudioManager::class.java)

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build(),
        )
        .build()

    private var blocking: Window? = null
    private var banner: Window? = null

    val isBlocking: Boolean get() = blocking != null

    /** Uptime at which the screen was covered, or null if it is not. */
    var blockedSince: Long? = null
        private set

    val blockingHasFocus: Boolean get() = blocking?.view?.hasWindowFocus() == true

    /** Covers the whole screen. While already covering, only the content changes. */
    fun showBlocking(content: @Composable () -> Unit) {
        blocking?.let {
            it.content.value = content
            return
        }
        // Covering alone leaves the video's sound playing, so leave the app first.
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        audioManager.requestAudioFocus(focusRequest)
        blockedSince = SystemClock.uptimeMillis()
        blocking = addWindow(content, WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** A notice over the running app that takes neither keys nor touches. */
    fun showBanner(content: @Composable () -> Unit) {
        banner?.let {
            it.content.value = content
            return
        }
        banner = addWindow(
            content,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        )
    }

    fun hideBlocking() {
        val window = blocking ?: return
        blocking = null
        blockedSince = null
        window.remove()
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    fun hideBanner() {
        banner?.remove()
        banner = null
    }

    private fun addWindow(content: @Composable () -> Unit, flags: Int): Window {
        val state = mutableStateOf(content)
        val owner = OverlayLifecycleOwner()
        val view = ComposeView(service)
        owner.attachTo(view)
        view.setContent { state.value() }
        windowManager.addView(
            view,
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ),
        )
        return Window(view, owner, state)
    }

    private inner class Window(
        val view: ComposeView,
        val owner: OverlayLifecycleOwner,
        val content: MutableState<@Composable () -> Unit>,
    ) {
        fun remove() {
            windowManager.removeViewImmediate(view)
            owner.destroy()
        }
    }
}

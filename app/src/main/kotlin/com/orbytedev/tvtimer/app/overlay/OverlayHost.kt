package com.orbytedev.tvtimer.app.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView

/**
 * Apps that stop their sound on a pause key, so they can stay open under the overlay. Anything else,
 * including live TV and HDMI, is left for Home. Add an app only after trying it on the TV.
 */
private val PAUSABLE = setOf("com.google.android.youtube.tv")

private const val PAUSE_CHECK_MS = 1_500L

/** The two windows drawn over other apps. Use from the main thread only. */
class OverlayHost(
    private val service: AccessibilityService,
    private val windowManager: WindowManager = service.getSystemService(WindowManager::class.java),
    private val frontApp: () -> String? = { null },
    private val sendMediaKey: (KeyEvent) -> Unit =
        service.getSystemService(AudioManager::class.java)::dispatchMediaKeyEvent,
    private val isMusicActive: () -> Boolean =
        service.getSystemService(AudioManager::class.java)::isMusicActive,
) {
    private val audioManager = service.getSystemService(AudioManager::class.java)

    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build(),
        )
        // Something started without the remote, such as a cast, takes focus to play under the overlay.
        .setOnAudioFocusChangeListener(
            { change -> if (change == AudioManager.AUDIOFOCUS_LOSS && isBlocking) silence() },
            Handler(Looper.getMainLooper()),
        )
        .build()

    private val handler = Handler(Looper.getMainLooper())
    private val leaveIfStillPlaying = Runnable { if (isMusicActive()) silence() }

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
        val pausable = frontApp() in PAUSABLE
        if (pausable) pause() else silence()
        blocking = try {
            addWindow(content, WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (e: RuntimeException) {
            audioManager.abandonAudioFocusRequest(focusRequest)
            throw e
        }
        // Only once the window exists: keys are filtered from this moment.
        blockedSince = SystemClock.uptimeMillis()
        if (pausable) handler.postDelayed(leaveIfStillPlaying, PAUSE_CHECK_MS)
    }

    /** Keeps the video where it is, so that it can be resumed after unlocking. */
    private fun pause() {
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            sendMediaKey(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
        audioManager.requestAudioFocus(focusRequest)
    }

    /** Covering alone leaves the video's sound playing, so leave the app and take audio focus. */
    private fun silence() {
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        audioManager.requestAudioFocus(focusRequest)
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
        handler.removeCallbacks(leaveIfStillPlaying)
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
        try {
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
        } catch (e: RuntimeException) {
            owner.destroy()
            throw e
        }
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

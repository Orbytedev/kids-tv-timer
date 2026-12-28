package com.orbytedev.tvtimer.app.overlay

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import com.orbytedev.tvtimer.app.TimerAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class OverlayHostRobolectricTest {
    private lateinit var service: TimerAccessibilityService
    private lateinit var host: OverlayHost

    @Before
    fun setUp() {
        service = Robolectric.buildService(TimerAccessibilityService::class.java).create().get()
        host = OverlayHost(service)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun windows(): List<View> =
        Shadow.extract<ShadowWindowManagerImpl>(service.getSystemService(WindowManager::class.java)).views

    private fun params(view: View) = view.layoutParams as WindowManager.LayoutParams

    private val audio get() = shadowOf(service.getSystemService(AudioManager::class.java))
    private val homeCount
        get() = shadowOf(service).globalActionsPerformed.count { it == AccessibilityService.GLOBAL_ACTION_HOME }

    @Test
    fun showBlockingGoesHomeTakesAudioFocusAndCoversTheScreen() {
        var composed = false
        host.showBlocking { composed = true }
        idle()

        assertTrue(host.isBlocking)
        assertTrue(composed)
        assertEquals(1, homeCount)
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, audio.lastAudioFocusRequest.durationHint)
        val p = params(windows().single())
        assertEquals(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, p.type)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.width)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.height)
        assertEquals(0, p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
    }

    // That the new content appears is checked on the emulator: Compose's recomposer is a process-wide
    // singleton that stops working once Robolectric resets the looper between tests.
    @Test
    fun showBlockingAgainKeepsTheSameWindow() {
        host.showBlocking { }
        idle()
        val window = windows().single()
        host.showBlocking { }
        idle()

        assertEquals(listOf(window), windows())
        assertEquals(1, homeCount)
    }

    @Test
    fun hideBlockingRemovesTheWindowAndReturnsAudioFocus() {
        host.showBlocking { }
        idle()
        val request = audio.lastAudioFocusRequest.audioFocusRequest
        host.hideBlocking()
        idle()

        assertFalse(host.isBlocking)
        assertNull(host.blockedSince)
        assertTrue(windows().isEmpty())
        assertEquals(request, audio.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun showingAfterHidingGoesHomeAgain() {
        host.showBlocking { }
        host.hideBlocking()
        host.showBlocking { }
        idle()

        assertEquals(2, homeCount)
        assertEquals(1, windows().size)
    }

    @Test
    fun bannerTakesNoInputAndDoesNotBlock() {
        var composed = false
        host.showBanner { composed = true }
        idle()

        assertTrue(composed)
        assertFalse(host.isBlocking)
        assertEquals(0, homeCount)
        assertNull(audio.lastAudioFocusRequest)
        val flags = params(windows().single()).flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)

        host.hideBanner()
        idle()
        assertTrue(windows().isEmpty())
    }

    @Test
    fun hidingWhatIsNotShownDoesNothing() {
        host.hideBlocking()
        host.hideBanner()
        assertNull(audio.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun blockedSinceKeepsTheFirstShowTime() {
        host.showBlocking { }
        val since = host.blockedSince
        assertNotNull(since)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        host.showBlocking { }
        assertEquals(since, host.blockedSince)
    }

    @Test
    fun anotherAppTakingAudioFocusWhileCoveredIsSentHomeAgain() {
        host.showBlocking { }
        val first = audio.lastAudioFocusRequest
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        first.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)

        assertEquals(2, homeCount)
        assertNotSame(first, audio.lastAudioFocusRequest)
    }

    @Test
    fun audioFocusChangesAfterUncoveringAreIgnored() {
        host.showBlocking { }
        val listener = audio.lastAudioFocusRequest.listener
        host.hideBlocking()
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)

        assertEquals(1, homeCount)
    }

    private val sent = mutableListOf<Pair<Int, Int>>()
    private var playing = false

    private fun hostOver(app: String) = OverlayHost(
        service,
        frontApp = { app },
        sendMediaKey = { sent += it.action to it.keyCode },
        isMusicActive = { playing },
    )

    private fun waitForTheSoundToStop() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    @Test
    fun coveringYouTubePausesItAndStaysInTheApp() {
        hostOver("com.google.android.youtube.tv").showBlocking { }
        waitForTheSoundToStop()

        assertEquals(
            listOf(
                KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.ACTION_UP to KeyEvent.KEYCODE_MEDIA_PAUSE,
            ),
            sent,
        )
        assertEquals(0, homeCount)
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, audio.lastAudioFocusRequest.durationHint)
    }

    @Test
    fun soundThatKeepsPlayingAfterPauseSendsTheAppHome() {
        playing = true
        hostOver("com.google.android.youtube.tv").showBlocking { }
        waitForTheSoundToStop()

        assertEquals(1, homeCount)
    }

    @Test
    fun uncoveringBeforeTheSoundIsCheckedDoesNotGoHome() {
        playing = true
        val youtube = hostOver("com.google.android.youtube.tv")
        youtube.showBlocking { }
        youtube.hideBlocking()
        waitForTheSoundToStop()

        assertEquals(0, homeCount)
    }

    @Test
    fun liveTvIsLeftForHomeWithoutPausing() {
        hostOver("com.sony.dtv.tvx").showBlocking { }
        waitForTheSoundToStop()

        assertEquals(1, homeCount)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aWindowThatCannotBeAddedLeavesTheKeysAndAudioAlone() {
        val real = service.getSystemService(WindowManager::class.java)
        val broken = object : WindowManager by real {
            override fun addView(view: View, params: ViewGroup.LayoutParams) =
                throw WindowManager.BadTokenException("no window")
        }
        val failing = OverlayHost(service, broken)

        assertThrows(WindowManager.BadTokenException::class.java) { failing.showBlocking { } }

        assertNull(failing.blockedSince)
        assertFalse(failing.isBlocking)
        assertNotNull(audio.lastAbandonedAudioFocusRequest)
    }
}

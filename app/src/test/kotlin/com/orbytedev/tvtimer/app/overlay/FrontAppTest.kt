package com.orbytedev.tvtimer.app.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrontAppTest {
    private val front = FrontApp("com.orbytedev.tvtimer")

    @Test
    fun isUnknownUntilAWindowShows() = assertNull(front.packageName)

    @Test
    fun windowsDrawnOverAnAppDoNotReplaceIt() {
        front.onWindow("com.google.android.youtube.tv")
        front.onWindow("com.orbytedev.tvtimer")
        front.onWindow("com.sony.dtv.sonysystemservice")
        front.onWindow("com.android.systemui")

        assertEquals("com.google.android.youtube.tv", front.packageName)
    }

    @Test
    fun theLatestAppWins() {
        front.onWindow("com.google.android.youtube.tv")
        front.onWindow("com.sony.dtv.tvx")

        assertEquals("com.sony.dtv.tvx", front.packageName)
    }
}

package com.orbytedev.tvtimer.app.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsGuardTest {
    private val guard = SettingsGuard(DEFAULT_BLOCKED)

    // Cài đặt, Google Play và trình gỡ app; xem docs/tv-sony-findings.md.
    private val parentOnly = listOf(
        "com.android.tv.settings",
        "com.android.settings",
        "com.android.vending",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
    )

    @Test
    fun `blocks settings, Play and the uninstaller outside parent mode`() {
        for (name in parentOnly) assertTrue(name, guard.shouldBlock(name, parentMode = false))
    }

    @Test
    fun `lets parents into settings, Play and the uninstaller`() {
        for (name in parentOnly) assertFalse(name, guard.shouldBlock(name, parentMode = true))
    }

    @Test
    fun `never blocks YouTube, the launcher, the Sony volume box or this app`() {
        val allowed = listOf(
            "com.google.android.youtube.tv",
            "com.google.android.tvlauncher",
            "com.sony.dtv.sonysystemservice",
            "com.orbytedev.tvtimer",
        )
        for (name in allowed) {
            assertFalse(name, guard.shouldBlock(name, parentMode = false))
            assertFalse(name, guard.shouldBlock(name, parentMode = true))
        }
    }
}

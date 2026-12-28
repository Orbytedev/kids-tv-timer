package com.orbytedev.tvtimer.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** Lệnh trong README để tắt app khi TV bị che và điện thoại không vào được. */
@RunWith(AndroidJUnit4::class)
class TurnOffTest {
    @After
    fun tearDown() = EmulatorDevice.restoreSettings()

    @Test
    fun removingTheServiceFromTheListStopsIt() {
        EmulatorDevice.enableService()

        EmulatorDevice.shell("settings delete secure enabled_accessibility_services")

        EmulatorDevice.await("the service to stop") { TimerAccessibilityService.instance == null }
    }
}

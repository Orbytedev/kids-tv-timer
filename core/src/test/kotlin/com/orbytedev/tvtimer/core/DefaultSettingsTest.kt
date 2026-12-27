package com.orbytedev.tvtimer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DefaultSettingsTest {
    @Test
    fun `chi gets 60 minutes on weekdays and 90 on weekends`() {
        assertEquals(DailyLimit(weekdayMin = 60, weekendMin = 90), defaultSettings().limits[ChildId.CHI])
    }

    @Test
    fun `em gets 30 minutes on weekdays and 45 on weekends`() {
        assertEquals(DailyLimit(weekdayMin = 30, weekendMin = 45), defaultSettings().limits[ChildId.EM])
    }

    @Test
    fun `parent approval is off`() {
        assertFalse(defaultSettings().approvalRequired)
    }
}

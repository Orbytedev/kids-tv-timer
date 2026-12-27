package com.orbytedev.tvtimer.app.runtime

import android.content.Intent
import com.orbytedev.tvtimer.core.Command
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenStateReceiverTest {
    @Test
    fun `tin tắt và bật màn hình thành đúng lệnh`() {
        assertEquals(Command.ScreenOff, commandFor(Intent.ACTION_SCREEN_OFF))
        assertEquals(Command.ScreenOn, commandFor(Intent.ACTION_SCREEN_ON))
        assertNull(commandFor(Intent.ACTION_USER_PRESENT))
        assertNull(commandFor(null))
    }
}

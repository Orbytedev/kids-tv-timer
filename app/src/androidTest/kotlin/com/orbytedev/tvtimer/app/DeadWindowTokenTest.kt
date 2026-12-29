package com.orbytedev.tvtimer.app

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.EmulatorDevice.await
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.tvui.TvScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Hệ thống thu quyền vẽ cửa sổ ngay khi service bị tắt, còn app chỉ biết khi tới lượt onDestroy trên
 * luồng chính. Màn hình khoá được vẽ đúng trong khoảng đó thì không được làm app chết (issue #45).
 */
@RunWith(AndroidJUnit4::class)
class DeadWindowTokenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val graph = AppGraph.get(instrumentation.targetContext)

    @After
    fun tearDown() {
        EmulatorDevice.uncoverTheApp()
        EmulatorDevice.restoreSettings()
    }

    @Test
    fun coveringWhileTheServiceIsBeingTurnedOffDoesNotCrashAndTheNextServiceCovers() {
        EmulatorDevice.enableService()
        EmulatorDevice.uncoverTheApp()
        val service = TimerAccessibilityService.instance!!
        await("the app to uncover the screen") { onMain { !service.overlay.isBlocking } }

        // Giữ luồng chính, để onDestroy phải xếp hàng sau lần vẽ.
        val release = CountDownLatch(1)
        val shown = CountDownLatch(1)
        var covered: Boolean? = null
        Handler(Looper.getMainLooper()).post {
            // Có hạn giờ, để test lỗi giữa chừng cũng không treo luồng chính.
            release.await(10, TimeUnit.SECONDS)
            service.show(TvScreen.Locked())
            covered = service.overlay.isBlocking
            shown.countDown()
        }
        EmulatorDevice.shell("settings delete secure enabled_accessibility_services")
        SystemClock.sleep(2_000)
        release.countDown()
        assertTrue(shown.await(10, TimeUnit.SECONDS))
        // Nếu vẫn phủ được thì hệ thống chưa thu quyền vẽ, và test chưa đi qua nhánh cần kiểm tra.
        assertEquals(false, covered)
        await("the service to stop") { TimerAccessibilityService.instance == null }

        runBlocking { graph.runtime.dispatch(Command.LockNow) }
        EmulatorDevice.enableService()
        await("the new service to cover the screen") {
            onMain { TimerAccessibilityService.instance?.overlay?.blockingHasFocus == true }
        }
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}

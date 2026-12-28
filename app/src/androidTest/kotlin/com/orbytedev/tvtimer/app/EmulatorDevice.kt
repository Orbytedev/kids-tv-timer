package com.orbytedev.tvtimer.app

import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.core.Command
import kotlinx.coroutines.runBlocking

/** Việc chung của các test chạy trên máy: lệnh shell và bật service, xong trả cài đặt về như cũ. */
object EmulatorDevice {
    private const val SERVICE = "com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService"

    private var previous: Pair<String, String>? = null

    // UiAutomation mặc định tắt mọi accessibility service, cả của app.
    val automation: UiAutomation
        get() = InstrumentationRegistry.getInstrumentation()
            .getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)

    fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .use { it.readBytes().decodeToString() }

    fun enableService() {
        if (previous == null) {
            previous = shell("settings get secure enabled_accessibility_services").trim() to
                shell("settings get secure accessibility_enabled").trim()
        }
        shell("settings put secure enabled_accessibility_services $SERVICE")
        shell("settings put secure accessibility_enabled 1")
        await("the accessibility service") { TimerAccessibilityService.instance != null }
    }

    /** The device may be a real TV with other accessibility services, so put its settings back. */
    fun restoreSettings() {
        val (services, enabled) = previous ?: return
        previous = null
        fun restore(key: String, value: String) {
            // "settings put" rejects an empty value, so an empty setting is deleted like an unset one.
            val unset = value.isEmpty() || value == "null"
            shell("settings " + if (unset) "delete secure $key" else "put secure $key $value")
        }
        restore("enabled_accessibility_services", services)
        restore("accessibility_enabled", enabled)
    }

    /**
     * Chế độ bố mẹ: app không phủ gì, nên test tự điều khiển lớp phủ. Cần có PIN trước,
     * vì chưa có PIN thì màn hình cài đặt che hết.
     */
    fun uncoverTheApp() {
        val graph = AppGraph.get(InstrumentationRegistry.getInstrumentation().targetContext)
        graph.pin.shownSetupCode.value?.let { graph.pin.setUp(it, "2468", client = "test") }
        runBlocking { graph.runtime.dispatch(Command.EnterParentMode) }
    }

    fun await(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $what" }
            SystemClock.sleep(100)
        }
    }
}

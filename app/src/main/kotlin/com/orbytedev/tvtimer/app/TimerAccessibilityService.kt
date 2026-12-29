package com.orbytedev.tvtimer.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import com.orbytedev.tvtimer.app.guard.DEFAULT_BLOCKED
import com.orbytedev.tvtimer.app.guard.SettingsGuard
import com.orbytedev.tvtimer.app.overlay.FrontApp
import com.orbytedev.tvtimer.app.overlay.KeyGate
import com.orbytedev.tvtimer.app.overlay.OverlayHost
import com.orbytedev.tvtimer.app.runtime.ScreenStateReceiver
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.screen.ParentOnlyNotice
import com.orbytedev.tvtimer.tvui.screen.WarningBanner
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val WARNING_MS = 10_000L
private const val PARENT_ONLY_MS = 3_000L
private const val REREAD_PIN_MS = 5_000L
private const val COVER_RETRY_MS = 1_000L
private const val TAG = "TimerService"

/** Chạy cả app: đếm giờ, phủ màn hình, chặn phím và mở web server cho điện thoại. */
class TimerAccessibilityService : AccessibilityService() {
    private val frontApp by lazy { FrontApp(packageName) }
    internal var windowManagerForTest: WindowManager? = null
    val overlay: OverlayHost by lazy {
        OverlayHost(
            this,
            windowManager = windowManagerForTest ?: getSystemService(WindowManager::class.java),
            frontApp = { frontApp.packageName },
        )
    }

    private val keys = KeyGate()
    private val guard = SettingsGuard(DEFAULT_BLOCKED)
    private var running: Running? = null

    /** App gần nhất bị chặn, để test trên máy biết chắc việc chặn đã chạy. */
    internal var lastBlocked: String? = null
        private set

    private class Running(
        val graph: AppGraph,
        val presenter: TvPresenter,
        val scope: CoroutineScope,
        val screenState: ScreenStateReceiver,
    )

    private val shownScreen = mutableStateOf<TvScreen?>(null)

    private var banner: Job? = null
    private var warningUp = false

    private val handler = Handler(Looper.getMainLooper())
    private val coverAgain = Runnable { cover() }
    private var refusalLogged = false

    override fun onServiceConnected() {
        instance = this
        if (running != null) return
        val graph = AppGraph.get(this)
        val scope = MainScope()
        val presenter = TvPresenter(
            graph.runtime, graph.code, graph.pin.shownSetupCode, graph.lan.url,
            today = { LocalDate.now() }, scope = scope, io = Dispatchers.IO,
            updatePercent = graph.updater.percentOnTv,
        )
        val screenState = ScreenStateReceiver(graph.runtime, scope, presenter::onScreenOff)
        running = Running(graph, presenter, scope, screenState)

        // Nghe cảnh báo trước khi bộ đếm chạy, kẻo lỡ.
        scope.launch {
            graph.runtime.warnings.collect { minutes ->
                showBanner(WARNING_MS, warning = true) { WarningBanner(minutes) }
            }
        }
        scope.launch {
            graph.runtime.state.map { it.session is Session.Watching }.distinctUntilChanged().collect { watching ->
                if (!watching && warningUp) hideBanner()
            }
        }
        scope.launch { presenter.screen.collect(::show) }
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(REREAD_PIN_MS)
                graph.pin.refresh()
            }
        }

        screenState.register(this)
        graph.runtime.start()
        // Broadcast chỉ báo khi màn hình đổi: service khởi động lúc TV đang chờ thì phải tự hỏi.
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            screenState.onReceive(this, Intent(Intent.ACTION_SCREEN_OFF))
        }
        graph.lan.start()
        graph.startServer()
    }

    internal fun show(screen: TvScreen?) {
        handler.removeCallbacks(coverAgain)
        if (screen == null) {
            overlay.hideBlocking()
            return
        }
        shownScreen.value = screen
        cover()
    }

    /**
     * Hệ thống thu quyền vẽ ngay khi service bị tắt, trước khi app được báo, nên thêm cửa sổ có thể bị
     * từ chối. Còn sống thì thử lại, để màn hình không bị bỏ ngỏ cho tới lần đổi màn hình sau.
     */
    private fun cover() {
        try {
            overlay.showBlocking {
                shownScreen.value?.let { current ->
                    TvScreenContent(current, running?.graph?.versionName) { running?.presenter?.onAction(it) }
                }
            }
            refusalLogged = false
        } catch (e: WindowManager.BadTokenException) {
            // Thử lại mỗi giây, nên chỉ ghi lần đầu.
            if (!refusalLogged) Log.w(TAG, "Không phủ được màn hình, sẽ thử lại", e)
            refusalLogged = true
            handler.postDelayed(coverAgain, COVER_RETRY_MS)
        }
    }

    internal fun showBanner(millis: Long, warning: Boolean, content: @Composable () -> Unit) {
        banner?.cancel()
        warningUp = warning
        try {
            overlay.showBanner { TvTheme(content) }
        } catch (e: WindowManager.BadTokenException) {
            // Dải báo chỉ hiện vài giây, không đáng thử lại.
            Log.w(TAG, "Không hiện được dải báo", e)
            warningUp = false
            return
        }
        banner = running?.scope?.launch {
            delay(millis)
            hideBanner()
        }
    }

    private fun hideBanner() {
        val job = banner
        banner = null
        warningUp = false
        overlay.hideBanner()
        job?.cancel()
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) running?.presenter?.onKeyDown()
        return keys.onKey(
            event.action, event.keyCode, event.downTime, overlay.blockedSince, overlay.blockingHasFocus,
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val packageName = event.packageName?.toString() ?: return
        frontApp.onWindow(packageName)
        val graph = running?.graph ?: return
        val parentMode = graph.runtime.state.value.session is Session.ParentMode
        if (!guard.shouldBlock(packageName, parentMode)) return
        lastBlocked = packageName
        performGlobalAction(GLOBAL_ACTION_HOME)
        // Đang phủ kín thì không cần báo gì thêm.
        if (!overlay.isBlocking) showBanner(PARENT_ONLY_MS, warning = false) { ParentOnlyNotice() }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        running?.let {
            it.scope.cancel()
            unregisterReceiver(it.screenState)
            it.graph.lan.stop()
            it.graph.stopServer()
            it.graph.runtime.stop()
        }
        running = null
        handler.removeCallbacks(coverAgain)
        overlay.hideBlocking()
        overlay.hideBanner()
        super.onDestroy()
    }

    companion object {
        /** The service while the system has it running, for code in the same process. */
        @Volatile
        var instance: TimerAccessibilityService? = null
            private set
    }
}

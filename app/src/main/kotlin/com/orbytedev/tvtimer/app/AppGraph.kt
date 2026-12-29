package com.orbytedev.tvtimer.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.Log
import com.orbytedev.tvtimer.app.runtime.TimerRuntime
import com.orbytedev.tvtimer.app.storage.FileAuthStore
import com.orbytedev.tvtimer.app.storage.FileStateStore
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.auth.DefaultPinAuth
import com.orbytedev.tvtimer.core.auth.TotpCodeAuth
import com.orbytedev.tvtimer.server.ParentServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

private const val RETRY_SERVER_SEC = 5L

/** [PinAuth] cho TV biết lúc nào có PIN: điện thoại đặt PIN qua web server, không qua giao diện TV. */
class ObservedPinAuth(private val delegate: PinAuth) : PinAuth by delegate {
    private val mutableSetupCode = MutableStateFlow<String?>(null)

    /** Mã cài đặt đang cần hiện trên TV, null khi đã có PIN. */
    val shownSetupCode = mutableSetupCode.asStateFlow()

    init {
        refresh()
    }

    /** Đọc lại từ đĩa. Không đọc được thì giữ nguyên, lần sau thử lại. */
    @Synchronized
    fun refresh() {
        try {
            mutableSetupCode.value = delegate.setupCode()
        } catch (e: Exception) {
            Log.e("ObservedPinAuth", "Không đọc được dữ liệu đăng nhập", e)
        }
    }

    override fun setUp(code: String, pin: String, client: String): LoginResult =
        delegate.setUp(code, pin, client).also { refresh() }
}

/**
 * Các phần của app, mỗi tiến trình một bộ: chỉ được có một [FileStateStore] và một [FileAuthStore]
 * ghi cùng file. Service bật và tắt [runtime], [lan] và web server.
 */
class AppGraph private constructor(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val authStore = FileAuthStore(context.filesDir)
    private val monotonicSec = { SystemClock.elapsedRealtime() / 1000 }

    private val epochSec = { System.currentTimeMillis() / 1000 }

    val pin = ObservedPinAuth(DefaultPinAuth(authStore, SecureRandom(), epochSec, monotonicSec))
    val code = TotpCodeAuth(authStore, epochSec, monotonicSec)
    val runtime = TimerRuntime(
        FileStateStore(context.filesDir),
        elapsedMs = SystemClock::elapsedRealtime,
        now = { LocalDateTime.now() },
        scope = scope,
    )
    val lan = LanAddress(context.getSystemService(ConnectivityManager::class.java))

    private val server = ParentServer(runtime, pin, code)

    // Một luồng riêng, để bật rồi tắt liền nhau chạy đúng thứ tự và không mở socket trên luồng chính.
    private val serverThread = Executors.newSingleThreadScheduledExecutor()

    // Hai biến dưới chỉ đụng tới trên serverThread.
    private var serverWanted = false
    private var serverRetry: ScheduledFuture<*>? = null

    fun startServer() {
        serverThread.execute {
            serverWanted = true
            tryStartServer()
        }
    }

    fun stopServer() {
        serverThread.execute {
            serverWanted = false
            serverRetry?.cancel(false)
            server.stop()
        }
    }

    private fun tryStartServer() {
        if (!serverWanted) return
        // Chỉ giữ một chuỗi thử lại.
        serverRetry?.cancel(false)
        try {
            server.start()
        } catch (e: Exception) {
            Log.e("AppGraph", "Không mở được web server, sẽ thử lại", e)
            serverRetry = serverThread.schedule(::tryStartServer, RETRY_SERVER_SEC, TimeUnit.SECONDS)
        }
    }

    companion object {
        // Giữ applicationContext, sống bằng tiến trình.
        @SuppressLint("StaticFieldLeak")
        private var instance: AppGraph? = null

        @Synchronized
        fun get(context: Context): AppGraph =
            instance ?: AppGraph(context.applicationContext).also { instance = it }
    }
}

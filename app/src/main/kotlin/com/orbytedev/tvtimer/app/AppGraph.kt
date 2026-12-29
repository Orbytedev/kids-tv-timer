package com.orbytedev.tvtimer.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import com.orbytedev.tvtimer.app.runtime.TimerRuntime
import com.orbytedev.tvtimer.app.storage.FileAuthStore
import com.orbytedev.tvtimer.app.storage.FileStateStore
import com.orbytedev.tvtimer.app.update.GitHubReleases
import com.orbytedev.tvtimer.app.update.PackageApkInstaller
import com.orbytedev.tvtimer.app.update.UpdateRuntime
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.auth.DefaultPinAuth
import com.orbytedev.tvtimer.core.auth.TotpCodeAuth
import com.orbytedev.tvtimer.server.LocalName
import com.orbytedev.tvtimer.server.ParentServer
import com.orbytedev.tvtimer.server.TV_HOSTNAME
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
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
    val updater = context.packageManager.getPackageInfo(context.packageName, 0).let { info ->
        @Suppress("DEPRECATION")
        val code = info.versionCode
        UpdateRuntime(
            code, info.versionName.orEmpty(), GitHubReleases(), PackageApkInstaller(context), runtime,
            apk = File(context.cacheDir, "update.apk"), scope = scope, elapsedMs = SystemClock::elapsedRealtime,
        )
    }
    val lan = LanAddress(context.getSystemService(ConnectivityManager::class.java))

    private val localName = LocalName { message, error -> Log.w("LocalName", message, error) }

    // Trên Wi-Fi, không giữ khoá này thì TV bỏ qua các gói multicast, tức là không nghe được câu hỏi tên.
    private val multicastLock = context.getSystemService(WifiManager::class.java)
        ?.createMulticastLock("tv-local-name")
        ?.apply { setReferenceCounted(false) }

    /** Địa chỉ theo tên, null khi TV chưa giữ được tên. */
    val nameUrl: StateFlow<String?> = localName.held
        .map { held -> "http://$TV_HOSTNAME:$PORT".takeIf { held } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val server = ParentServer(runtime, pin, code, PORT, updater) {
        TV_HOSTNAME.takeIf { localName.held.value }
    }

    init {
        // lan.stop() trả url về null, nên tên cũng được bỏ theo.
        scope.launch {
            lan.url.collect { url ->
                val address = url?.let { InetAddress.getByName(URI(it).host) as? Inet4Address }
                if (address != null) multicastLock?.acquire() else multicastLock?.release()
                localName.publish(address)
            }
        }
    }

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
        private const val PORT = 8080

        // Giữ applicationContext, sống bằng tiến trình.
        @SuppressLint("StaticFieldLeak")
        private var instance: AppGraph? = null

        @Synchronized
        fun get(context: Context): AppGraph =
            instance ?: AppGraph(context.applicationContext).also { instance = it }
    }
}

package com.orbytedev.tvtimer.app.update

import android.util.Log
import com.orbytedev.tvtimer.core.AppUpdater
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerController
import com.orbytedev.tvtimer.core.UpdateError
import com.orbytedev.tvtimer.core.UpdatePhase
import com.orbytedev.tvtimer.core.UpdateStatus
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val CHECK_EVERY_MS = 10 * 60_000L
private const val RETRY_CHECK_MS = 60_000L

/** Hộp thoại cài không được trả lời sau chừng này thì thôi: bấm Home ở đó không báo gì về. */
private const val CONFIRM_TIMEOUT_MS = 2 * 60_000L

/** Đủ để đọc lời dặn trên TV trước khi hộp thoại cài che nó đi. */
private const val NOTICE_MS = 6_000L

data class Release(val versionCode: Int, val versionName: String)

/** Where new versions come from. Both calls block and throw when the network fails. */
interface ReleaseSource {
    fun latest(): Release
    /** [onPercent] được gọi mỗi khi phần đã tải tăng thêm một phần trăm, nếu biết trước cỡ file. */
    fun download(release: Release, into: File, onPercent: (Int) -> Unit)
}

interface ApkInstaller {
    /** Hands [apk] to the system, which asks on the TV. A refusal comes back through [UpdateRuntime.onInstallFailed]. */
    fun install(apk: File)

    /** Drops what is waiting for an answer and closes its dialog. */
    fun cancel()
}

/**
 * Tải bản mới và giao cho hệ thống cài. Hộp thoại cài của Android bị chặn ngoài chế độ bố mẹ, nên tải
 * xong thì TV chuyển sang chế độ bố mẹ. Chế độ bố mẹ đó chỉ dành cho lần cài: cài không được, tải lỗi
 * hay quá [CONFIRM_TIMEOUT_MS] không ai bấm thì tắt đi.
 *
 * TV đang khoá thì không cài: chế độ bố mẹ xoá khoá đã lưu, và app khởi động lại sau khi cài sẽ mở khoá.
 */
class UpdateRuntime(
    private val currentCode: Int,
    currentName: String,
    private val source: ReleaseSource,
    private val installer: ApkInstaller,
    private val controller: TimerController,
    private val apk: File,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val elapsedMs: () -> Long,
    private val log: (String, Throwable) -> Unit = { message, error -> Log.w("UpdateRuntime", message, error) },
    private val noticeMs: Long = NOTICE_MS,
    /** Ngừng (true) hay tính tiếp (false) giờ xem, quanh lúc màn cập nhật che TV. */
    private val holdCounting: suspend (Boolean) -> Unit = {},
) : AppUpdater {
    private val mutableStatus = MutableStateFlow(UpdateStatus(currentName))
    override val status = mutableStatus.asStateFlow()

    private val mutablePercentOnTv = MutableStateFlow<Int?>(null)

    /** Phần trăm cho màn "Đang cập nhật" trên TV, 100 là đã tải xong; null thì không hiện màn đó. */
    val percentOnTv = mutablePercentOnTv.asStateFlow()

    private var checking: Job? = null
    private var installing: Job? = null
    private var waiting: Job? = null
    private var nextCheckMs = Long.MIN_VALUE

    /** Chế độ bố mẹ đang bật là do lần cài này. */
    @Volatile
    private var ownsParentMode = false

    @Synchronized
    override fun refresh() {
        val phase = mutableStatus.value.phase
        if (phase != UpdatePhase.IDLE && phase != UpdatePhase.FAILED) return
        if (elapsedMs() < nextCheckMs) return
        nextCheckMs = elapsedMs() + CHECK_EVERY_MS
        mutableStatus.update { it.copy(phase = UpdatePhase.CHECKING, error = null) }
        checking = scope.launch(io) {
            val answer = runCatching { source.latest() }
            synchronized(this@UpdateRuntime) {
                // Lần cài đã chen vào thì câu trả lời này bỏ đi.
                if (!isActive) return@launch
                answer.onSuccess { found(it, UpdatePhase.IDLE) }.onFailure {
                    log("Không hỏi được bản mới", it)
                    nextCheckMs = elapsedMs() + RETRY_CHECK_MS
                    fail(UpdateError.NETWORK)
                }
            }
        }
    }

    @Synchronized
    override fun install() {
        if (installing?.isActive == true) return
        checking?.cancel()
        waiting?.cancel()
        mutableStatus.update { it.copy(phase = UpdatePhase.DOWNLOADING, error = null) }
        installing = scope.launch(io) {
            try {
                downloadAndInstall()
            } finally {
                leaveUpdateScreen()
            }
        }
    }

    private suspend fun downloadAndInstall() {
        // Lần bấm trước có thể còn đang giữ chế độ bố mẹ, mà không còn ai canh: tắt đi, tải xong lại bật.
        endParentMode()
        try {
            val release = source.latest()
            if (release.versionCode <= currentCode) {
                found(release, UpdatePhase.IDLE)
                return endParentMode()
            }
            found(release, UpdatePhase.DOWNLOADING)
            if (controller.state.value.session == Session.Locked) return fail(UpdateError.LOCKED)
            holdCounting(true)
            mutablePercentOnTv.value = 0
            // 100 chỉ đặt khi file đã ghi xong.
            source.download(release, apk) { mutablePercentOnTv.value = it.coerceAtMost(99) }
        } catch (e: Exception) {
            log("Không tải được bản mới", e)
            fail(UpdateError.NETWORK)
            return endParentMode()
        }
        mutablePercentOnTv.value = 100
        delay(noticeMs)
        // Có thể vừa bị khoá trong lúc tải.
        val session = controller.state.value.session
        if (session == Session.Locked) return fail(UpdateError.LOCKED)
        if (session !is Session.ParentMode) {
            ownsParentMode = controller.dispatch(Command.EnterParentMode) == CommandResult.Ok
        }
        // Đặt trước khi giao file, để một lời từ chối tới ngay không bị đè.
        mutableStatus.update { it.copy(phase = UpdatePhase.CONFIRM_ON_TV) }
        waiting = scope.launch(io) { awaitAnswer() }
        // Bỏ màn che trước khi hộp thoại cài hiện ra. Đã vào chế độ bố mẹ, nên không lộ màn chọn bé.
        leaveUpdateScreen()
        try {
            installer.install(apk)
        } catch (e: Exception) {
            log("Không giao được file cho hệ thống", e)
            onInstallFailed()
        }
    }

    private suspend fun leaveUpdateScreen() {
        if (mutablePercentOnTv.value == null) return
        mutablePercentOnTv.value = null
        holdCounting(false)
    }

    /** Cài xong thì tiến trình bị giết, nên còn chạy tới đây là chưa cài. */
    private suspend fun awaitAnswer() {
        val endedElsewhere = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            if (ownsParentMode) controller.state.first { it.session !is Session.ParentMode } else awaitCancellation()
        } != null
        val ours = ownsParentMode
        // Đổi trạng thái trước, để lời báo huỷ của phiên bị bỏ không được tính là lỗi nữa.
        if (endedElsewhere) {
            mutableStatus.update { it.copy(phase = UpdatePhase.IDLE) }
        } else {
            fail(UpdateError.INSTALL)
        }
        if (ours) installer.cancel()
        endParentMode()
    }

    @Synchronized
    fun onInstallFailed() {
        if (mutableStatus.value.phase != UpdatePhase.CONFIRM_ON_TV) return
        waiting?.cancel()
        fail(UpdateError.INSTALL)
        scope.launch(io) { endParentMode() }
    }

    private suspend fun endParentMode() {
        if (!ownsParentMode) return
        ownsParentMode = false
        if (controller.state.value.session is Session.ParentMode) controller.dispatch(Command.ExitParentMode)
    }

    private fun found(release: Release, phase: UpdatePhase) = mutableStatus.update {
        it.copy(
            latestVersion = release.versionName.takeIf { release.versionCode > currentCode },
            phase = phase,
            error = null,
        )
    }

    private fun fail(error: UpdateError) = mutableStatus.update { it.copy(phase = UpdatePhase.FAILED, error = error) }
}

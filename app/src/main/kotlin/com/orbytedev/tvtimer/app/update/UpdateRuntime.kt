package com.orbytedev.tvtimer.app.update

import android.util.Log
import com.orbytedev.tvtimer.core.AppUpdater
import com.orbytedev.tvtimer.core.Command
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val CHECK_EVERY_MS = 10 * 60_000L
private const val RETRY_CHECK_MS = 60_000L

data class Release(val versionCode: Int, val versionName: String)

/** Where new versions come from. Both calls block and throw when the network fails. */
interface ReleaseSource {
    fun latest(): Release
    fun download(release: Release, into: File)
}

interface ApkInstaller {
    /** Hands [apk] to the system, which asks on the TV. A refusal comes back through [UpdateRuntime.onInstallFailed]. */
    fun install(apk: File)
}

/**
 * Tải bản mới và giao cho hệ thống cài. Hộp thoại cài của Android bị chặn ngoài chế độ bố mẹ, nên tải
 * xong thì TV chuyển sang chế độ bố mẹ; cài không được thì trả TV về như cũ.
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
) : AppUpdater {
    private val mutableStatus = MutableStateFlow(UpdateStatus(currentName))
    override val status = mutableStatus.asStateFlow()

    private var checking: Job? = null
    private var installing: Job? = null
    private var nextCheckMs = Long.MIN_VALUE

    /** Chế độ bố mẹ đang bật là do lần cài này. */
    @Volatile
    private var enteredParentMode = false

    @Synchronized
    override fun refresh() {
        val phase = mutableStatus.value.phase
        if (phase != UpdatePhase.IDLE && phase != UpdatePhase.FAILED) return
        if (elapsedMs() < nextCheckMs) return
        nextCheckMs = elapsedMs() + CHECK_EVERY_MS
        mutableStatus.update { it.copy(phase = UpdatePhase.CHECKING, error = null) }
        checking = scope.launch(io) {
            try {
                found(source.latest(), UpdatePhase.IDLE)
            } catch (e: Exception) {
                log("Không hỏi được bản mới", e)
                nextCheckMs = elapsedMs() + RETRY_CHECK_MS
                fail(UpdateError.NETWORK)
            }
        }
    }

    @Synchronized
    override fun install() {
        if (installing?.isActive == true) return
        // Câu trả lời của lần hỏi đang chạy không được đè lên lần cài.
        checking?.cancel()
        mutableStatus.update { it.copy(phase = UpdatePhase.DOWNLOADING, error = null) }
        installing = scope.launch(io) {
            try {
                val release = source.latest()
                if (release.versionCode <= currentCode) return@launch found(release, UpdatePhase.IDLE)
                found(release, UpdatePhase.DOWNLOADING)
                source.download(release, apk)
            } catch (e: Exception) {
                log("Không tải được bản mới", e)
                return@launch fail(UpdateError.NETWORK)
            }
            if (controller.state.value.session !is Session.ParentMode) {
                controller.dispatch(Command.EnterParentMode)
                enteredParentMode = true
            }
            // Đặt trước khi giao file, để một lời từ chối tới ngay không bị đè.
            mutableStatus.update { it.copy(phase = UpdatePhase.CONFIRM_ON_TV) }
            try {
                installer.install(apk)
            } catch (e: Exception) {
                log("Không giao được file cho hệ thống", e)
                onInstallFailed()
            }
        }
    }

    fun onInstallFailed() {
        fail(UpdateError.INSTALL)
        if (!enteredParentMode) return
        enteredParentMode = false
        scope.launch(io) { controller.dispatch(Command.ExitParentMode) }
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

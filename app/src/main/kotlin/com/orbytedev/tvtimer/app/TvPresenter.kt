package com.orbytedev.tvtimer.app

import android.util.Log
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CodeResult
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerController
import com.orbytedev.tvtimer.tvui.CodeError
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.reflect.KClass

/**
 * Nối giao diện với bộ đếm: cho biết đang phủ màn hình nào và đổi thao tác của remote thành lệnh.
 * Chỉ giữ một thứ riêng là việc bố mẹ đang nhập mã. [onAction] và [onKeyDown] gọi trên luồng chính.
 *
 * @param io nơi kiểm tra mã, vì việc đó đọc và ghi file.
 */
class TvPresenter(
    private val controller: TimerController,
    private val code: CodeAuth,
    setupCode: StateFlow<String?>,
    url: StateFlow<String?>,
    today: () -> LocalDate,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    updatePercent: StateFlow<Int?> = MutableStateFlow(null),
) {
    /** [session]: loại phiên lúc mở màn hình nhập mã; phiên đổi loại (điện thoại vừa bấm) thì đóng lại. */
    private class Entry(val session: KClass<out Session>, val value: CodeEntry)

    private val entry = MutableStateFlow<Entry?>(null)

    val screen: Flow<TvScreen?> = combine(controller.state, setupCode, entry, url, updatePercent) {
            state, setup, open, at, percent ->
        // Màn cập nhật che bàn phím số: bỏ dở luôn, kẻo tải lỗi thì nó hiện lại.
        val current = open?.takeIf { it.session == state.session::class && percent == null }
        if (open != null && current == null) entry.compareAndSet(open, null)
        toScreen(state, setup, current?.value, at, today(), percent)
    }.distinctUntilChanged()

    fun onAction(action: TvAction) {
        val session = controller.state.value.session
        when (action) {
            is TvAction.Start -> send(Command.Select(action.viewers))
            TvAction.PickAgain -> send(Command.ChangeViewer)
            TvAction.OpenParentCode ->
                entry.value = Entry(session::class, CodeEntry(approve = session is Session.WaitingApproval, null))
            TvAction.Back ->
                if (entry.value != null) {
                    entry.value = null
                } else if (session is Session.WaitingApproval) {
                    send(Command.ChangeViewer)
                }
            is TvAction.SubmitCode -> submit(action.code)
        }
    }

    /** Tắt TV là bỏ dở việc nhập mã: bật lại phải thấy màn hình của phiên, không phải bàn phím số. */
    fun onScreenOff() {
        entry.value = null
    }

    /** Mỗi phím bấm: bố mẹ còn đang dùng TV thì chế độ bố mẹ chưa tự thoát. */
    fun onKeyDown() {
        if (controller.state.value.session is Session.ParentMode) send(Command.ParentActivity)
    }

    private fun send(command: Command) {
        scope.launch { controller.dispatch(command) }
    }

    private fun submit(digits: String) {
        val open = entry.value ?: return
        scope.launch {
            val result = withContext(io) {
                try {
                    code.verify(digits)
                } catch (e: Exception) {
                    Log.e("TvPresenter", "Không kiểm tra được mã", e)
                    CodeResult.WRONG
                }
            }
            // Bấm Quay lại trong lúc đang kiểm tra là đã thôi.
            if (entry.value !== open) return@launch
            val error = when (result) {
                CodeResult.OK -> {
                    controller.dispatch(if (open.value.approve) Command.Approve else Command.EnterParentMode)
                    entry.compareAndSet(open, null)
                    return@launch
                }
                CodeResult.WRONG -> CodeError.WRONG
                CodeResult.REUSED -> CodeError.REUSED
                CodeResult.LOCKED_OUT -> CodeError.LOCKED_OUT
            }
            entry.compareAndSet(open, Entry(open.session, open.value.copy(error = error)))
        }
    }
}

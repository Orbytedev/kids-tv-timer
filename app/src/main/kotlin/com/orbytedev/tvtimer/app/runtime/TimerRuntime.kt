package com.orbytedev.tvtimer.app.runtime

import android.util.Log
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.RejectReason
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.StateStore
import com.orbytedev.tvtimer.core.TimerController
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.reduce
import com.orbytedev.tvtimer.core.restore
import com.orbytedev.tvtimer.core.tick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime

private const val TICK_MS = 1000L
private const val SAVE_EVERY_SEC = 15L

/** Một lần tính giờ xem nhiều nhất chừng này giây. */
private const val MAX_CHARGE_SEC = 60L

/**
 * Giữ [TimerState] đang chạy. Lệnh và nhịp đồng hồ đi lần lượt qua một khoá, nên hai điện thoại bấm
 * cùng lúc không mất lệnh nào.
 *
 * Khi [StateStore.load] ném lỗi (không đọc được file, khác với chưa có file) thì TV bị khoá, không ghi
 * gì xuống đĩa, và thử đọc lại ở mỗi nhịp và mỗi lệnh. Trong lúc đó bố mẹ vẫn vào được chế độ bố mẹ,
 * còn lệnh mở khoá, chọn người xem hay sửa giờ bị từ chối.
 *
 * [elapsedMs] là đồng hồ đơn điệu (`SystemClock.elapsedRealtime`). Việc lưu chạy ngay trên luồng gọi.
 */
class TimerRuntime(
    private val store: StateStore,
    private val elapsedMs: () -> Long,
    private val now: () -> LocalDateTime,
    private val scope: CoroutineScope,
    private val log: (String, Throwable) -> Unit = { message, error -> Log.e("TimerRuntime", message, error) },
) : TimerController {
    private val mutex = Mutex()
    private var ticking: Job? = null

    /** Đã [stop] và chưa [start] lại: thời gian trôi qua lúc này không tính cho ai. */
    @Volatile
    private var stopped = false
    /** Màn cập nhật đang che, xem [holdCounting]. */
    private var held = false
    private var lastMs = elapsedMs()
    private var remainderMs = 0L

    /** Có thay đổi chưa xuống đĩa, và đã bao nhiêu giây kể từ lúc đó. */
    private var dirty = false
    private var dirtySec = 0L

    /** Nội dung đang nằm trên đĩa, để không ghi lại y hệt (ví dụ mỗi phím bấm trong chế độ bố mẹ). */
    private var onDisk: PersistedState? = null

    private var loaded = false
    private var loadFailureLogged = false
    private val mutableState = MutableStateFlow(restore(null, now().toLocalDate()).copy(session = Session.Locked))
    private val mutableWarnings =
        MutableSharedFlow<Int>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val state = mutableState.asStateFlow()
    override val warnings = mutableWarnings.asSharedFlow()

    init {
        load()
    }

    /** Bắt đầu đếm mỗi giây. Gọi lại khi đang đếm thì không làm gì. */
    @Synchronized
    fun start() {
        if (ticking?.isActive == true) return
        ticking = scope.launch {
            mutex.withLock {
                // Cùng khoá với stop(), để một stop() chen vào giữa không bị ghi đè.
                synchronized(this@TimerRuntime) {
                    restartClock()
                    if (isActive) stopped = false
                }
            }
            while (isActive) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    /**
     * Ngừng đếm và lưu phần chưa lưu. Nếu đúng lúc đó có nhịp hay lệnh đang chạy thì bỏ qua lần lưu này,
     * mất tối đa 15 giây đã tính, như khi rút điện.
     */
    @Synchronized
    fun stop() {
        ticking?.cancel()
        ticking = null
        if (mutex.tryLock()) {
            try {
                advance()
                if (dirty) save()
            } finally {
                mutex.unlock()
            }
        }
        stopped = true
    }

    /** [hold] true khi app tự che TV (đang tải bản mới): không ai xem được, nên không trừ giờ của bé. */
    suspend fun holdCounting(hold: Boolean) = mutex.withLock {
        // Phần đã trôi qua tính theo trạng thái cũ.
        advance()
        held = hold
    }

    override suspend fun dispatch(command: Command): CommandResult = mutex.withLock {
        load()
        // Thời gian trước ScreenOn là lúc màn hình tắt, không tính. Nếu lỡ mất ScreenOff mà một nhịp
        // chạy trước ScreenOn thì nhịp đó tính tối đa MAX_CHARGE_SEC.
        if (command == Command.ScreenOn) restartClock() else advance()
        if (!loaded && !command.allowedWithoutData()) {
            return@withLock CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW)
        }
        val time = now()
        val reduction = reduce(mutableState.value, command, time.toLocalDate(), time.toLocalTime())
        if (reduction.result == CommandResult.Ok) {
            publish(reduction.state, reduction.warnings)
            save()
        }
        reduction.result
    }

    internal suspend fun tick() = mutex.withLock {
        load()
        advance()
    }

    /** Tính số giây tròn đã trôi qua; phần lẻ để dành cho lần sau. */
    private fun advance() {
        if (stopped) restartClock()
        val now = elapsedMs()
        val totalMs = remainderMs + (now - lastMs)
        lastMs = now
        remainderMs = totalMs % TICK_MS
        val before = mutableState.value
        val elapsed = totalMs / TICK_MS
        // Nhịp chạy mỗi giây, nên khoảng dài hơn hẳn khi đang xem là TV đã ngủ mà lỡ mất ScreenOff.
        // Chỉ chặn lúc đang xem: chế độ bố mẹ vẫn phải tự thoát sau đúng 30 phút.
        val watching = before.session is Session.Watching
        val seconds = when {
            watching && held -> 0
            watching -> elapsed.coerceAtMost(MAX_CHARGE_SEC)
            else -> elapsed
        }
        val time = now()
        val result = tick(before, seconds, time.toLocalDate(), time.toLocalTime())
        publish(result.state, result.warnings)

        val after = mutableState.value
        if (after.budget != before.budget) dirty = true
        if (!dirty) return
        dirtySec += seconds
        val newDay = after.budget.day != before.budget.day
        val stoppedWatching = before.session is Session.Watching && after.session !is Session.Watching
        if (newDay || stoppedWatching || dirtySec >= SAVE_EVERY_SEC) save()
    }

    private fun restartClock() {
        lastMs = elapsedMs()
        remainderMs = 0
    }

    private fun publish(next: TimerState, warnings: List<Int>) {
        val startsWatching = next.session is Session.Watching && mutableState.value.session !is Session.Watching
        // Phần lẻ trước khi bắt đầu xem không tính cho người xem.
        if (startsWatching) remainderMs = 0
        // Chưa đọc được dữ liệu thì ngoài chế độ bố mẹ, TV luôn khoá.
        mutableState.value =
            if (loaded || next.session is Session.ParentMode) next else next.copy(session = Session.Locked)
        warnings.forEach { mutableWarnings.tryEmit(it) }
    }

    private fun load() {
        if (loaded) return
        val saved = try {
            store.load()
        } catch (e: Exception) {
            if (!loadFailureLogged) log("Không đọc được dữ liệu đã lưu, khoá TV", e)
            loadFailureLogged = true
            return
        }
        loaded = true
        onDisk = saved
        val time = now()
        val restored = restore(saved, time.toLocalDate(), time.toLocalTime())
        val session = mutableState.value.session
        val next = if (session is Session.ParentMode) restored.copy(session = session) else restored
        // Có thể đã nhận ScreenOff trước khi đọc được dữ liệu.
        mutableState.value = next.copy(screenOff = mutableState.value.screenOff)
    }

    private fun save() {
        if (!loaded) return
        val current = mutableState.value
        val persisted =
            PersistedState(
                current.settings,
                current.budget,
                locked = current.session == Session.Locked,
                history = current.history,
                bedtimeSkipped = current.bedtimeSkipped,
            )
        dirtySec = 0
        dirty = try {
            if (persisted != onDisk) store.save(persisted)
            onDisk = persisted
            false
        } catch (e: Exception) {
            // Bản chính có thể đã ghi xong, nên không còn biết trên đĩa đang là gì.
            onDisk = null
            log("Không lưu được, sẽ thử lại", e)
            true
        }
    }

    /**
     * Lệnh chỉ đổi màn hình và không mở đường cho bé xem. Không có LockNow: khoá này không lưu được,
     * đọc lại dữ liệu cũ là mất, nên không được báo là đã khoá.
     */
    private fun Command.allowedWithoutData() = when (this) {
        Command.EnterParentMode, Command.ExitParentMode, Command.ParentActivity, Command.ChangeViewer,
        Command.ScreenOff, Command.ScreenOn,
        -> true
        else -> false
    }
}

package com.orbytedev.tvtimer.app.storage

import com.orbytedev.tvtimer.core.DayUsage
import com.orbytedev.tvtimer.core.HISTORY_DAYS
import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.StateStore
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Lưu cài đặt, quỹ giờ và trạng thái khoá ở `state.json` trong [dir] (`filesDir`).
 *
 * `state.json` được ghi vài giây một lần khi đang xem, nên chỉ giữ [HISTORY_DAYS] ngày lịch sử gần nhất.
 * Ngày cũ hơn nằm ở `history.json`, mỗi ngày chỉ ghi một lần. File này được ghi trước: mất điện giữa hai
 * lần ghi thì một ngày nằm ở cả hai nơi và được đọc một lần, chứ không mất.
 */
class FileStateStore(dir: File) : StateStore {
    private val file = AtomicJsonFile(dir, "state.json", PersistedState.serializer())
    private val archive = AtomicJsonFile(dir, "history.json", ListSerializer(DayUsage.serializer()))

    /** Nội dung đang nằm trong `history.json`. */
    private var archived: List<DayUsage> = emptyList()

    override fun load(): PersistedState? {
        val state = file.read() ?: return null
        archived = archive.read().orEmpty()
        val recent = state.history.mapTo(HashSet()) { it.day }
        val history = archived.filterNot { it.day in recent } + state.history
        return state.copy(history = history.sortedBy { it.day })
    }

    override fun save(state: PersistedState) {
        val older = state.history.dropLast(HISTORY_DAYS)
        // Danh sách rỗng không ghi đè: không có lúc nào cần xoá lịch sử.
        if (older.isNotEmpty() && older != archived) {
            archive.write(older)
            archived = older
        }
        file.write(state.copy(history = state.history.takeLast(HISTORY_DAYS)))
    }
}

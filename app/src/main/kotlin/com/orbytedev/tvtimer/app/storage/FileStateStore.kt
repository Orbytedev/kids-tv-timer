package com.orbytedev.tvtimer.app.storage

import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.StateStore
import java.io.File

/** Lưu cài đặt, quỹ giờ và trạng thái khoá ở `state.json` trong [dir] (`filesDir`). */
class FileStateStore(dir: File) : StateStore {
    private val file = AtomicJsonFile(dir, "state.json", PersistedState.serializer())

    override fun load(): PersistedState? = file.read()

    override fun save(state: PersistedState) = file.write(state)
}

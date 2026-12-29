package com.orbytedev.tvtimer.tvui.screen

import com.orbytedev.tvtimer.core.ChildId

/** Tên gọi trên màn hình, theo mockup. */
internal val ChildId.displayName: String
    get() = when (this) {
        ChildId.CHI -> "Coca"
        ChildId.EM -> "Sóc"
    }

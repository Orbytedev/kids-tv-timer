package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager

/**
 * Cho nút gắn [requester] được focus ngay khi màn hình hiện ra, để bấm OK là dùng được.
 * Phải gọi SAU nút đó: nếu focus đến trước khi nút kịp nghe, viền vàng không hiện.
 */
@Composable
internal fun InitialFocus(requester: FocusRequester) {
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        // Cửa sổ mới có thể còn ở chế độ cảm ứng, khi đó nút không nhận focus.
        inputMode.requestInputMode(InputMode.Keyboard)
        requester.requestFocus()
    }
}

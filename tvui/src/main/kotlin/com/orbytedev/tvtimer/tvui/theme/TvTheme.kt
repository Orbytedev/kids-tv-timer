package com.orbytedev.tvtimer.tvui.theme

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private const val DESIGN_WIDTH = 1280f

/**
 * Làm cho khung luôn rộng 1280 đơn vị như mockup, bất kể TV có mật độ điểm ảnh nào:
 * bên trong, 1.dp = 1 px của mockup. Cỡ chữ không đổi theo cài đặt phóng chữ của hệ thống
 * để bố cục không vỡ.
 */
@Composable
fun TvTheme(content: @Composable () -> Unit) {
    BoxWithConstraints {
        val density = Density(density = constraints.maxWidth / DESIGN_WIDTH, fontScale = 1f)
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

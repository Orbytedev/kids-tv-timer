package com.orbytedev.tvtimer.tvui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val STAR = 40f
private const val GAP = 6f
private const val HEIGHT = 44f

// Ngôi sao 5 cánh trong ô 40×44, tâm (20, 22). Tự vẽ thay vì dùng chữ "★" vì Baloo 2
// không có ký tự này và phông thay thế khác nhau giữa các TV.
private fun starPath() = Path().apply {
    for (i in 0 until 10) {
        val radius = if (i % 2 == 0) STAR / 2 else STAR / 2 * 0.42f
        val angle = -PI / 2 + i * PI / 5
        val x = STAR / 2 + radius * cos(angle).toFloat()
        val y = HEIGHT / 2 + radius * sin(angle).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** [total] ngôi sao, [lit] ngôi đầu sáng. Tự thu nhỏ khi chỗ chứa hẹp hơn hàng sao. */
@Composable
fun StarRow(
    lit: Int,
    total: Int,
    modifier: Modifier = Modifier,
    unlitColor: Color = TvColors.StarOff,
) {
    val width = if (total > 0) total * STAR + (total - 1) * GAP else 0f
    Canvas(
        modifier
            .size(width.dp, HEIGHT.dp)
            .semantics { contentDescription = "Còn $lit ngôi sao trên $total" },
    ) {
        if (total <= 0) return@Canvas
        // size.width đã bị chỗ chứa giới hạn, nên đơn vị vẽ tính ngược từ nó.
        val unit = size.width / width
        val path = starPath()
        translate(top = (size.height - HEIGHT * unit) / 2) {
            scale(unit, pivot = Offset.Zero) {
                repeat(total) { i ->
                    translate(left = i * (STAR + GAP)) {
                        drawPath(path, if (i < lit) TvColors.Yellow else unlitColor)
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF2A2866)
@Composable
private fun StarRowPreview() = StarRow(3, 4)

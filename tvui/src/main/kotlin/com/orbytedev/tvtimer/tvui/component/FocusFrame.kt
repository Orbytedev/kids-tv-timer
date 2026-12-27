package com.orbytedev.tvtimer.tvui.component

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors

private val RingWidth = 8.dp
private val RingGap = 6.dp

/**
 * Dấu hiệu focus của remote: phóng 1,05 lần và thêm một viền vàng cách mép 6 đơn vị.
 * Viền nằm ngoài phần tử nên vẫn thấy được khi phần tử đã có viền vàng "đã chọn".
 */
fun Modifier.focusFrame(focused: Boolean, shape: Shape): Modifier =
    if (!focused) this
    else scale(1.05f).drawWithContent {
        val width = RingWidth.toPx()
        // Đường giữa của nét viền nằm cách mép ngoài phần tử gap + width/2.
        val out = RingGap.toPx() + width / 2
        val grown = Size(size.width + 2 * out, size.height + 2 * out)
        // Viền đồng tâm với phần tử: bán kính góc tăng đúng bằng khoảng nở ra.
        val ring = Path().apply {
            when (val outline = shape.createOutline(size, layoutDirection, this@drawWithContent)) {
                is Outline.Rounded -> {
                    val radius = outline.roundRect.topLeftCornerRadius.x + out
                    addRoundRect(RoundRect(0f, 0f, grown.width, grown.height, CornerRadius(radius, radius)))
                }
                else -> addOutline(shape.createOutline(grown, layoutDirection, this@drawWithContent))
            }
        }
        translate(-out, -out) { drawPath(ring, TvColors.Yellow, style = Stroke(width)) }
        // Vẽ nội dung sau viền, để phần chìa ra ngoài (dấu ✓) không bị viền đè lên.
        drawContent()
    }

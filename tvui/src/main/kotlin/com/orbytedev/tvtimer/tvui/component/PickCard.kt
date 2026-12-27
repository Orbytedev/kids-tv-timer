package com.orbytedev.tvtimer.tvui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val CardShape = RoundedCornerShape(40.dp)

/**
 * Thẻ chọn được ("Chị", "Em", "Bố mẹ"). Đã chọn: nền sáng hơn, viền vàng 8 và dấu ✓ ở góc.
 * Đang focus: thêm [focusFrame] bên ngoài. [content] nằm trong vùng đã chừa viền và lề 22.
 */
@Composable
fun PickCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // Không dùng collectIsFocusedAsState: nó bỏ lỡ focus được đặt ngay khi màn hình mở.
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .focusFrame(focused, CardShape)
            .toggleable(
                value = selected,
                interactionSource = interaction,
                indication = null,
                onValueChange = { onClick() },
            ),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier
                .background(if (selected) TvColors.CardSelected else TvColors.Card, CardShape)
                .border(8.dp, if (selected) TvColors.Yellow else TvColors.CardBorder, CardShape)
                .padding(30.dp),
            contentAlignment = Alignment.TopCenter,
            content = content,
        )
        if (selected) {
            // Box ngoài truyền cỡ tối thiểu xuống, nên dấu ✓ cần một lớp riêng (to bằng thẻ) để giữ cỡ 64.
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopEnd) {
                Box(
                    Modifier
                        .offset(18.dp, (-18).dp)
                        .size(64.dp)
                        .background(TvColors.Yellow, CircleShape)
                        .clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    // Dấu ✓ tự vẽ: Baloo 2 không có ký tự này.
                    Canvas(Modifier.fillMaxSize()) {
                        val check = Path().apply {
                            moveTo(19.dp.toPx(), 33.dp.toPx())
                            lineTo(28.dp.toPx(), 42.dp.toPx())
                            lineTo(46.dp.toPx(), 23.dp.toPx())
                        }
                        drawPath(check, TvColors.Background, style = Stroke(6.dp.toPx()))
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun PickCardPreview() = TvTheme {
    Row(Modifier.background(TvColors.Background).padding(40.dp)) {
        PickCard(selected = true, onClick = {}, Modifier.size(330.dp)) { StarRow(3, 4) }
        PickCard(selected = false, onClick = {}, Modifier.padding(start = 40.dp).size(330.dp)) { StarRow(1, 2) }
    }
}

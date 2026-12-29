package com.orbytedev.tvtimer.tvui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val CardShape = RoundedCornerShape(40.dp)

/**
 * Thẻ bấm được ("Coca", "Sóc", "Bố mẹ"). Đang focus: thêm [focusFrame] bên ngoài.
 * [content] nằm trong vùng đã chừa viền và lề 22.
 */
@Composable
fun PickCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = TvColors.Card,
    borderColor: Color = TvColors.CardBorder,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // Không dùng collectIsFocusedAsState: nó bỏ lỡ focus được đặt ngay khi màn hình mở.
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .focusFrame(focused, CardShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier
                .background(color, CardShape)
                .border(8.dp, borderColor, CardShape)
                .padding(30.dp),
            contentAlignment = Alignment.TopCenter,
            content = content,
        )
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun PickCardPreview() = TvTheme {
    Row(Modifier.background(TvColors.Background).padding(40.dp)) {
        PickCard(onClick = {}, Modifier.size(330.dp)) { StarRow(3, 4) }
        PickCard(onClick = {}, Modifier.padding(start = 40.dp).size(330.dp)) { StarRow(1, 2) }
    }
}

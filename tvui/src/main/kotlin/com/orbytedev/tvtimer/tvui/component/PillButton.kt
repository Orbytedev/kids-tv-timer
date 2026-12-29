package com.orbytedev.tvtimer.tvui.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

/**
 * Nút bo tròn của mockup: [primary] là nền vàng chữ tối, còn lại chỉ có viền.
 * Mặc định cao 84, đổi bằng [minHeight]; [icon] đứng trước chữ. Khi tắt ([enabled] = false) nút có màu xám
 * như "Chọn bạn đã nhé", vẫn nhận focus để remote không bị mất chỗ.
 */
@Composable
fun PillButton(
    text: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textSize: Int = 34,
    minHeight: Dp = 84.dp,
    @DrawableRes icon: Int? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    // Không dùng collectIsFocusedAsState: nó bỏ lỡ focus được đặt ngay khi màn hình mở.
    var focused by remember { mutableStateOf(false) }
    val look = when {
        !enabled -> Modifier.background(TvColors.CardBorder, CircleShape)
        primary -> Modifier.background(TvColors.Yellow, CircleShape)
        else -> Modifier.border(6.dp, TvColors.ButtonBorder, CircleShape)
    }
    Box(
        modifier
            .defaultMinSize(minHeight = minHeight)
            .onFocusChanged { focused = it.isFocused }
            .focusFrame(focused, CircleShape)
            .then(look)
            // Không dùng clickable(enabled = false): nó gỡ luôn khả năng nhận focus.
            .semantics { if (!enabled) disabled() }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = { if (enabled) onClick() },
            )
            // Trong mockup viền 6 đơn vị chiếm chỗ, nên nút chỉ có viền chừa thêm 6 mỗi bên.
            .padding(horizontal = if (enabled && !primary) 50.dp else 44.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Image(painterResource(icon), contentDescription = null)
            TvText(
                text,
                size = textSize,
                weight = if (primary) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (primary && enabled) TvColors.Background else TvColors.Text,
            )
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun PillButtonPreview() = TvTheme {
    Column(Modifier.background(TvColors.Background).padding(40.dp)) {
        PillButton("Xem thôi!", primary = true, onClick = {})
        PillButton("Bố mẹ mở khoá", primary = false, onClick = {}, Modifier.padding(top = 32.dp))
    }
}

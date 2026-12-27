package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.component.PillButton
import com.orbytedev.tvtimer.tvui.component.focusFrame
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import com.orbytedev.tvtimer.tvui.theme.tvTextStyle

/** "Chờ bố mẹ một chút nhé!" (ảnh 03). Dùng trong [TvTheme]. */
@Composable
fun WaitingScreen(screen: TvScreen.Waiting, onAction: (TvAction) -> Unit) {
    val codeButton = remember { FocusRequester() }
    val who = screen.viewers.singleOrNull()?.displayName ?: "Hai chị em"
    // Tên lửa bay lên xuống 16 đơn vị, mỗi vòng 3 giây.
    val float by rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = -16f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
    )
    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                // Giữ phím chỉ tính một lần. Nhả phím cũng phải nuốt, kẻo lọt ra ngoài.
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    onAction(TvAction.Back)
                }
                true
            }
            .background(TvColors.Background)
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Image(
            painterResource(R.drawable.ic_rocket),
            contentDescription = null,
            modifier = Modifier.size(260.dp).graphicsLayer { translationY = float.dp.toPx() },
        )
        TvText("Chờ bố mẹ một chút nhé!", 60)
        TvText("$who đã sẵn sàng cất cánh.", 32, weight = FontWeight.Medium, color = TvColors.TextSecondary)
        PillButton(
            "Nhập mã bố mẹ đọc cho",
            primary = false,
            onClick = { onAction(TvAction.OpenParentCode) },
            Modifier.padding(top = 30.dp).height(80.dp).focusRequester(codeButton),
            textSize = 32,
        )
        BackLink(onClick = { onAction(TvAction.Back) })
    }
    InitialFocus(codeButton)
}

@Composable
private fun BackLink(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .height(44.dp)
            .focusFrame(focused, CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            "Quay lại",
            style = tvTextStyle(26, FontWeight.Bold).copy(textDecoration = TextDecoration.Underline),
        )
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun WaitingScreenPreview() = TvTheme { WaitingScreen(TvScreen.Waiting(setOf(ChildId.CHI)), {}) }

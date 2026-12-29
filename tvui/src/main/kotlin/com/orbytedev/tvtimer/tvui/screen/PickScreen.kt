package com.orbytedev.tvtimer.tvui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.tvui.KidCard
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.component.PickCard
import com.orbytedev.tvtimer.tvui.component.QrCode
import com.orbytedev.tvtimer.tvui.component.SpaceBackground
import com.orbytedev.tvtimer.tvui.component.StarRow
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val CardHeight = 420.dp

/**
 * "Ai đang xem nào?": bấm thẻ một bé là bé đó xem luôn, bấm "Bố mẹ" là sang nhập mã.
 * Việc đã chọn báo ra ngoài qua [onAction]. Dùng trong [TvTheme].
 */
@Composable
fun PickScreen(screen: TvScreen.Pick, onAction: (TvAction) -> Unit, version: String? = null) {
    val firstCard = remember { FocusRequester() }
    // Focus bắt đầu ở bé còn giờ, để bấm OK ngay không rơi vào màn hình hết giờ.
    val startAt = screen.kids.indexOfFirst { it.minutesLeft > 0 }.coerceAtLeast(0)
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(Unit) {
        // Ở chế độ chạm (máy ảo dùng chuột) thì không mục nào nhận focus được.
        inputMode.requestInputMode(InputMode.Keyboard)
        if (screen.kids.isNotEmpty()) firstCard.requestFocus()
    }

    // Back không được thoát khỏi màn hình này, cũng không được dời focus.
    // Mất focus thì phím Back không tới được onPreviewKeyEvent mà tới Activity, nên chặn cả ở đó.
    // Lớp phủ trong Service không có dispatcher này, và BackHandler sẽ lỗi nếu thiếu nó.
    if (LocalOnBackPressedDispatcherOwner.current != null) BackHandler {}
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { it.key == Key.Back }) {
        SpaceBackground()
        // Có dòng báo thì dồn lên trên, và chừa chỗ cho viền focus của thẻ dưới dòng đó.
        val hasNotice = screen.notice != null
        Column(
            Modifier.fillMaxWidth().padding(top = if (hasNotice) 30.dp else 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TvText("Ai đang xem nào?", 60)
            screen.notice?.let {
                TvText(it, 26, Modifier.padding(top = 8.dp), FontWeight.Bold, TvColors.Yellow)
            }
            Row(
                Modifier.padding(top = if (hasNotice) 30.dp else 36.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                screen.kids.forEachIndexed { index, kid ->
                    val focus = if (index == startAt) Modifier.focusRequester(firstCard) else Modifier
                    KidPickCard(kid, focus) { onAction(TvAction.Start(setOf(kid.id))) }
                }
                ParentPickCard { onAction(TvAction.OpenParentCode) }
            }
        }
        version?.let {
            TvText(
                "v$it",
                16,
                Modifier.align(Alignment.BottomStart).padding(start = 36.dp, bottom = 24.dp),
                FontWeight.Medium,
                TvColors.TextSecondary.copy(alpha = 0.6f),
            )
        }
        PhoneAddress(screen.url, Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 24.dp))
    }
}

@Composable
private fun KidPickCard(kid: KidCard, modifier: Modifier, onClick: () -> Unit) {
    val color = when (kid.id) {
        ChildId.CHI -> TvColors.Coca
        ChildId.EM -> TvColors.Soc
    }
    // Viền cùng tông, sáng hơn một chút để thẻ tách khỏi nền.
    PickCard(onClick, modifier.size(330.dp, CardHeight), color, lerp(color, Color.White, 0.2f)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val avatar = when (kid.id) {
                ChildId.CHI -> R.drawable.ic_rabbit
                ChildId.EM -> R.drawable.ic_dino
            }
            Image(painterResource(avatar), contentDescription = null, Modifier.size(190.dp))
            Spacer(Modifier.height(8.dp))
            TvText(kid.name, 44)
            Spacer(Modifier.height(8.dp))
            // Sao đã dùng tô tối hơn, vì StarOff chìm vào nền màu của bé.
            StarRow(kid.litStars, kid.totalStars, unlitColor = TvColors.Background)
            Spacer(Modifier.height(16.dp))
            TvText("Còn ${kid.minutesLeft} phút", 28, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ParentPickCard(onClick: () -> Unit) {
    PickCard(onClick, Modifier.size(220.dp, CardHeight)) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(painterResource(R.drawable.ic_home), contentDescription = null, Modifier.size(120.dp))
            Spacer(Modifier.height(18.dp))
            TvText("Bố mẹ", 34)
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** Góc dưới phải: địa chỉ và mã QR để điện thoại của bố mẹ mở trang điều khiển. */
@Composable
private fun PhoneAddress(url: String?, modifier: Modifier) {
    Row(
        modifier.height(92.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (url == null) {
            TvText("TV chưa có mạng", 20, weight = FontWeight.Medium, color = TvColors.TextSecondary)
        } else {
            TvText(
                "Bố mẹ quét mã\n${displayAddress(url)}",
                20,
                weight = FontWeight.Medium,
                color = TvColors.TextSecondary,
                textAlign = TextAlign.End,
            )
            QrCode(url, Modifier.size(92.dp))
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun PickScreenPreview() = TvTheme {
    PickScreen(
        TvScreen.Pick(
            listOf(KidCard(ChildId.CHI, "Coca", 45, 3, 4), KidCard(ChildId.EM, "Sóc", 15, 1, 2)),
            url = "http://192.168.1.20:8080",
        ),
        onAction = {},
        version = "0.1.141",
    )
}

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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.orbytedev.tvtimer.tvui.component.PillButton
import com.orbytedev.tvtimer.tvui.component.QrCode
import com.orbytedev.tvtimer.tvui.component.SpaceBackground
import com.orbytedev.tvtimer.tvui.component.StarRow
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val CardHeight = 420.dp

/**
 * "Ai đang xem nào?": chọn một bé, cả hai, hoặc "Bố mẹ". Chỉ việc đang chọn ai là nằm trong
 * màn hình; bấm nút mới báo ra ngoài qua [onAction]. Dùng trong [TvTheme].
 */
@Composable
fun PickScreen(screen: TvScreen.Pick, onAction: (TvAction) -> Unit) {
    var viewers by remember { mutableStateOf(emptySet<ChildId>()) }
    var parent by remember { mutableStateOf(false) }
    val firstCard = remember { FocusRequester() }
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
            Modifier.fillMaxWidth().padding(top = if (hasNotice) 20.dp else 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TvText("Ai đang xem nào?", 60)
            screen.notice?.let {
                TvText(it, 26, Modifier.padding(top = 8.dp), FontWeight.Bold, TvColors.Yellow)
            }
            Row(
                Modifier.padding(top = if (hasNotice) 30.dp else 24.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                screen.kids.forEachIndexed { index, kid ->
                    val focus = if (index == 0) Modifier.focusRequester(firstCard) else Modifier
                    KidPickCard(kid, selected = kid.id in viewers, focus) {
                        viewers = if (kid.id in viewers) viewers - kid.id else viewers + kid.id
                        parent = false
                    }
                }
                ParentPickCard(selected = parent) {
                    parent = !parent
                    viewers = emptySet()
                }
            }
            PillButton(
                text = when {
                    parent -> "Nhập mã bố mẹ"
                    viewers.size > 1 -> "Hai chị em cùng xem!"
                    viewers.isNotEmpty() -> "Xem thôi!"
                    else -> "Chọn bạn đã nhé"
                },
                primary = true,
                onClick = { onAction(if (parent) TvAction.OpenParentCode else TvAction.Start(viewers)) },
                modifier = Modifier
                    .padding(top = 24.dp)
                    .sizeIn(minWidth = 420.dp, minHeight = 88.dp),
                enabled = parent || viewers.isNotEmpty(),
                textSize = 38,
            )
        }
        PhoneAddress(screen.url, Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 24.dp))
    }
}

@Composable
private fun KidPickCard(kid: KidCard, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    PickCard(selected, onClick, modifier.size(330.dp, CardHeight)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val avatar = when (kid.id) {
                ChildId.CHI -> R.drawable.ic_rabbit
                ChildId.EM -> R.drawable.ic_dino
            }
            Image(painterResource(avatar), contentDescription = null, Modifier.size(190.dp))
            Spacer(Modifier.height(8.dp))
            TvText(kid.name, 44)
            Spacer(Modifier.height(8.dp))
            StarRow(kid.litStars, kid.totalStars)
            Spacer(Modifier.height(16.dp))
            TvText("Còn ${kid.minutesLeft} phút", 28, weight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ParentPickCard(selected: Boolean, onClick: () -> Unit) {
    PickCard(selected, onClick, Modifier.size(220.dp, CardHeight)) {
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
            val address = url.substringAfter("://").trimEnd('/')
            TvText(
                "Bố mẹ quét mã\n$address",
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
            listOf(KidCard(ChildId.CHI, "Chị", 45, 3, 4), KidCard(ChildId.EM, "Em", 15, 1, 2)),
            url = "http://192.168.1.20:8080",
        ),
        onAction = {},
    )
}

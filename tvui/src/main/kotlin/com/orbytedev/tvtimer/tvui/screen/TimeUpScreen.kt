package com.orbytedev.tvtimer.tvui.screen

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.component.PillButton
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

/**
 * Hết giờ (ảnh 07 cho Coca, 08 cho Sóc): hình và lời nhắn theo bé vừa hết giờ, kể cả khi bé kia còn giờ.
 * Ổ khoá ở "Đổi người xem" mới chỉ là hình: bé tự bấm đổi được, không hỏi mã. Dùng trong [TvTheme].
 */
@Composable
fun TimeUpScreen(screen: TvScreen.TimeUp, onAction: (TvAction) -> Unit) {
    val unlock = remember { FocusRequester() }
    val dino = screen.expired == setOf(ChildId.EM)
    Column(
        Modifier.fillMaxSize().background(TvColors.TimeUpNightBackground),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Kích thước lấy theo file hình: mỗi con một cỡ như trong thiết kế.
        Image(painterResource(if (dino) R.drawable.ic_dino_timeup else R.drawable.ic_rabbit_timeup), null)
        TvText("Cho mắt nghỉ ngơi thôi nào!", 62, Modifier.padding(top = 11.dp))
        TvText(
            when {
                dino -> "Khủng long đi nghỉ rồi. ${ChildId.EM.displayName} cũng nghỉ nhé!"
                screen.expired == setOf(ChildId.CHI) -> "${ChildId.CHI.displayName} giỏi lắm! Mai mình xem tiếp nhé."
                else -> "Hai chị em giỏi lắm! Mai mình xem tiếp nhé."
            },
            30,
            Modifier.padding(top = 20.dp),
            weight = FontWeight.Bold,
            color = TvColors.TextSecondary,
        )
        if (!dino) {
            // Gợi ý việc làm tiếp, không phải nút.
            Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(19.dp)) {
                Suggestion(R.drawable.ic_cup, "Uống nước")
                Suggestion(R.drawable.ic_mountain, "Nhìn ra xa")
                Suggestion(R.drawable.ic_blocks, "Chơi xếp hình")
            }
        }
        Row(
            Modifier.padding(top = if (dino) 33.dp else 27.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            PillButton(
                "Bố mẹ mở khoá",
                primary = true,
                onClick = { onAction(TvAction.OpenParentCode) },
                Modifier.focusRequester(unlock),
                textSize = 28,
                minHeight = 69.dp,
            )
            PillButton(
                "Đổi người xem",
                primary = false,
                onClick = { onAction(TvAction.PickAgain) },
                textSize = 28,
                minHeight = 69.dp,
                icon = R.drawable.ic_lock,
            )
        }
        InitialFocus(unlock)
    }
}

@Composable
private fun Suggestion(@DrawableRes icon: Int, label: String) {
    Row(
        Modifier.height(63.dp).background(TvColors.Suggestion, CircleShape).padding(horizontal = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(icon), null)
        TvText(label, 26, weight = FontWeight.Bold)
    }
}

/** Bố mẹ khoá TV từ điện thoại (ảnh 11): cả hai bé cùng ổ khoá, chỉ có nút mở khoá. */
@Composable
fun LockedScreen(screen: TvScreen.Locked, onAction: (TvAction) -> Unit) {
    val unlock = remember { FocusRequester() }
    Column(
        Modifier.fillMaxSize().background(TvColors.TimeUpNightBackground),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.ic_locked), contentDescription = null)
        TvText("Bố mẹ tạm khoá TV rồi", 62, Modifier.padding(top = 12.dp))
        TvText(
            if (screen.timeLeft) "Mình chờ một chút nhé. Giờ xem của con vẫn còn nguyên!" else "Mình chờ một chút nhé.",
            31,
            Modifier.padding(top = 32.dp),
            weight = FontWeight.Bold,
            color = TvColors.TextSecondary,
        )
        PillButton(
            "Bố mẹ mở khoá",
            primary = true,
            onClick = { onAction(TvAction.OpenParentCode) },
            Modifier.padding(top = 45.dp).focusRequester(unlock),
            textSize = 28,
            minHeight = 77.dp,
        )
        InitialFocus(unlock)
    }
}

/** Quá giờ đi ngủ: thỏ ngủ, chỉ có nút mở khoá, tới sáng thì tự mở. */
@Composable
fun BedtimeScreen(onAction: (TvAction) -> Unit) {
    val unlock = remember { FocusRequester() }
    SleepLayout(R.drawable.ic_rabbit_sleep) {
        Headline("Đến giờ đi ngủ rồi!")
        Subtitle("Hẹn mai mình bay tiếp!")
        PillButton(
            "Bố mẹ mở khoá",
            primary = false,
            onClick = { onAction(TvAction.OpenParentCode) },
            Modifier.padding(top = 26.dp).focusRequester(unlock),
        )
        InitialFocus(unlock)
    }
}

@Composable
private fun SleepLayout(@DrawableRes art: Int, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(TvColors.TimeUpBackground).padding(top = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Image(painterResource(art), contentDescription = null, modifier = Modifier.size(420.dp, 300.dp))
        content()
    }
}

@Composable
private fun Headline(text: String) = TvText(text, 60)

@Composable
private fun Subtitle(text: String) =
    TvText(text, 32, weight = FontWeight.Medium, color = TvColors.TextSecondary)

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun TimeUpScreenPreview() =
    TvTheme { TimeUpScreen(TvScreen.TimeUp(setOf(ChildId.CHI), canContinue = setOf(ChildId.EM)), {}) }

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun LockedScreenPreview() = TvTheme { LockedScreen(TvScreen.Locked()) {} }

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun BedtimeScreenPreview() = TvTheme { BedtimeScreen {} }

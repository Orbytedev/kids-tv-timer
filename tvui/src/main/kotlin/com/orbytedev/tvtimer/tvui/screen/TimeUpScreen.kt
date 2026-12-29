package com.orbytedev.tvtimer.tvui.screen

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/** Hết giờ (ảnh 07), hoặc một bé hết trước trong khi bé kia còn giờ (ảnh 08). Dùng trong [TvTheme]. */
@Composable
fun TimeUpScreen(screen: TvScreen.TimeUp, onAction: (TvAction) -> Unit) {
    val pickAgain = remember { FocusRequester() }
    val someoneCanContinue = screen.canContinue.isNotEmpty()
    // Khủng long là của Sóc; chỉ hiện khi một mình Sóc hết giờ.
    val art = if (screen.expired == setOf(ChildId.EM)) R.drawable.ic_dino_sleep else R.drawable.ic_rabbit_sleep
    SleepLayout(art) {
        if (someoneCanContinue) {
            val out = screen.expired.joinToString(" và ") { it.displayName }
            val left = screen.canContinue.joinToString(" và ") { it.displayName }
            Headline("$out hết giờ rồi")
            Subtitle("$left vẫn còn giờ. Chọn lại để xem tiếp nhé.")
        } else {
            Headline("Đi ngủ thôi nào!")
            Subtitle("Hôm nay xem đủ rồi. Hẹn mai mình bay tiếp!")
        }
        Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            PillButton(
                if (someoneCanContinue) "Chọn lại" else "Đổi người xem",
                primary = true,
                onClick = { onAction(TvAction.PickAgain) },
                Modifier.focusRequester(pickAgain),
            )
            PillButton("Bố mẹ mở khoá", primary = false, onClick = { onAction(TvAction.OpenParentCode) })
        }
        InitialFocus(pickAgain)
    }
}

/** Bố mẹ khoá TV từ điện thoại: bố cục của màn hình hết giờ, chỉ có nút mở khoá. */
@Composable
fun LockedScreen(onAction: (TvAction) -> Unit) = ParentOnlyScreen("Bố mẹ tạm khoá TV rồi", onAction = onAction)

/** Quá giờ đi ngủ: như màn hình khoá, tới sáng thì tự mở. */
@Composable
fun BedtimeScreen(onAction: (TvAction) -> Unit) =
    ParentOnlyScreen("Đến giờ đi ngủ rồi!", "Hẹn mai mình bay tiếp!", onAction)

@Composable
private fun ParentOnlyScreen(headline: String, subtitle: String? = null, onAction: (TvAction) -> Unit) {
    val unlock = remember { FocusRequester() }
    SleepLayout(R.drawable.ic_rabbit_sleep) {
        Headline(headline)
        subtitle?.let { Subtitle(it) }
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
    TvTheme { TimeUpScreen(TvScreen.TimeUp(setOf(ChildId.EM), canContinue = setOf(ChildId.CHI)), {}) }

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun LockedScreenPreview() = TvTheme { LockedScreen {} }

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun BedtimeScreenPreview() = TvTheme { BedtimeScreen {} }

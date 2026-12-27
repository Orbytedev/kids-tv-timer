package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val NoticeShape = RoundedCornerShape(40.dp)

/** Dải báo khi bé mở Cài đặt, Google Play hoặc trình gỡ app. Kiểu như [WarningBanner]. Dùng trong [TvTheme]. */
@Composable
fun ParentOnlyNotice() {
    Box(Modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.BottomCenter) {
        TvText(
            "Phần này của bố mẹ",
            44,
            Modifier
                .background(TvColors.Background, NoticeShape)
                .border(6.dp, TvColors.Yellow, NoticeShape)
                .padding(horizontal = 56.dp, vertical = 28.dp),
        )
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun ParentOnlyNoticePreview() = TvTheme { ParentOnlyNotice() }

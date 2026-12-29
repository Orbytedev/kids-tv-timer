package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

/** Đang tải bản mới. Không có nút nào: chỉ để đọc. Dùng trong [TvTheme]. */
@Composable
fun UpdatingScreen(screen: TvScreen.Updating) {
    val done = screen.percent >= 100
    Row(
        Modifier.fillMaxSize().background(TvColors.LightBackground).padding(horizontal = 72.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Image(painterResource(R.drawable.ic_star), contentDescription = null, modifier = Modifier.size(240.dp))
            TvText("Đang cập nhật ...", 56, color = TvColors.Ink)
            TvText(
                "Giữ TV bật và đừng rút mạng nhé.",
                28,
                weight = FontWeight.Medium,
                color = TvColors.InkSecondary,
            )
        }
        Column(
            Modifier.width(600.dp).clip(RoundedCornerShape(40.dp)).background(Color.White).padding(48.dp),
            verticalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TvText(
                    if (done) "Đã tải xong" else "Đang tải xuống",
                    36,
                    Modifier.weight(1f),
                    color = TvColors.Ink,
                    textAlign = TextAlign.Start,
                )
                TvText("${screen.percent}%", 72, color = TvColors.Ink)
            }
            Box(Modifier.fillMaxWidth().height(32.dp).clip(CircleShape).background(TvColors.ProgressTrack)) {
                Box(
                    Modifier.fillMaxWidth(screen.percent.coerceIn(0, 100) / 100f)
                        .fillMaxHeight()
                        .background(TvColors.Progress),
                )
            }
            if (done) {
                TvText(
                    "Bấm Cài đặt khi TV hỏi.\nTV sẽ về màn chính khoảng 15 giây.",
                    30,
                    color = TvColors.Ink,
                    textAlign = TextAlign.Start,
                    lineHeight = 1.4f,
                )
            }
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun UpdatingScreenPreview() = TvTheme { UpdatingScreen(TvScreen.Updating(45)) }

package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.component.QrCode
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val SlotShape = RoundedCornerShape(18.dp)

/** Cài đặt lần đầu: điện thoại của bố mẹ quét mã QR rồi nhập mã 6 số đang hiện. Chưa có mockup. */
@Composable
fun SetupScreen(screen: TvScreen.Setup) {
    Row(
        Modifier.fillMaxSize().background(TvColors.Background).padding(horizontal = 96.dp, vertical = 56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(600.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
            TvText("Cài đặt lần đầu", size = 52, textAlign = TextAlign.Start)
            // Không có mạng thì không có mã QR, nên cũng không bảo quét.
            if (screen.url != null) {
                TvText(
                    "Quét mã bằng điện thoại của bố mẹ,\nrồi nhập 6 số này.",
                    size = 30,
                    weight = FontWeight.Medium,
                    color = TvColors.TextSecondary,
                    textAlign = TextAlign.Start,
                    lineHeight = 1.4f,
                )
            }
            Row(
                // Đọc cả mã một lượt, từng số một.
                Modifier.clearAndSetSemantics {
                    contentDescription = "Mã cài đặt " + screen.code.toList().joinToString(" ")
                },
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                for (digit in screen.code) {
                    Box(
                        Modifier.size(84.dp, 112.dp).background(TvColors.Card, SlotShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        TvText(digit.toString(), size = 72, color = TvColors.Yellow)
                    }
                }
            }
        }
        Column(
            Modifier.width(420.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val url = screen.url
            if (url == null) {
                TvText("TV chưa có mạng", size = 34, weight = FontWeight.Bold)
            } else {
                QrCode(url, Modifier.size(320.dp))
                TvText(displayAddress(screen.nameUrl ?: url), size = 30, weight = FontWeight.Bold)
                // Điện thoại không hiểu tên .local thì gõ địa chỉ số này.
                if (screen.nameUrl != null) {
                    TvText(
                        "hoặc ${displayAddress(url)}",
                        size = 22,
                        weight = FontWeight.Medium,
                        color = TvColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun SetupScreenPreview() = TvTheme { SetupScreen(TvScreen.Setup("048213", "http://192.168.0.103:8080")) }

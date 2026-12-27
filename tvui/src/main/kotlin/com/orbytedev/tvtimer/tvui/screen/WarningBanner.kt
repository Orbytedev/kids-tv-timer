package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private val BannerShape = RoundedCornerShape(40.dp)

/**
 * Dải báo sắp hết giờ (ảnh 05, 06), [minutes] là 5 hoặc 1. Chiếm cả khung nhưng chỉ vẽ tấm thẻ ở đáy,
 * phần còn lại trong suốt để phim phía sau vẫn thấy. Không có gì nhận focus. Dùng trong [TvTheme].
 */
@Composable
fun WarningBanner(minutes: Int) {
    val last = minutes == 1
    Box(Modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .width(900.dp)
                .background(TvColors.Background, BannerShape)
                .border(6.dp, TvColors.Yellow, BannerShape)
                // Viền 6 cộng lề 24 × 36 của mockup.
                .padding(horizontal = 42.dp, vertical = 30.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Nền của hình là hình tròn, nên xoay cả hình cũng như xoay riêng tên lửa.
            Image(
                painterResource(R.drawable.ic_rocket),
                contentDescription = null,
                modifier = Modifier.size(120.dp).rotate(35f),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TvText(if (last) "Còn 1 phút thôi!" else "Còn $minutes phút nữa!", 52)
                TvText(
                    if (last) "Mình chào tạm biệt nhé." else "Tàu vũ trụ sắp về nhà rồi.",
                    30,
                    weight = FontWeight.Medium,
                )
            }
        }
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun WarningBannerPreview() = TvTheme { WarningBanner(5) }

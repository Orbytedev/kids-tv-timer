package com.orbytedev.tvtimer.tvui.theme

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.orbytedev.tvtimer.tvui.R
import kotlin.math.roundToInt

// Một file phông biến thiên cho cả ba độ đậm. Giấy phép: tvui/src/main/assets/licenses/Baloo2-OFL.txt.
@OptIn(ExperimentalTextApi::class)
private fun baloo(weight: FontWeight) = Font(
    R.font.baloo2,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Baloo2 = FontFamily(baloo(FontWeight.Medium), baloo(FontWeight.Bold), baloo(FontWeight.ExtraBold))

private const val FONT_HEIGHT = 1.6f // ascent + descent của Baloo 2, tính theo cỡ chữ
private const val LINE_HEIGHT = 1.2f // line-height của mockup

fun tvTextStyle(size: Int, weight: FontWeight = FontWeight.ExtraBold, color: Color = TvColors.Text) = TextStyle(
    fontFamily = Baloo2,
    fontSize = size.sp,
    fontWeight = weight,
    color = color,
    lineHeight = (size * LINE_HEIGHT).sp,
)

/**
 * Chữ Baloo 2 chiếm chỗ đúng như trong mockup: mỗi dòng cao [lineHeight] (mặc định 1,2) lần cỡ chữ.
 * Compose không tự thu dòng đầu và dòng cuối xuống thấp hơn chiều cao của phông,
 * nên phần thừa được cắt khỏi khung đo ở đây (nét chữ vẫn vẽ đủ).
 */
@Composable
fun TvText(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.ExtraBold,
    color: Color = TvColors.Text,
    textAlign: TextAlign = TextAlign.Center,
    lineHeight: Float = LINE_HEIGHT,
) {
    BasicText(
        text,
        modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val excess = (size.sp.toPx() * (FONT_HEIGHT - lineHeight)).roundToInt()
            layout(placeable.width, placeable.height - excess) { placeable.place(0, -excess / 2) }
        },
        style = tvTextStyle(size, weight, color).copy(textAlign = textAlign, lineHeight = (size * lineHeight).sp),
    )
}

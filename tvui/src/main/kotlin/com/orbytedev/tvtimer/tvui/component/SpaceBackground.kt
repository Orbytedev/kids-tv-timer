package com.orbytedev.tvtimer.tvui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.R
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvTheme

// x, y, bán kính theo mockup.
private val Stars = listOf(
    Triple(70, 60, 3), Triple(210, 140, 2), Triple(330, 50, 2), Triple(960, 44, 3), Triple(1210, 190, 2),
    Triple(1110, 110, 2), Triple(46, 380, 2), Triple(1236, 430, 3), Triple(180, 660, 2), Triple(780, 690, 2),
)

/** Nền trời đêm của màn hình chọn: màu nền, sao và hành tinh. Dùng trong [TvTheme]. */
@Composable
fun SpaceBackground() {
    Box(Modifier.fillMaxSize().background(TvColors.Background)) {
        Canvas(Modifier.fillMaxSize()) {
            for ((x, y, r) in Stars) {
                drawCircle(TvColors.Text, r.dp.toPx(), Offset(x.dp.toPx(), y.dp.toPx()), alpha = 0.55f)
            }
        }
        Image(
            painterResource(R.drawable.ic_planet),
            contentDescription = null,
            modifier = Modifier.offset(1106.dp, 26.dp).size(148.dp, 100.dp),
        )
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun SpaceBackgroundPreview() = TvTheme { SpaceBackground() }

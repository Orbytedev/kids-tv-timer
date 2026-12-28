package com.orbytedev.tvtimer.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import kotlinx.coroutines.launch

private const val SERVICE = "com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService"

/**
 * Biểu tượng app trên TV. Service đang chạy thì mở app nghĩa là đổi người xem (quyết định D4).
 * Chưa bật thì hướng dẫn bật.
 */
class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        if (TimerAccessibilityService.instance == null) {
            setContent { TvTheme { EnableGuide() } }
            return
        }
        val graph = AppGraph.get(this)
        graph.scope.launch { graph.runtime.dispatch(Command.ChangeViewer) }
        finish()
    }
}

@Composable
private fun EnableGuide() {
    Column(
        Modifier.fillMaxSize().background(TvColors.Background).padding(horizontal = 80.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TvText("Chưa bật giới hạn giờ xem", 52)
        TvText("Trên TV: Cài đặt → Hỗ trợ tiếp cận → Kids TV Timer → Bật.", 30, weight = FontWeight.Bold)
        TvText(
            "Không thấy mục đó thì chạy hai lệnh này từ máy tính " +
                "(tắt các dịch vụ hỗ trợ tiếp cận khác nếu có):",
            24,
            weight = FontWeight.Medium,
            color = TvColors.TextSecondary,
        )
        TvText(
            "adb shell settings put secure enabled_accessibility_services\n$SERVICE\n" +
                "adb shell settings put secure accessibility_enabled 1",
            22,
            weight = FontWeight.Medium,
            color = TvColors.Yellow,
            lineHeight = 1.6f,
        )
    }
}

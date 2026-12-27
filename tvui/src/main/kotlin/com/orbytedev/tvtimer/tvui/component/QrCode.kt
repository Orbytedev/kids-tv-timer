package com.orbytedev.tvtimer.tvui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import com.orbytedev.tvtimer.tvui.theme.TvColors

// Viền trắng tối thiểu quanh mã, tính theo số ô, để điện thoại nhận ra mã trên nền tối.
private const val QUIET_ZONE = 2

/** Mã QR chứa [content], ô tối trên nền sáng bo góc. Cỡ mặc định 92; đổi bằng [modifier]. */
@Composable
fun QrCode(content: String, modifier: Modifier = Modifier) {
    val matrix = remember(content) {
        // Mã trên màn hình không bị rách hay bẩn nên mức sửa lỗi thấp là đủ; nhờ đó địa chỉ IPv4
        // dài nhất vẫn nằm trong mã 25 ô. Chỉ ghi bảng mã khi cần, vì nó làm mã to thêm.
        val hints = if (content.all { it.code < 128 }) emptyMap() else mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
        Encoder.encode(content, ErrorCorrectionLevel.L, hints).matrix
    }
    Canvas(modifier.defaultMinSize(92.dp, 92.dp).semantics { contentDescription = "Mã QR" }) {
        drawRoundRect(TvColors.Text, cornerRadius = CornerRadius(10.dp.toPx()))
        // Mỗi ô là một số nguyên pixel, nếu không giữa các ô sẽ hiện khe mờ.
        val cell = (size.minDimension.toInt() / (matrix.width + 2 * QUIET_ZONE)).toFloat()
        val left = ((size.width - cell * matrix.width) / 2).toInt().toFloat()
        val top = ((size.height - cell * matrix.height) / 2).toInt().toFloat()
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y).toInt() == 1) {
                    drawRect(TvColors.Background, Offset(left + x * cell, top + y * cell), Size(cell, cell))
                }
            }
        }
    }
}

@Preview
@Composable
private fun QrCodePreview() = QrCode("http://192.168.1.20:8080")

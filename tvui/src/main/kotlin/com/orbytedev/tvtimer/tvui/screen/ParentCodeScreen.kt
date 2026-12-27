package com.orbytedev.tvtimer.tvui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.orbytedev.tvtimer.tvui.CodeError
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.component.focusFrame
import com.orbytedev.tvtimer.tvui.theme.TvColors
import com.orbytedev.tvtimer.tvui.theme.TvText
import com.orbytedev.tvtimer.tvui.theme.TvTheme

private const val CODE_LENGTH = 6
private const val DELETE = "del"
private const val CLEAR = "C"

private val KeyShape = RoundedCornerShape(32.dp)
private val SlotShape = RoundedCornerShape(18.dp)
private val KeyRows = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf(CLEAR, "0", DELETE),
)

// Phím số trên remote, gồm cả cụm số phụ của bàn phím rời.
private val DigitKeys: Map<Key, Char> = listOf(
    listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine),
    listOf(
        Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4,
        Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9,
    ),
).flatMap { keys -> keys.mapIndexed { digit, key -> key to '0' + digit } }.toMap()

private fun CodeError.message() = when (this) {
    CodeError.WRONG -> "Mã chưa đúng, thử lại nhé"
    CodeError.REUSED -> "Mã này đã dùng rồi, chờ mã mới nhé"
    CodeError.LOCKED_OUT -> "Sai nhiều lần quá, chờ 1 phút nhé"
}

/**
 * Nhập mã một lần của bố mẹ bằng D-pad hoặc phím số. Đủ 6 số thì phát [TvAction.SubmitCode]
 * và xoá các ô ngay: nếu chờ [TvScreen.ParentCode.error] đổi thì hai lần sai cùng kiểu liên tiếp
 * cho ra cùng một trạng thái màn hình, ô sẽ đầy mãi.
 */
@Composable
fun ParentCodeScreen(screen: TvScreen.ParentCode, onAction: (TvAction) -> Unit) {
    var code by remember { mutableStateOf("") }
    val firstKey = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current

    fun press(label: String) {
        when (label) {
            DELETE -> code = code.dropLast(1)
            CLEAR -> code = ""
            else -> {
                val next = code + label
                if (next.length < CODE_LENGTH) {
                    code = next
                } else {
                    code = ""
                    onAction(TvAction.SubmitCode(next))
                }
            }
        }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .onPreviewKeyEvent { event ->
                val digit = DigitKeys[event.key]
                val label = when {
                    digit != null -> digit.toString()
                    event.key == Key.Backspace || event.key == Key.Delete -> DELETE
                    event.key == Key.Back -> null
                    else -> return@onPreviewKeyEvent false
                }
                // Giữ phím chỉ tính một lần. Nhả phím cũng phải nuốt, kẻo lọt ra ngoài.
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    if (label == null) onAction(TvAction.Back) else press(label)
                }
                true
            }
            .padding(horizontal = 96.dp, vertical = 56.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            TvText("Mã của bố mẹ", size = 52, textAlign = TextAlign.Start)
            // Câu báo lỗi thế chỗ câu hướng dẫn, giữ nguyên chiều cao để bố cục không nhảy.
            Box(Modifier.heightIn(min = 73.dp)) {
                val error = screen.error
                TvText(
                    error?.message()
                        ?: "Mở ứng dụng xác thực trên điện thoại rồi nhập 6 số. Mỗi mã chỉ dùng được một lần.",
                    size = 26,
                    weight = if (error == null) FontWeight.Medium else FontWeight.Bold,
                    color = if (error == null) TvColors.TextSecondary else TvColors.Yellow,
                    textAlign = TextAlign.Start,
                    lineHeight = 1.4f,
                )
            }
            Slots(code.length)
            BackLink { onAction(TvAction.Back) }
        }
        Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (row in KeyRows) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    for (label in row) {
                        KeypadKey(
                            label,
                            if (label == "1") Modifier.focusRequester(firstKey) else Modifier,
                        ) { press(label) }
                    }
                }
            }
        }
    }
    // Đặt sau các phím: hiệu ứng chạy theo thứ tự khai báo, nên phím đã kịp nghe sự kiện focus
    // trước khi nhận focus. Đặt trước thì focus có mà viền vàng không hiện.
    LaunchedEffect(Unit) {
        // Ở chế độ chạm thì không phần tử nào nhận focus; TV chỉ có remote.
        inputMode.requestInputMode(InputMode.Keyboard)
        firstKey.requestFocus()
    }
}

/** Sáu ô của mã, ô đã nhập chỉ hiện chấm tròn. */
@Composable
private fun Slots(filled: Int) {
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = "Đã nhập $filled trên $CODE_LENGTH số" },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(CODE_LENGTH) { i ->
            Box(
                Modifier.size(68.dp, 84.dp).background(TvColors.Card, SlotShape),
                contentAlignment = Alignment.Center,
            ) {
                if (i < filled) Box(Modifier.size(22.dp).background(TvColors.Yellow, CircleShape))
            }
        }
    }
}

@Composable
private fun BackLink(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .height(44.dp)
            .focusFrame(focused, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TvText(
            "Quay lại",
            size = 26,
            modifier = Modifier.drawBehind {
                drawRect(TvColors.Text, Offset(0f, size.height - 3.dp.toPx()), Size(size.width, 2.dp.toPx()))
            },
            weight = FontWeight.Bold,
        )
    }
}

@Composable
private fun KeypadKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val name = when (label) {
        DELETE -> "Xoá một số"
        CLEAR -> "Xoá hết"
        else -> null
    }
    Box(
        modifier
            .size(128.dp, 104.dp)
            .focusFrame(focused, KeyShape)
            .background(TvColors.Card, KeyShape)
            .semantics { if (name != null) contentDescription = name }
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (label == DELETE) DeleteIcon() else TvText(label, size = 42)
    }
}

// Ký tự ⌫ không có trong Baloo 2 nên tự vẽ.
@Composable
private fun DeleteIcon() {
    Canvas(Modifier.size(46.dp, 34.dp).clearAndSetSemantics {}) {
        fun x(value: Int) = value.dp.toPx()
        val stroke = Stroke(x(4), cap = StrokeCap.Square)
        val outline = Path().apply {
            moveTo(x(2), x(17))
            lineTo(x(16), x(2))
            lineTo(x(44), x(2))
            lineTo(x(44), x(32))
            lineTo(x(16), x(32))
            close()
        }
        drawPath(outline, TvColors.Text, style = stroke)
        drawLine(TvColors.Text, Offset(x(22), x(10)), Offset(x(36), x(24)), stroke.width)
        drawLine(TvColors.Text, Offset(x(36), x(10)), Offset(x(22), x(24)), stroke.width)
    }
}

@Preview(widthDp = 960, heightDp = 540)
@Composable
private fun ParentCodeScreenPreview() = TvTheme { ParentCodeScreen(TvScreen.ParentCode()) {} }

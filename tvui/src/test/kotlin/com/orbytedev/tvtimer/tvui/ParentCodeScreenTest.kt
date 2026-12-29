package com.orbytedev.tvtimer.tvui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import com.orbytedev.tvtimer.tvui.theme.TvColors
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.orbytedev.tvtimer.tvui.screen.ParentCodeScreen
import com.orbytedev.tvtimer.tvui.screen.SetupScreen
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ParentCodeScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<TvAction>()
    private var error by mutableStateOf<CodeError?>(null)
    private lateinit var inputMode: InputModeManager

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            inputMode = LocalInputModeManager.current
            TvTheme { Box(Modifier.size(1280.dp, 720.dp)) { content() } }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.waitForIdle()
    }

    private fun showCode() = show { ParentCodeScreen(TvScreen.ParentCode(error)) { actions += it } }

    private fun press(keys: List<Key>) {
        for (key in keys) {
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
    }

    private fun tap(label: String) = compose.onNodeWithText(label).performClick()

    private fun typed(count: Int) {
        compose.onNodeWithContentDescription("Đã nhập $count trên 6 số").assertExists()
    }

    private fun focused(label: String) {
        compose.onNodeWithText(label).assertIsFocused()
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test
    fun opensWithFocusOnKeyOne() {
        showCode()
        focused("1")
        typed(0)
        compose.onNodeWithText("Mã của bố mẹ").assertIsDisplayed()
        compose.onNodeWithText(
            "Mở ứng dụng xác thực trên điện thoại rồi nhập 6 số. Mỗi mã chỉ dùng được một lần.",
        ).assertIsDisplayed()
    }

    // Focus được đặt ngay lúc mở màn hình thì viền vàng cũng phải hiện ngay.
    @Test
    fun focusRingShowsOnKeyOneAsSoonAsTheScreenOpens() {
        showCode()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        // Phím 1 tâm (828, 177) theo mockup, phóng 1,05 thì giữa nét viền ở y ≈ 112. 1 đơn vị = 1,5 px.
        assertEquals(TvColors.Yellow.toArgb(), image.getPixel(1242, 168))
    }

    @Test
    fun dpadEntersSixDigitsAndSubmitsOnce() {
        showCode()
        press(listOf(Key.DirectionCenter)) // 1
        press(listOf(Key.DirectionRight, Key.DirectionCenter)) // 2
        press(listOf(Key.DirectionRight, Key.DirectionCenter)) // 3
        press(listOf(Key.DirectionDown, Key.DirectionCenter)) // 6
        press(listOf(Key.DirectionLeft, Key.DirectionCenter)) // 5
        typed(5)
        assertEquals(emptyList<TvAction>(), actions)
        press(listOf(Key.DirectionLeft, Key.DirectionCenter)) // 4
        assertEquals(listOf<TvAction>(TvAction.SubmitCode("123654")), actions)
    }

    @Test
    fun remoteNumberKeysEnterDigits() {
        showCode()
        press(listOf(Key.One, Key.Two, Key.Three, Key.NumPad4, Key.NumPad5, Key.Zero))
        assertEquals(listOf<TvAction>(TvAction.SubmitCode("123450")), actions)
    }

    @Test
    fun deleteRemovesOneDigitAndCRemovesAll() {
        showCode()
        tap("1"); tap("2"); tap("3")
        typed(3)
        compose.onNodeWithContentDescription("Xoá một số").performClick()
        typed(2)
        compose.onNodeWithContentDescription("Xoá hết").performClick()
        typed(0)
        press(listOf(Key.Nine, Key.Eight, Key.Backspace, Key.Seven, Key.Six, Key.Five, Key.Four, Key.Three))
        assertEquals(listOf<TvAction>(TvAction.SubmitCode("976543")), actions)
    }

    @Test
    fun onlyDotsAreShownNeverDigits() {
        showCode()
        press(listOf(Key.Five, Key.Five))
        typed(2)
        // Chữ "5" duy nhất là phím trên bàn phím.
        assertEquals(1, compose.onAllNodesWithText("5", substring = true).fetchSemanticsNodes().size)
    }

    // Sai hai lần liền thì TvScreen không đổi, ô vẫn phải trống để nhập tiếp.
    @Test
    fun slotsAreEmptyAgainAfterEverySubmit() {
        showCode()
        press(listOf(Key.One, Key.One, Key.One, Key.One, Key.One, Key.One))
        error = CodeError.WRONG
        typed(0)
        press(listOf(Key.Two, Key.Two, Key.Two, Key.Two, Key.Two, Key.Two))
        typed(0)
        assertEquals(
            listOf<TvAction>(TvAction.SubmitCode("111111"), TvAction.SubmitCode("222222")),
            actions,
        )
    }

    @Test
    fun showsEachError() {
        showCode()
        for ((value, message) in listOf(
            CodeError.WRONG to "Mã chưa đúng, thử lại nhé",
            CodeError.REUSED to "Mã này đã dùng rồi, chờ mã mới nhé",
            CodeError.LOCKED_OUT to "Sai nhiều lần quá, chờ 1 phút nhé",
        )) {
            error = value
            compose.onNodeWithText(message).assertIsDisplayed()
        }
    }

    @Test
    fun backKeyAndBackLinkGoBack() {
        showCode()
        press(listOf(Key.Back))
        assertEquals(listOf<TvAction>(TvAction.Back), actions)
        tap("Quay lại")
        assertEquals(listOf<TvAction>(TvAction.Back, TvAction.Back), actions)
    }

    @Test
    fun backLinkIsReachableWithTheDpad() {
        showCode()
        press(listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionDown, Key.DirectionLeft))
        compose.onNodeWithText("Quay lại").assertIsFocused()
        press(listOf(Key.DirectionCenter))
        assertEquals(listOf<TvAction>(TvAction.Back), actions)
        press(listOf(Key.DirectionRight))
        typed(0)
    }

    @Test
    fun parentCodeScreenshots() {
        showCode()
        press(listOf(Key.One, Key.Two, Key.Three))
        shot("parent-code")
        error = CodeError.REUSED
        shot("parent-code-error")
    }

    @Test
    fun setupShowsCodeAddressAndQr() {
        show { SetupScreen(TvScreen.Setup("048213", "http://192.168.0.103:8080")) }
        compose.onNodeWithText("Cài đặt lần đầu").assertIsDisplayed()
        compose.onNodeWithText("Quét mã bằng điện thoại của bố mẹ,\nrồi nhập 6 số này.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mã cài đặt 0 4 8 2 1 3").assertIsDisplayed()
        compose.onNodeWithText("192.168.0.103:8080").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mã QR").assertIsDisplayed()
        shot("setup")
    }

    @Test
    fun setupShowsTheAddressLikeThePickScreen() {
        show { SetupScreen(TvScreen.Setup("048213", "https://192.168.0.103:8080/")) }
        compose.onNodeWithText("192.168.0.103:8080").assertIsDisplayed()
    }

    @Test
    fun setupWithoutNetworkHasNoQr() {
        show { SetupScreen(TvScreen.Setup("048213", null)) }
        compose.onNodeWithText("TV chưa có mạng").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mã QR").assertDoesNotExist()
        compose.onNodeWithText("Quét mã", substring = true).assertDoesNotExist()
        shot("setup-no-network")
    }
}

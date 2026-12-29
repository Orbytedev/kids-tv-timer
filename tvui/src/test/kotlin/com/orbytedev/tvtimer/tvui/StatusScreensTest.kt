package com.orbytedev.tvtimer.tvui

import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.tvui.screen.BedtimeScreen
import com.orbytedev.tvtimer.tvui.screen.LockedScreen
import com.orbytedev.tvtimer.tvui.screen.TimeUpScreen
import com.orbytedev.tvtimer.tvui.screen.UpdatingScreen
import com.orbytedev.tvtimer.tvui.screen.WaitingScreen
import com.orbytedev.tvtimer.tvui.screen.WarningBanner
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class StatusScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<TvAction>()

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { TvTheme { Box(Modifier.size(1280.dp, 720.dp)) { content() } } }
    }

    private fun text(value: String) = compose.onNodeWithText(value)

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    private fun screen(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    /** [x], [y] tính theo đơn vị của mockup (1 đơn vị = 1,5 px). */
    private fun Bitmap.assertColor(x: Int, y: Int, rgb: Long) {
        val actual = getPixel((x * 1.5f).roundToInt(), (y * 1.5f).roundToInt())
        val want = Color(0xFF000000 or rgb).toArgb()
        val close = listOf(16, 8, 0).all { abs((actual shr it and 0xFF) - (want shr it and 0xFF)) <= 6 }
        if (!close) assertEquals("màu tại ($x, $y)", "#%08X".format(want), "#%08X".format(actual))
    }

    private fun waiting(vararg viewers: ChildId) =
        show { WaitingScreen(TvScreen.Waiting(viewers.toSet()), actions::add) }

    private fun timeUp(expired: Set<ChildId>, canContinue: Set<ChildId> = emptySet()) =
        show { TimeUpScreen(TvScreen.TimeUp(expired, canContinue), actions::add) }

    @Test
    fun `đến giờ đi ngủ thì chỉ có nút mở khoá, được focus sẵn`() {
        show { BedtimeScreen(actions::add) }

        text("Đến giờ đi ngủ rồi!").assertIsDisplayed()
        compose.onNode(hasClickAction()).assertIsFocused().performClick()
        assertEquals(listOf<TvAction>(TvAction.OpenParentCode), actions)
        shot("bedtime")
    }

    @Test
    fun waitingForOneChildNamesThatChild() {
        waiting(ChildId.CHI)
        text("Chờ bố mẹ một chút nhé!").assertIsDisplayed()
        text("Coca đã sẵn sàng cất cánh.").assertIsDisplayed()
        screen().assertColor(10, 10, 0x17163A)
        shot("status-03-waiting")
    }

    @Test
    fun waitingForTheYoungerChildNamesEm() {
        waiting(ChildId.EM)
        text("Sóc đã sẵn sàng cất cánh.").assertIsDisplayed()
    }

    @Test
    fun waitingForBothNamesBoth() {
        waiting(ChildId.CHI, ChildId.EM)
        text("Hai chị em đã sẵn sàng cất cánh.").assertIsDisplayed()
    }

    @Test
    fun waitingButtonsOpenTheCodeAndGoBack() {
        waiting(ChildId.CHI)
        text("Nhập mã bố mẹ đọc cho").assertIsFocused().performClick()
        text("Quay lại").performClick()
        assertEquals(listOf(TvAction.OpenParentCode, TvAction.Back), actions)
    }

    // assertIsFocused xanh chưa đủ: viền vàng phải thật sự được vẽ quanh nút đang focus.
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theRemotesBackKeyLeavesTheWaitingScreen() {
        waiting(ChildId.CHI)

        compose.onRoot().performKeyInput { pressKey(Key.Back) }

        compose.runOnIdle { assertEquals(listOf<TvAction>(TvAction.Back), actions) }
    }

    @Test
    fun waitingCodeButtonShowsTheFocusRing() {
        waiting(ChildId.CHI)
        screen().assertColor(640, 499, 0xFFD23F)
    }

    @Test
    fun timeUpPickButtonShowsTheFocusRing() {
        timeUp(setOf(ChildId.CHI))
        screen().assertColor(458, 507, 0xFFD23F)
    }

    @Test
    fun lockedUnlockButtonShowsTheFocusRing() {
        show { LockedScreen(actions::add) }
        screen().assertColor(640, 454, 0xFFD23F)
    }

    @Test
    fun timeUpForBothSaysGoodNight() {
        timeUp(setOf(ChildId.CHI, ChildId.EM))
        text("Đi ngủ thôi nào!").assertIsDisplayed()
        text("Hôm nay xem đủ rồi. Hẹn mai mình bay tiếp!").assertIsDisplayed()
        screen().run {
            assertColor(10, 10, 0x0F0E2B)
            assertColor(640, 150, 0xFFF8EC) // mặt thỏ
        }
        shot("status-07-time-up")
    }

    @Test
    fun timeUpButtonsPickAgainAndUnlock() {
        timeUp(setOf(ChildId.CHI))
        text("Đổi người xem").assertIsFocused().performClick()
        text("Bố mẹ mở khoá").performClick()
        assertEquals(listOf(TvAction.PickAgain, TvAction.OpenParentCode), actions)
    }

    @Test
    fun onlyEmOutOfTimeShowsTheDinosaur() {
        timeUp(setOf(ChildId.EM))
        text("Đi ngủ thôi nào!").assertIsDisplayed()
        screen().assertColor(640, 150, 0x5CC98B)
    }

    @Test
    fun emRunsOutWhileChiStillHasTime() {
        timeUp(expired = setOf(ChildId.EM), canContinue = setOf(ChildId.CHI))
        text("Sóc hết giờ rồi").assertIsDisplayed()
        text("Coca vẫn còn giờ. Chọn lại để xem tiếp nhé.").assertIsDisplayed()
        screen().assertColor(640, 150, 0x5CC98B)
        shot("status-08-em-first")
        text("Chọn lại").assertIsFocused().performClick()
        assertEquals(listOf<TvAction>(TvAction.PickAgain), actions)
    }

    @Test
    fun chiRunsOutWhileEmStillHasTime() {
        timeUp(expired = setOf(ChildId.CHI), canContinue = setOf(ChildId.EM))
        text("Coca hết giờ rồi").assertIsDisplayed()
        text("Sóc vẫn còn giờ. Chọn lại để xem tiếp nhé.").assertIsDisplayed()
        screen().assertColor(640, 150, 0xFFF8EC)
        shot("status-chi-first")
    }

    @Test
    fun `đang tải thì có phần trăm và không có nút nào`() {
        show { UpdatingScreen(TvScreen.Updating(45)) }

        text("Đang cập nhật ...").assertIsDisplayed()
        text("Giữ TV bật và đừng rút mạng nhé.").assertIsDisplayed()
        text("Đang tải xuống").assertIsDisplayed()
        text("45%").assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        shot("updating-45")
        screen().run {
            assertColor(10, 10, 0xF0EEF8)
            assertColor(700, 421, 0x352387) // phần đã tải
            assertColor(1140, 421, 0xDCD8F0) // phần còn lại
        }
    }

    @Test
    fun `tải xong thì dặn bấm cài đặt`() {
        show { UpdatingScreen(TvScreen.Updating(100)) }

        text("Đã tải xong").assertIsDisplayed()
        text("Bấm Cài đặt khi TV hỏi.\nTV sẽ về màn chính khoảng 15 giây.").assertIsDisplayed()
        shot("updating-ready")
    }

    @Test
    fun lockedScreenOnlyOffersTheParentUnlock() {
        show { LockedScreen(actions::add) }
        text("Bố mẹ tạm khoá TV rồi").assertIsDisplayed()
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        screen().assertColor(10, 10, 0x0F0E2B)
        shot("status-locked")
        text("Bố mẹ mở khoá").assertIsFocused().performClick()
        assertEquals(listOf<TvAction>(TvAction.OpenParentCode), actions)
    }

    // Dải báo nằm trên phim đang chiếu: ngoài tấm thẻ phải trong suốt.
    private fun banner(minutes: Int) = show {
        Box(Modifier.size(1280.dp, 720.dp).background(Color(0xFF5B6B7F))) { WarningBanner(minutes) }
    }

    @Test
    fun fiveMinuteBannerSitsAtTheBottomOverTheFilm() {
        banner(5)
        text("Còn 5 phút nữa!").assertIsDisplayed()
        text("Tàu vũ trụ sắp về nhà rồi.").assertIsDisplayed()
        screen().run {
            assertColor(640, 300, 0x5B6B7F)
            assertColor(640, 503, 0xFFD23F) // viền trên của thẻ
            assertColor(193, 590, 0xFFD23F) // viền trái
            assertColor(1000, 590, 0x17163A)
            assertColor(640, 700, 0x5B6B7F)
        }
        shot("status-05-five-minutes")
    }

    @Test
    fun oneMinuteBannerSaysGoodbye() {
        banner(1)
        text("Còn 1 phút thôi!").assertIsDisplayed()
        text("Mình chào tạm biệt nhé.").assertIsDisplayed()
        shot("status-06-one-minute")
    }

    @Test
    fun bannerTakesNoFocusAndNoClicks() {
        banner(5)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused)).assertCountEquals(0)
        compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus)).assertCountEquals(0)
    }
}

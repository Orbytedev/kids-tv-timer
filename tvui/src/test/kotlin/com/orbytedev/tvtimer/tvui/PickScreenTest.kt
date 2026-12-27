package com.orbytedev.tvtimer.tvui

import android.graphics.Bitmap
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.tvui.screen.PickScreen
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val URL = "http://192.168.1.20:8080"
private const val DENIED = "Bố mẹ bảo chưa được, lát nữa mình thử lại nhé"

private val Kids = listOf(
    KidCard(ChildId.CHI, "Chị", minutesLeft = 45, litStars = 3, totalStars = 4),
    KidCard(ChildId.EM, "Em", minutesLeft = 15, litStars = 1, totalStars = 2),
)

/** Khung 1280×720 px, nên 1 đơn vị của mockup = 1 px trong ảnh chụp. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-land-television-mdpi")
class PickScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = mutableListOf<TvAction>()
    private var screen by mutableStateOf(TvScreen.Pick(Kids, URL))

    private fun show(initial: TvScreen.Pick = TvScreen.Pick(Kids, URL)) {
        screen = initial
        compose.setContent { TvTheme { PickScreen(screen, onAction = { actions += it }) } }
        compose.waitForIdle()
    }

    // Key là value class nên không dùng được vararg.
    private fun press(keys: List<Key>) {
        for (key in keys) {
            compose.onRoot().performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
    }

    private fun node(text: String) = compose.onNodeWithText(text)

    // Từ thẻ Chị: chọn Chị, sang Em chọn Em.
    private fun pickBoth() = press(listOf(Key.DirectionCenter, Key.DirectionRight, Key.DirectionCenter))

    @Test
    fun opensWithFocusOnTheFirstKidAndNobodyPicked() {
        show()
        node("Ai đang xem nào?").assertExists()
        node("Chị").assertIsFocused().assertIsOff()
        node("Em").assertIsOff()
        node("Bố mẹ").assertIsOff()
        node("Chọn bạn đã nhé").assertIsNotEnabled()
        node("Còn 45 phút").assertExists()
        node("Còn 15 phút").assertExists()
    }

    // Focus được đặt ngay khi mở: viền vàng phải hiện luôn, không đợi bấm phím.
    @Test
    fun theFocusRingShowsAsSoonAsTheScreenOpens() {
        show()
        assertEquals(0xFFFFD23F.toInt(), bitmap().getPixel(325, 111))
    }

    @Test
    fun theButtonDoesNothingUntilSomeoneIsPicked() {
        show()
        press(listOf(Key.DirectionDown))
        node("Chọn bạn đã nhé").assertIsFocused()
        press(listOf(Key.DirectionCenter))
        assertEquals(emptyList<TvAction>(), actions)
    }

    @Test
    fun onePickedKidStartsAlone() {
        show()
        press(listOf(Key.DirectionCenter))
        node("Chị").assertIsOn()
        press(listOf(Key.DirectionDown))
        node("Xem thôi!").assertIsFocused().assertIsEnabled()
        press(listOf(Key.DirectionCenter))
        assertEquals(listOf<TvAction>(TvAction.Start(setOf(ChildId.CHI))), actions)
    }

    @Test
    fun bothKidsStartTogether() {
        show()
        pickBoth()
        press(listOf(Key.DirectionDown))
        node("Hai chị em cùng xem!").assertIsFocused()
        press(listOf(Key.DirectionCenter))
        assertEquals(listOf<TvAction>(TvAction.Start(setOf(ChildId.CHI, ChildId.EM))), actions)
    }

    @Test
    fun pressingAPickedKidAgainUnpicksThem() {
        show()
        press(listOf(Key.DirectionCenter, Key.DirectionCenter))
        node("Chị").assertIsOff()
        node("Chọn bạn đã nhé").assertIsNotEnabled()
    }

    @Test
    fun parentUnpicksTheKidsAndAsksForTheCode() {
        show()
        pickBoth()
        press(listOf(Key.DirectionRight, Key.DirectionCenter))
        node("Bố mẹ").assertIsOn()
        node("Chị").assertIsOff()
        node("Em").assertIsOff()
        press(listOf(Key.DirectionDown))
        node("Nhập mã bố mẹ").assertIsFocused()
        press(listOf(Key.DirectionCenter))
        assertEquals(listOf<TvAction>(TvAction.OpenParentCode), actions)
    }

    @Test
    fun pickingAKidUnpicksTheParent() {
        show()
        press(listOf(Key.DirectionRight, Key.DirectionRight, Key.DirectionCenter, Key.DirectionLeft, Key.DirectionCenter))
        node("Bố mẹ").assertIsOff()
        node("Em").assertIsOn()
        node("Xem thôi!").assertExists()
    }

    @Test
    fun everyItemIsReachableWithTheDpad() {
        show()
        press(listOf(Key.DirectionRight))
        node("Em").assertIsFocused()
        press(listOf(Key.DirectionRight))
        node("Bố mẹ").assertIsFocused()
        press(listOf(Key.DirectionDown))
        node("Chọn bạn đã nhé").assertIsFocused()
        press(listOf(Key.DirectionUp, Key.DirectionLeft, Key.DirectionLeft))
        node("Chị").assertIsFocused()
    }

    @Test
    fun backDoesNothing() {
        show()
        press(listOf(Key.DirectionCenter, Key.Back))
        node("Chị").assertIsFocused().assertIsOn()
        assertEquals(emptyList<TvAction>(), actions)
    }

    // Ví dụ bấm chuột làm mất focus: khi đó phím Back đi thẳng tới Activity.
    @Test
    fun backDoesNotLeaveTheScreenWithoutFocus() {
        var left = false
        lateinit var focus: FocusManager
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            focus = LocalFocusManager.current
            dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            // Đăng ký trước màn hình, nên chỉ chạy khi màn hình không giữ phím Back.
            remember {
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() { left = true }
                }.also { dispatcher.addCallback(it) }
            }
            TvTheme { PickScreen(screen, onAction = { actions += it }) }
        }
        compose.runOnIdle { focus.clearFocus(force = true) }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(false, left) }
    }

    @Test
    fun noKidsDoesNotCrash() {
        show(TvScreen.Pick(emptyList(), URL))
        node("Bố mẹ").assertExists()
    }

    @Test
    fun newMinutesKeepThePickAndTheFocus() {
        show()
        pickBoth()
        screen = screen.copy(kids = Kids.map { it.copy(minutesLeft = it.minutesLeft - 1) })
        compose.waitForIdle()
        node("Còn 44 phút").assertExists()
        node("Chị").assertIsOn()
        node("Em").assertIsOn().assertIsFocused()
    }

    @Test
    fun showsTheAddressWithoutTheScheme() {
        show()
        node("Bố mẹ quét mã\n192.168.1.20:8080").assertExists()
        compose.onNodeWithContentDescription("Mã QR").assertExists()
        node("TV chưa có mạng").assertDoesNotExist()
    }

    @Test
    fun withoutNetworkThereIsNoQrCode() {
        show(TvScreen.Pick(Kids, url = null))
        node("TV chưa có mạng").assertExists()
        compose.onNodeWithContentDescription("Mã QR").assertDoesNotExist()
    }

    @Test
    fun noticeSitsBetweenTheTitleAndTheCards() {
        show(TvScreen.Pick(Kids, URL, notice = DENIED))
        // Khung của chữ còn gồm phần phông thừa ra trên dưới, nên so theo tâm dòng.
        fun centerY(text: String) = node(text).getBoundsInRoot().let { (it.top + it.bottom).value / 2 }
        val notice = centerY(DENIED)
        assertTrue(notice > centerY("Ai đang xem nào?") + 40)
        // Viền focus nhô lên khỏi thẻ khoảng 15: không được đè lên dòng báo (cao 31).
        assertTrue(notice + 16 <= node("Chị").getBoundsInRoot().top.value - 14)
        // Màn hình vẫn đủ chỗ cho nút.
        assertTrue(node("Chọn bạn đã nhé").getBoundsInRoot().bottom.value <= 720f)
        shot("pick-notice")
    }

    private fun bitmap(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    // Điện thoại đọc được mã từ ảnh chụp cả màn hình.
    private fun decodeQr(image: Bitmap): String {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val source = RGBLuminanceSource(image.width, image.height, pixels)
        return QRCodeReader()
            .decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true))
            .text
    }

    @Test
    fun theQrCodeInTheScreenshotCanBeScanned() {
        show()
        val image = bitmap()
        assertEquals(1280, image.width)
        assertEquals(720, image.height)
        assertEquals(URL, decodeQr(image))
    }

    // "http://192.168.100.200:8080" dài hơn: ô của mã vẫn phải to 3 px như với địa chỉ ngắn.
    @Test
    fun aLongAddressKeepsTheQrCodeBig() {
        val long = "http://192.168.100.200:8080"
        show(TvScreen.Pick(Kids, long))
        val image = bitmap()
        assertEquals(long, decodeQr(image))
        // Ô tối đầu và cuối bên trong khung 92×92 ở góc (1152, 604), bỏ qua 5 px mép bo tròn.
        val dark = (1157..1238).filter { x -> (609..690).any { y -> image.getPixel(x, y) == 0xFF17163A.toInt() } }
        assertTrue(dark.last() - dark.first() + 1 >= 75)
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test
    fun screenshotOnePicked() {
        show()
        press(listOf(Key.DirectionCenter))
        shot("pick-one")
    }

    @Test
    fun screenshotBothPicked() {
        show()
        pickBoth()
        press(listOf(Key.DirectionDown))
        shot("pick-both")
    }

    @Test
    fun screenshotNoNetwork() {
        show(TvScreen.Pick(Kids, url = null))
        shot("pick-no-network")
    }
}

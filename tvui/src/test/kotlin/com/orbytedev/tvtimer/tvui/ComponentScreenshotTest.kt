package com.orbytedev.tvtimer.tvui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.orbytedev.tvtimer.tvui.component.PickCard
import com.orbytedev.tvtimer.tvui.component.PillButton
import com.orbytedev.tvtimer.tvui.component.SpaceBackground
import com.orbytedev.tvtimer.tvui.component.StarRow
import com.orbytedev.tvtimer.tvui.theme.TvTheme
import com.orbytedev.tvtimer.tvui.theme.TvText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** Màn hình giả lập là TV 1080p (960×540 dp), nên 1 đơn vị của mockup = 1,5 px. */
private const val PX = 1.5f

private val TvBg = Color(0xFF17163A)
private val Card = Color(0xFF2A2866)
private val CardSelected = Color(0xFF4A3F8F)
private val CardBorder = Color(0xFF3B3885)
private val Yellow = Color(0xFFFFD23F)
private val StarOff = Color(0xFF77739F)
private val SecondaryBorder = Color(0xFF6A66B5)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ComponentScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var inputMode: InputModeManager

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            inputMode = LocalInputModeManager.current
            TvTheme { Box(Modifier.size(1280.dp, 720.dp).background(TvBg)) { content() } }
        }
    }

    private fun screen(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    /** [x], [y] tính theo đơn vị của mockup. */
    private fun Bitmap.assertColor(x: Float, y: Float, expected: Color) {
        val actual = getPixel((x * PX).roundToInt(), (y * PX).roundToInt())
        val want = expected.toArgb()
        val close = listOf(16, 8, 0).all { abs((actual shr it and 0xFF) - (want shr it and 0xFF)) <= 6 }
        if (!close) assertEquals("màu tại ($x, $y)", "#%08X".format(want), "#%08X".format(actual))
    }

    /** Remote TV không phải màn chạm: phải ở chế độ phím thì mới nhận focus. */
    private fun focus(tag: String) {
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag(tag).assertIsFocused()
    }

    // Thẻ 200×200 đặt tại (100, 100).
    private fun showCard(selected: Boolean, focused: Boolean): Bitmap {
        show {
            PickCard(selected, onClick = {}, Modifier.offset(100.dp, 100.dp).size(200.dp).testTag("card")) {}
        }
        if (focused) focus("card")
        return screen()
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test
    fun themeMakesTheScreen1280UnitsWide() {
        show { Box(Modifier.size(640.dp, 360.dp).testTag("half")) }
        val image = compose.onNodeWithTag("half").captureToImage()
        assertEquals(960, image.width)
        assertEquals(540, image.height)
    }

    // Baloo 2 tự cao 1,6 lần cỡ chữ; mockup dùng dòng cao 1,2.
    @Test
    fun textLinesAreAsTightAsTheMockup() {
        show {
            Column {
                TvText("Ai đang xem nào?", 60, Modifier.testTag("one"))
                TvText("Ai đang\nxem nào?", 60, Modifier.testTag("two"))
            }
        }
        for ((tag, expected) in listOf("one" to 72f, "two" to 144f)) {
            val bounds = compose.onNodeWithTag(tag).getBoundsInRoot()
            assertEquals(expected, (bounds.bottom - bounds.top).value, 1f)
        }
    }

    @Test
    fun normalCard() {
        val s = showCard(selected = false, focused = false)
        s.assertColor(200f, 104f, CardBorder)
        s.assertColor(200f, 200f, Card)
        s.assertColor(200f, 90f, TvBg)
        shot("card-normal")
    }

    @Test
    fun selectedCardHasYellowBorderAndCheckButNoFocusRing() {
        val s = showCard(selected = true, focused = false)
        s.assertColor(200f, 104f, Yellow)
        s.assertColor(200f, 200f, CardSelected)
        s.assertColor(264f, 114f, Yellow) // nền tròn của dấu ✓ ở góc trên phải
        s.assertColor(200f, 90f, TvBg)
        shot("card-selected")
    }

    // Phóng 1,05 quanh tâm (200, 200): cạnh trên ở 95, viền focus 8 nằm cách 6, tức y ≈ 80..89.
    @Test
    fun focusedCardHasSecondRingOutside() {
        val s = showCard(selected = false, focused = true)
        s.assertColor(200f, 84.5f, Yellow)
        s.assertColor(200f, 92f, TvBg)
        s.assertColor(200f, 99f, CardBorder)
        shot("card-focused")
    }

    @Test
    fun selectedAndFocusedCardShowsBothRings() {
        val s = showCard(selected = true, focused = true)
        s.assertColor(200f, 84.5f, Yellow)
        s.assertColor(200f, 92f, TvBg)
        s.assertColor(200f, 99f, Yellow)
        s.assertColor(200f, 200f, CardSelected)
        shot("card-selected-focused")
    }

    // Sao rộng 40, cách nhau 6, nên tâm sao thứ i nằm ở 20 + 46 × i.
    private fun Bitmap.assertStars(expected: List<Color>) =
        expected.forEachIndexed { i, color -> assertColor(100f + 20f + 46f * i, 100f + 22f, color) }

    @Test
    fun threeOfFourStars() {
        show { StarRow(3, 4, Modifier.offset(100.dp, 100.dp)) }
        screen().assertStars(listOf(Yellow, Yellow, Yellow, StarOff))
        compose.onNodeWithContentDescription("Còn 3 ngôi sao trên 4").assertExists()
        shot("stars-3-of-4")
    }

    @Test
    fun zeroOfTwoStars() {
        show { StarRow(0, 2, Modifier.offset(100.dp, 100.dp)) }
        screen().assertStars(listOf(StarOff, StarOff))
        shot("stars-0-of-2")
    }

    @Test
    fun eightStarsShrinkToFitACard() {
        show { Box(Modifier.width(270.dp)) { StarRow(8, 8, Modifier.testTag("stars")) } }
        val bounds = compose.onNodeWithTag("stars").getBoundsInRoot()
        assertEquals(270f, (bounds.right - bounds.left).value, 1f)
        shot("stars-8-of-8")
    }

    @Test
    fun primaryButtonIsYellowAndClickable() {
        var clicks = 0
        show {
            PillButton("Xem thôi!", primary = true, onClick = { clicks++ },
                Modifier.offset(100.dp, 100.dp).size(420.dp, 88.dp).testTag("button"))
        }
        screen().assertColor(130f, 144f, Yellow)
        compose.onNodeWithTag("button").performClick()
        assertEquals(1, clicks)
        shot("button-primary")
    }

    @Test
    fun secondaryButtonHasOutlineOnly() {
        show {
            PillButton("Bố mẹ mở khoá", primary = false, onClick = {},
                Modifier.offset(100.dp, 100.dp).size(420.dp, 84.dp))
        }
        val s = screen()
        s.assertColor(310f, 103f, SecondaryBorder)
        s.assertColor(130f, 142f, TvBg)
        shot("button-secondary")
    }

    @Test
    fun focusedButtonHasRingOutside() {
        show {
            PillButton("Xem thôi!", primary = true, onClick = {},
                Modifier.offset(100.dp, 100.dp).size(400.dp, 80.dp).testTag("button"))
        }
        focus("button")
        // Cạnh trên sau khi phóng là 98; viền nằm ở y ≈ 83..92.
        screen().assertColor(300f, 87.5f, Yellow)
        shot("button-focused")
    }

    @Test
    fun disabledButtonIgnoresClicks() {
        var clicks = 0
        show {
            PillButton("Chọn bạn đã nhé", primary = true, onClick = { clicks++ },
                Modifier.offset(100.dp, 100.dp).size(420.dp, 88.dp).testTag("button"), enabled = false)
        }
        screen().assertColor(130f, 144f, CardBorder)
        compose.onNodeWithTag("button").assertIsNotEnabled().performClick()
        assertEquals(0, clicks)
    }

    // "Chọn bạn đã nhé": nút tắt nhưng remote vẫn phải đứng được trên đó.
    @Test
    fun disabledButtonCanStillTakeFocus() {
        show {
            PillButton("Chọn bạn đã nhé", primary = true, onClick = {},
                Modifier.offset(100.dp, 100.dp).size(400.dp, 80.dp).testTag("button"), enabled = false)
        }
        focus("button")
        screen().assertColor(300f, 87.5f, Yellow)
        compose.onNodeWithTag("button").assertIsNotEnabled()
    }

    @Test
    fun buttonKeepsFocusWhenItBecomesDisabled() {
        var enabled by mutableStateOf(true)
        show {
            PillButton("Xem thôi!", primary = true, onClick = {},
                Modifier.offset(100.dp, 100.dp).size(400.dp, 80.dp).testTag("button"), enabled = enabled)
        }
        focus("button")
        enabled = false
        compose.waitForIdle()
        compose.onNodeWithTag("button").assertIsFocused()
    }

    // Đầu nét dài của dấu ✓ chạm mép phải của thẻ, đúng chỗ viền focus đi qua.
    @Test
    fun focusRingStaysUnderTheCheckBadge() {
        showCard(selected = true, focused = true).assertColor(303f, 102.5f, TvBg)
    }

    @Test
    fun checkBadgeStaysTopRightOnAContentSizedCard() {
        show {
            PickCard(selected = true, onClick = {}, Modifier.offset(100.dp, 100.dp)) { Box(Modifier.size(140.dp)) }
        }
        screen().assertColor(264f, 114f, Yellow)
    }

    @Test
    fun spaceBackground() {
        show { SpaceBackground() }
        val s = screen()
        s.assertColor(600f, 360f, TvBg)
        s.assertColor(1180f, 45f, Color(0xFFB9B4F0)) // hành tinh, phía trên vành đai
        shot("space-background")
    }

    // Vẽ hình ở đúng cỡ viewport rồi soi vài điểm đặc trưng của SVG gốc.
    private fun drawable(id: Int, width: Int, height: Int): Bitmap {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        context.getDrawable(id)!!.apply { setBounds(0, 0, width, height) }.draw(Canvas(bitmap))
        return bitmap
    }

    private fun Bitmap.assertPixel(x: Int, y: Int, rgb: Long) =
        assertEquals("màu tại ($x, $y)", "#%08X".format(0xFF000000 or rgb), "#%08X".format(getPixel(x, y)))

    @Test
    fun drawablesKeepTheMockupColours() {
        drawable(R.drawable.ic_rabbit, 200, 200).run {
            assertPixel(20, 100, 0xFFD6EA)
            assertPixel(136, 76, 0xC2397A) // nơ
            assertPixel(78, 112, 0x241F45) // mắt
        }
        drawable(R.drawable.ic_dino, 200, 200).run {
            assertPixel(20, 100, 0xCDE9FF)
            assertPixel(100, 90, 0x5CC98B)
            assertPixel(100, 50, 0xFFB443)
        }
        drawable(R.drawable.ic_rabbit_sleep, 420, 300).run {
            assertPixel(210, 175, 0xFFF8EC) // mặt thỏ đè lên mặt trăng
            assertPixel(50, 280, 0xB9B4F0)
        }
        drawable(R.drawable.ic_dino_sleep, 420, 300).run {
            assertPixel(210, 110, 0x5CC98B)
            assertPixel(50, 280, 0xB9B4F0)
        }
        drawable(R.drawable.ic_rocket, 120, 120).run {
            assertPixel(10, 60, 0x4A3F8F)
            assertPixel(60, 46, 0x6EC6FF)
        }
        drawable(R.drawable.ic_home, 120, 120).run {
            assertPixel(10, 60, 0xB9B4F0)
            assertPixel(40, 80, 0x241F45)
        }
        drawable(R.drawable.ic_planet, 148, 100).run {
            assertPixel(74, 30, 0xB9B4F0)
        }
    }
}

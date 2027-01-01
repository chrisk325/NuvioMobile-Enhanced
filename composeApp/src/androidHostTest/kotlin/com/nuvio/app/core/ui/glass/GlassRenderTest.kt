package com.nuvio.app.core.ui.glass

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the glass for real, which is the only way to know that its shaders are right. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h400dp-mdpi")
class GlassRenderTest {
    @get:Rule
    val compose = createComposeRule()

    private val pane = RoundedCornerShape(20.dp)
    private var page by mutableStateOf(Color.Red)
    private var pagesDrawn = 0

    @AfterTest
    fun reset() {
        GlassTuning.current = GlassTuning.Default
    }

    private fun show(glass: @Composable BoxScope.(NuvioBackdrop) -> Unit) = compose.setContent {
        Box(Modifier.size(400.dp)) {
            val backdrop = rememberNuvioBackdrop()
            Box(
                Modifier.matchParentSize().nuvioBackdropSource(backdrop).drawBehind {
                    pagesDrawn++
                    drawRect(page)
                },
            )
            glass(backdrop)
        }
    }

    private fun colorAt(x: Int, y: Int): Int {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).getPixel(x, y)
    }

    private fun assertClose(expected: Color, x: Int, y: Int) {
        val seen = Color(colorAt(x, y))
        val apart = maxOf(
            abs(seen.red - expected.red),
            abs(seen.green - expected.green),
            abs(seen.blue - expected.blue),
        )
        assertTrue(apart < 0.03f, "expected $expected at $x, $y but saw $seen")
    }

    private fun look(shape: Shape = pane) = GlassLook(
        shape = shape,
        blurRadius = 16.dp,
        tint = Color.Black.copy(alpha = 0.5f),
        bendDepth = 16.dp,
        bend = 24.dp,
        light = 1f,
        shadow = 1f,
    )

    @Test
    fun aPaneShowsWhatIsBehindItAndFollowsIt() {
        show { Box(Modifier.offset(50.dp, 50.dp).size(200.dp, 120.dp).glassPane(it, look())) }
        assertClose(Color(0.5f, 0f, 0f), 150, 110)
        page = Color.Blue
        assertClose(Color(0f, 0f, 0.5f), 150, 110)
    }

    @Test
    fun whatHappensOnThePaneLeavesThePageAlone() {
        var onGlass by mutableIntStateOf(0)
        show {
            Box(Modifier.size(200.dp, 120.dp).glassPane(it, look())) {
                Box(Modifier.size(20.dp).background(if (onGlass % 2 == 0) Color.White else Color.Gray))
            }
        }
        colorAt(100, 60)
        val before = pagesDrawn
        repeat(5) {
            onGlass++
            colorAt(100, 60)
        }
        assertEquals(before, pagesDrawn)
    }

    @Test
    fun everyKindOfGlassCanBeDrawnAtEveryQuality() {
        val bar = LiquidBarShape(open = 1f, bridge = 1f, cornerRadiusPercent = 50, mirrored = true)
        show { backdrop ->
            val capture = rememberSteadyNuvioBackdrop()
            val everything = look(bar).copy(prism = true, domed = true, rim = 1f, bendsPastMiddle = true)
            Box(Modifier.offset(20.dp, 20.dp).size(320.dp, 64.dp).glassPane(backdrop, { everything }, capture = capture))
            val lens = look().copy(blurRadius = 0.dp, domed = true, innerShadow = 1f, tint = Color.Transparent)
            Box(
                Modifier.offset(40.dp, 24.dp).size(70.dp, 56.dp).glassPane(
                    backdrop = rememberStackedBackdrop(backdrop, capture) { false },
                    look = { lens },
                    zoom = { ScaleFactor(1.1f, 1.1f) },
                ),
            )
            Box(Modifier.offset(20.dp, 120.dp).size(200.dp, 60.dp).glassPane(backdrop, look().copy(opacity = 0.5f)))
            Box(Modifier.offset(20.dp, 200.dp).size(200.dp, 60.dp).glassPane(backdrop, look().copy(bend = 0.dp, light = 0f)))
        }
        for (quality in GlassQuality.entries) {
            GlassTuning.current = GlassTuning(quality = quality, rainbow = 1f, blur = 1.5f, shadow = 2f)
            assertTrue(Color(colorAt(120, 150)).red > 0.2f)
        }
    }

    @Test
    fun glassOverAPictureIsBlurredOnceAndStillGlass() {
        compose.setContent {
            Box(Modifier.size(400.dp)) {
                val backdrop = rememberSoftNuvioBackdrop()
                Box(Modifier.matchParentSize().nuvioBackdropSource(backdrop).background(Color.Red))
                BakedPageGlass(
                    source = backdrop,
                    size = IntSize(400, 400),
                    current = GlassPainting(key = "red") { drawRect(Color.Red) },
                    previous = null,
                    blurRadius = 10.dp,
                    progress = { 1f },
                )
                Box(
                    Modifier.offset(50.dp, 50.dp).size(200.dp, 60.dp)
                        .liquidGlassButton(backdrop, pane, tint = Color.Black.copy(alpha = 0.5f)),
                )
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) { abs(Color(colorAt(150, 80)).red - 0.5f) < 0.03f }
    }
}

package com.nuvio.app.core.ui.glass

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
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

    @Test
    fun glassWithoutABlurIsNoBrighterThanWhatIsBehindIt() {
        compose.setContent {
            Box(Modifier.size(400.dp)) {
                val backdrop = rememberSoftNuvioBackdrop()
                Box(Modifier.matchParentSize().nuvioBackdropSource(backdrop).background(Color.Red))
                Box(
                    Modifier.offset(50.dp, 50.dp).size(200.dp, 60.dp)
                        .liquidGlassButton(backdrop, pane, tint = Color.Black.copy(alpha = 0.5f)),
                )
            }
        }
        assertClose(Color(0.5f, 0f, 0f), 150, 80)
    }

    /** Two circles on a gradient, sharp enough for a blur to show. */
    private fun DrawScope.drawArtwork() {
        pagesDrawn++
        drawRect(Brush.linearGradient(listOf(Color(0xFF1B3B6F), Color(0xFFB8552F), Color(0xFF2A7A55))))
        drawCircle(Color.Yellow, size.minDimension * 0.2f, Offset(size.width * 0.3f, size.height * 0.3f))
        drawCircle(Color.Cyan, size.minDimension * 0.15f, Offset(size.width * 0.9f, size.height * 0.7f))
    }

    /** Draws [platform] on the left and [own] on the right, with room around each for what goes past their edges. */
    private fun assertLookTheSame(platform: Modifier, own: Modifier) {
        compose.setContent {
            Row(Modifier.size(400.dp).background(Color.Black)) {
                for (blur in listOf(platform, own)) {
                    Box(Modifier.size(200.dp, 400.dp).clipToBounds().padding(40.dp, 60.dp)) {
                        Box(Modifier.fillMaxSize().then(blur).graphicsLayer().drawBehind { drawArtwork() })
                    }
                }
            }
        }
        compose.waitForIdle()
        val image = compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        var apart = 0L
        for (y in 0 until 400) for (x in 0 until 200) {
            val a = image.getPixel(x, y)
            val b = image.getPixel(x + 200, y)
            for (shift in listOf(0, 8, 16)) apart += abs((a ushr shift and 255) - (b ushr shift and 255))
        }
        val mean = apart / (200f * 400f * 3f)
        assertTrue(mean < 1f, "$mean apart on average")
    }

    @Test
    fun aBlurredPictureLooksLikeThePlatformsOwn() = assertLookTheSame(Modifier.blur(18.dp), Modifier.softened(18.dp))

    @Test
    fun aBlurThatSpreadsLooksLikeThePlatformsOwn() = assertLookTheSame(
        Modifier.blur(30.dp, 9.dp, BlurredEdgeTreatment.Unbounded),
        Modifier.softened(30.dp, 9.dp, spreads = true),
    )

    @Test
    fun aPageGoingOutOfFocusLooksAsWithALayer() {
        val own = object : Softness {
            override fun DrawScope.radius() = Size(54f, 54f)
            override fun DrawScope.alpha() = 0.6f
        }
        assertLookTheSame(
            Modifier.graphicsLayer {
                alpha = 0.6f
                renderEffect = BlurEffect(54f, 54f, TileMode.Clamp)
            },
            Modifier.softened(own),
        )
    }

    @Test
    fun aBlurThatChangesDoesNotDrawWhatIsBlurredAgain() {
        var radius by mutableFloatStateOf(10f)
        compose.setContent {
            val changing = remember {
                object : Softness {
                    override fun DrawScope.radius() = Size(radius, radius)
                }
            }
            Box(Modifier.size(200.dp).softened(changing).graphicsLayer().drawBehind { drawArtwork() })
        }
        colorAt(10, 10)
        val before = pagesDrawn
        val sharp = colorAt(60, 102)
        repeat(4) {
            radius += 12f
            compose.waitForIdle()
        }
        assertTrue(colorAt(60, 102) != sharp, "the blur did not change")
        assertEquals(before, pagesDrawn)
    }
}

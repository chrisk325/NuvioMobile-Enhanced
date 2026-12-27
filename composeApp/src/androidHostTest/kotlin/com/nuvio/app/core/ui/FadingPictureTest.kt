package com.nuvio.app.core.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class FadingPictureTest {
    @get:Rule
    val compose = createComposeRule()

    private val shade = Brush.verticalGradient(0.3f to Color.Transparent, 0.8f to Color.Black.copy(alpha = 0.4f))
    private val mask = Brush.verticalGradient(0.45f to Color.Black, 0.9f to Color.Transparent)

    /** What the picture looks like with all of it blended in one layer. */
    private fun Modifier.fadedAsAWhole(): Modifier = graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithContent {
        drawContent()
        drawRect(shade)
        drawRect(mask, blendMode = BlendMode.DstIn)
    }

    @Test
    fun blendingOnlyTheFadingPartLooksTheSame() {
        val inParts = mutableStateOf(false)
        val opacity = mutableStateOf(1f)
        compose.setContent {
            Box(Modifier.size(200.dp, 353.dp).background(Color(0xFF6B4A3A)).testTag("page")) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (inParts.value) {
                                Modifier.fadeOutBelow(fadeFrom = 0.45f, fadeTo = 0.9f, shade = shade, shadeFrom = 0.3f) { mask }
                            } else {
                                Modifier.fadedAsAWhole()
                            },
                        )
                        .graphicsLayer { alpha = opacity.value }
                        .drawBehind {
                            repeat(35) { band ->
                                drawRect(
                                    color = if (band % 2 == 0) Color(0xFFE8C170) else Color(0xFF2F6FA8),
                                    topLeft = Offset(0f, band * 11f),
                                    size = Size(size.width, 11f),
                                )
                            }
                        },
                )
            }
        }

        // Half see-through too, as while one title dissolves into the next.
        listOf(1f, 0.5f).forEach { alpha ->
            opacity.value = alpha
            inParts.value = false
            val whole = pagePixels()
            inParts.value = true
            val parts = pagePixels()
            val difference = whole.indices.maxOf { index -> colorDistance(whole[index], parts[index]) }
            // A step or two of rounding, which no one can see.
            assertTrue(difference <= 2, "opacity $alpha: off by $difference of 255")
        }
    }

    private fun colorDistance(a: Int, b: Int): Int =
        listOf(0, 8, 16, 24).maxOf { shift -> abs(((a ushr shift) and 0xFF) - ((b ushr shift) and 0xFF)) }

    private fun pagePixels(): IntArray {
        val bitmap = compose.onNodeWithTag("page").captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)
        return IntArray(bitmap.width * bitmap.height).also { pixels ->
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }
}

package com.nuvio.app.features.details

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.asImageBitmap
import com.nuvio.app.features.details.glass.artworkAccent
import com.nuvio.app.features.details.glass.prominentColor
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ArtworkAccentTest {

    /** A picture whose upper [share] is [top] and the rest [bottom]. */
    private fun artwork(share: Float, top: Int, bottom: Int) =
        Bitmap.createBitmap(120, 100, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) {
                for (x in 0 until width) setPixel(x, y, if (y < height * share) top else bottom)
            }
        }.asImageBitmap()

    @Test
    fun `a pale sky doesn't outweigh the colour of the picture under it`() {
        val sky = AndroidColor.rgb(170, 200, 215)
        val desert = AndroidColor.rgb(170, 105, 40)

        val accent = assertNotNull(artworkAccent(assertNotNull(artwork(0.6f, sky, desert).prominentColor())))

        assertTrue(accent.red > accent.green && accent.green > accent.blue, "$accent")
    }

    @Test
    fun `a grey picture has no colour to give`() {
        assertNull(artwork(0.5f, AndroidColor.rgb(40, 40, 42), AndroidColor.rgb(200, 200, 203)).prominentColor())
    }
}

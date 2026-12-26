package com.nuvio.app.core.ui.glass

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StillLiquidGlassTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun glassKeepsItsPictureWhileItMovesAndTakesInItsPlaceAtRest() {
        val y = mutableIntStateOf(0)
        lateinit var still: StillBackdrop
        var placedAt = 0f

        compose.setContent {
            val backdrop = rememberNuvioBackdrop()
            still = remember(backdrop) { StillBackdrop(backdrop) }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.matchParentSize().nuvioBackdropSource(backdrop))
                Box(
                    Modifier
                        .offset { IntOffset(0, y.intValue) }
                        .size(40.dp)
                        .onGloballyPositioned { placedAt = it.positionInRoot().y }
                        .then(StillBackdropPositionElement(still)),
                )
            }
        }
        compose.waitForIdle()
        assertEquals(0f, still.position.y)
        // Kyant's glass would be drawn again for every move otherwise.
        assertFalse(still.isCoordinatesDependent)

        compose.mainClock.autoAdvance = false
        repeat(30) {
            compose.runOnUiThread { y.intValue += 4 }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            assertEquals(0f, still.position.y)
        }
        assertEquals(120f, placedAt)

        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(120f, still.position.y)
    }
}

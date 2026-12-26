package com.nuvio.app.features.home

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.home.components.HomeHeroSection
import com.nuvio.app.features.home.components.heroMeltIntoPage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h844dp")
class HomeHeroScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private val items = List(8) { index ->
        MetaPreview(id = "hero-$index", type = "movie", name = "Hero $index")
    }

    @Test
    fun leavingOutTheHiddenPartOfTheHeroChangesNoPixel() {
        val state = LazyListState()
        val leavesOutHidden = mutableStateOf(false)
        compose.setContent {
            LazyColumn(Modifier.size(200.dp, 400.dp).background(Color(0xFF6B4A3A)).testTag("page"), state) {
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(350.dp)
                            .heroMeltIntoPage {
                                when {
                                    !leavesOutHidden.value -> 0f
                                    state.firstVisibleItemIndex > 0 -> 350f
                                    else -> state.firstVisibleItemScrollOffset.toFloat()
                                }
                            }
                            .drawBehind {
                                repeat(35) { band ->
                                    drawRect(
                                        color = if (band % 2 == 0) Color(0xFFE8C170) else Color(0xFF2F6FA8),
                                        topLeft = Offset(0f, band * size.height / 35f),
                                        size = Size(size.width, size.height / 35f),
                                    )
                                }
                            },
                    )
                }
                items(5) { Box(Modifier.fillMaxWidth().height(200.dp)) }
            }
        }

        var previous: IntArray? = null
        listOf(0, 1, 77, 173, 260, 349, 420).forEach { offset ->
            compose.runOnIdle { runBlocking { state.scrollToItem(0, offset) } }
            leavesOutHidden.value = false
            val whole = pagePixels()
            leavesOutHidden.value = true
            assertContentEquals(whole, pagePixels(), "scrolled by $offset")
            // The hero really is in the picture, so that the comparison means something. The last of
            // it has faded into the page.
            if (offset < 300) assertFalse(previous.contentEquals(whole), "scrolled by $offset")
            previous = whole
        }
    }

    @Test
    fun theHeroMovesOnOnlyOnceThePageRests() {
        val state = LazyListState()
        showHome(state)

        val page = compose.onNodeWithTag("page")
        compose.mainClock.advanceTimeBy(7_000L)
        page.performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -20f)) }
        }
        compose.mainClock.advanceTimeBy(5_000L)
        assertTrue(state.isScrollInProgress)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()

        page.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(4_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
    }

    @Test
    fun theHeroIsKeptButStaysOnItsTitleOutOfSight() {
        val state = LazyListState()
        showHome(state)

        compose.runOnUiThread { runBlocking { state.scrollToItem(6) } }
        compose.mainClock.advanceTimeBy(30_000L)
        compose.onNodeWithText("Hero 0").assertExists()

        compose.runOnUiThread { runBlocking { state.scrollToItem(0) } }
        compose.mainClock.advanceTimeBy(1_000L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(9_000L)
        compose.onNodeWithText("Hero 1").assertIsDisplayed()
    }

    private fun showHome(state: LazyListState) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("page"), state) {
                    item { HomeHeroSection(items = items, listState = state) }
                    items(12) { Box(Modifier.fillMaxWidth().height(300.dp)) }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500L)
        compose.onNodeWithText("Hero 0").assertIsDisplayed()
    }

    private fun pagePixels(): IntArray {
        val bitmap = compose.onNodeWithTag("page").captureToImage().asAndroidBitmap()
            .copy(Bitmap.Config.ARGB_8888, false)
        return IntArray(bitmap.width * bitmap.height).also { pixels ->
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }
}

package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.tmdb.TmdbImage
import com.nuvio.app.features.tmdb.sceneStillUrls
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h360dp-land")
class PauseScenesOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    private var controlsVisible by mutableStateOf(true)
    private var interactions by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var shown by mutableStateOf(false)

    private fun startTimer() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            LaunchedEffect(Unit) {
                runPauseScenesTimer(
                    activity = { PauseActivity(controlsVisible, interactions, busy) },
                    isShown = { shown },
                    onShow = {
                        shown = true
                        controlsVisible = false
                    },
                    onHide = { shown = false },
                )
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun change(block: () -> Unit) {
        compose.runOnUiThread(block)
        compose.mainClock.advanceTimeBy(100)
    }

    @Test
    fun scenesReplaceTheControlsAfterTenSecondsAndStay() {
        startTimer()
        compose.mainClock.advanceTimeBy(9_500)
        assertFalse(shown)
        assertTrue(controlsVisible)
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(shown)
        assertFalse(controlsVisible)
        compose.mainClock.advanceTimeBy(30_000)
        assertTrue(shown)
    }

    @Test
    fun touchingThePlayerRestartsTheTimer() {
        startTimer()
        compose.mainClock.advanceTimeBy(8_000)
        change { interactions += 1 }
        compose.mainClock.advanceTimeBy(8_000)
        assertFalse(shown)
        compose.mainClock.advanceTimeBy(3_000)
        assertTrue(shown)

        change { controlsVisible = true }
        assertFalse(shown)
        compose.mainClock.advanceTimeBy(11_000)
        assertTrue(shown)
        assertFalse(controlsVisible)
    }

    @Test
    fun everyPauseShowsTheScenes() {
        startTimer()
        repeat(3) {
            compose.mainClock.advanceTimeBy(11_000)
            assertTrue(shown)
            // Playing, and paused again right away with the controls up.
            change { busy = true }
            assertFalse(shown)
            change {
                busy = false
                controlsVisible = true
            }
            assertFalse(shown)
        }
    }

    @Test
    fun anOpenPanelHoldsTheScenesBack() {
        startTimer()
        change { busy = true }
        compose.mainClock.advanceTimeBy(30_000)
        assertFalse(shown)
        change { busy = false }
        compose.mainClock.advanceTimeBy(11_000)
        assertTrue(shown)
    }

    @Test
    fun resumeButtonPlaysAndOtherTapsReachThePlayer() {
        var resumed = 0
        var tapped = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().clickable { tapped += 1 }) {
                    PauseScenesOverlay(
                        scenes = emptyList(),
                        fallbackBackdrop = null,
                        sidePadding = 40.dp,
                        onResume = { resumed += 1 },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        PauseMetadataOverlay(
                            title = "Example movie",
                            logo = null,
                            isEpisode = false,
                            seasonNumber = null,
                            episodeNumber = null,
                            episodeTitle = null,
                            pauseDescription = "An example description",
                            providerName = "Example provider",
                            metrics = PlayerLayoutMetrics.fromWidth(800.dp),
                            horizontalSafePadding = 0.dp,
                            overScenes = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNodeWithText("Paused").assertIsDisplayed()
        compose.onNodeWithText("Tap to resume").performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(1 to 0, resumed to tapped)

        compose.mainClock.advanceTimeBy(6_000)
        compose.onNodeWithText("Tap to resume").assertDoesNotExist()
        compose.onNodeWithText("Example movie").assertIsDisplayed()
        compose.onNodeWithText("An example description").assertIsDisplayed()
    }

    @Test
    fun sceneStillsAreTheTextlessBackdrops() {
        val images = listOf(
            TmdbImage(filePath = "/a.jpg"),
            TmdbImage(filePath = "/titled.jpg", iso6391 = "en"),
            TmdbImage(filePath = "/a.jpg"),
            TmdbImage(filePath = null),
            TmdbImage(filePath = "/b.jpg"),
            TmdbImage(filePath = "/c.jpg"),
        )
        assertEquals(
            listOf("https://image.tmdb.org/t/p/w1280/a.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg"),
            images.sceneStillUrls(limit = 2),
        )
    }
}

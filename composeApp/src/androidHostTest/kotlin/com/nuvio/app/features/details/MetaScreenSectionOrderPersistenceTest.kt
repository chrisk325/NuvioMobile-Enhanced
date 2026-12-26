package com.nuvio.app.features.details

import com.nuvio.app.features.details.glass.detailPageBlocks
import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MetaScreenSectionOrderPersistenceTest {

    @BeforeTest
    fun setUp() {
        MetaScreenSettingsStorage.initialize(RuntimeEnvironment.getApplication())
        MetaScreenSettingsStorage.savePayload("")
        MetaScreenSettingsRepository.onProfileChanged()
    }

    private fun shownOn(vararg missing: MetaScreenSectionKey): List<MetaScreenSectionKey> =
        detailPageBlocks(MetaScreenSettingsRepository.uiState.value) { it !in missing }
            .flatMap { block -> block.sections.map { it.key } }

    @Test
    fun `an order arranged on a movie is the one of every other title and survives a restart`() {
        val movieLacks = arrayOf(MetaScreenSectionKey.EPISODES, MetaScreenSectionKey.RATING_MAP)
        val arranged = shownOn(*movieLacks).reversed()

        MetaScreenSettingsRepository.setShownOrder(arranged)
        // Reads everything from storage again, like a new start of the app does.
        MetaScreenSettingsRepository.onProfileChanged()

        assertEquals(arranged, shownOn(*movieLacks))
        assertEquals(arranged, shownOn().filter { it !in movieLacks })
        assertEquals(arranged - MetaScreenSectionKey.CAST, shownOn(*movieLacks, MetaScreenSectionKey.CAST))
    }

    @Test
    fun `an order arranged on a series is kept when a movie is arranged after it`() {
        val series = shownOn()
        val episodesFirst = listOf(MetaScreenSectionKey.EPISODES) + (series - MetaScreenSectionKey.EPISODES)
        MetaScreenSettingsRepository.setShownOrder(episodesFirst)

        val movie = shownOn(MetaScreenSectionKey.EPISODES, MetaScreenSectionKey.RATING_MAP)
        MetaScreenSettingsRepository.setShownOrder(movie.reversed())
        MetaScreenSettingsRepository.onProfileChanged()

        assertEquals(MetaScreenSectionKey.EPISODES, shownOn().first())
        assertEquals(movie.reversed(), shownOn(MetaScreenSectionKey.EPISODES, MetaScreenSectionKey.RATING_MAP))
    }

    @Test
    fun `the classic page is what it was before the glass one, which starts with its sections`() {
        MetaScreenSettingsStorage.savePayload(
            """{"items":[{"key":"CAST","order":0},{"key":"ACTIONS","order":1},{"key":"EPISODES","order":2},""" +
                """{"key":"COMMENTS","enabled":false,"order":3}],"episodeCardStyle":"horizontal","iconActionRow":false}""",
        )
        MetaScreenSettingsRepository.onProfileChanged()

        val glass = MetaScreenSettingsRepository.uiState.value
        assertTrue(glass.glassDesign)
        assertEquals(MetaScreenBackgroundMode.Cinematic, glass.backgroundMode)
        assertEquals(MetaEpisodeCardStyle.Horizontal, glass.episodeCardStyle)
        assertEquals(
            listOf(MetaScreenSectionKey.CAST, MetaScreenSectionKey.ACTIONS, MetaScreenSectionKey.EPISODES, MetaScreenSectionKey.RATING_MAP),
            glass.items.take(4).map { it.key },
        )

        MetaScreenSettingsRepository.setGlassDesign(false)
        MetaScreenSettingsRepository.onProfileChanged()

        val classic = MetaScreenSettingsRepository.uiState.value
        assertFalse(classic.glassDesign)
        assertEquals(MetaScreenBackgroundMode.Normal, classic.backgroundMode)
        assertEquals(MetaEpisodeCardStyle.Horizontal, classic.episodeCardStyle)
        assertFalse(classic.iconActionRow)
        assertEquals(
            listOf(MetaScreenSectionKey.CAST, MetaScreenSectionKey.ACTIONS, MetaScreenSectionKey.EPISODES, MetaScreenSectionKey.COMMENTS),
            classic.items.take(4).map { it.key },
        )
        assertFalse(classic.items.single { it.key == MetaScreenSectionKey.COMMENTS }.enabled)
        assertTrue(classic.items.none { it.key == MetaScreenSectionKey.RATING_MAP })
    }

    @Test
    fun `arranging one design leaves the other as it is`() {
        val glass = shownOn()
        MetaScreenSettingsRepository.setGlassDesign(false)
        MetaScreenSettingsRepository.moveByIndex(0, 3)
        val classic = shownOn()
        MetaScreenSettingsRepository.resetToDefaults()
        MetaScreenSettingsRepository.moveByIndex(0, 3)

        MetaScreenSettingsRepository.setGlassDesign(true)
        MetaScreenSettingsRepository.onProfileChanged()
        assertEquals(glass, shownOn())

        MetaScreenSettingsRepository.setGlassDesign(false)
        assertEquals(classic, shownOn())
    }

    @Test
    fun `a section switched off is off on every title but can be switched on again where it was`() {
        val before = shownOn()
        MetaScreenSettingsRepository.setEnabled(MetaScreenSectionKey.CAST, false)
        MetaScreenSettingsRepository.onProfileChanged()
        assertEquals(before - MetaScreenSectionKey.CAST, shownOn())

        // The page is arranged with what is switched off among the rest.
        val arranged = detailPageBlocks(MetaScreenSettingsRepository.uiState.value, includeDisabled = true) { true }
            .flatMap { block -> block.sections.map { it.key } }
        assertEquals(before, arranged)

        MetaScreenSettingsRepository.setShownOrder(arranged.reversed())
        MetaScreenSettingsRepository.setEnabled(MetaScreenSectionKey.CAST, true)
        MetaScreenSettingsRepository.onProfileChanged()
        assertEquals(before.reversed(), shownOn())
    }
}

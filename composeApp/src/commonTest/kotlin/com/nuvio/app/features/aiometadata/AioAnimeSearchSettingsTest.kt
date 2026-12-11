package com.nuvio.app.features.aiometadata

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class AioAnimeSearchSettingsTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun legacyAnimeSearchSeedsBothTypes() {
        val saved = json.decodeFromString(AioMetadataSettings.serializer(), """{"animeSearch":"KITSU"}""")
        assertEquals(AioAnimeSearchProvider.KITSU, saved.animeSeriesSearchProvider)
        assertEquals(AioAnimeSearchProvider.KITSU, saved.animeMovieSearchProvider)

        val split = saved.copy(animeSeriesSearch = AioAnimeSearchProvider.SIMKL)
        assertEquals(AioAnimeSearchProvider.SIMKL, split.animeSeriesSearchProvider)
        assertEquals(AioAnimeSearchProvider.KITSU, split.animeMovieSearchProvider)
    }

    @Test
    fun animeSearchHasSeriesAndMovieCatalogs() {
        val ids = AioMetadataAddon.catalogs(AioMetadataSettings()).map { it.id }
        assertTrue(AioCatalogs.SEARCH_ANIME_SERIES in ids)
        assertTrue(AioCatalogs.SEARCH_ANIME_MOVIE in ids)
        assertFalse(AioCatalogs.SEARCH_ANIME in ids)
    }

    @Test
    fun formatsFollowUpstreamPerType() {
        val settings = AioMetadataSettings()
        assertEquals(setOf("movie"), AioSearchEngine.animeFormatsFor(settings, "movie"))
        assertEquals(setOf("tv", "ova", "ona", "special"), AioSearchEngine.animeFormatsFor(settings, "series"))
        assertEquals(setOf("tv", "ova", "ona", "tv special"), AioSearchEngine.animeFormatsFor(settings, "series", malNames = true))
        val imdb = settings.copy(animeUseImdbIdForCatalogAndSearch = true)
        assertEquals(setOf("tv", "ona"), AioSearchEngine.animeFormatsFor(imdb, "series"))
    }

    @Test
    fun renamedCatalogsKeepTheirIdAndShowTheGivenName() {
        val key = AioCatalogs.nameKey(AioCatalogs.SEARCH_ANIME_SERIES, "anime")
        val settings = AioMetadataSettings(catalogNames = mapOf(key to "Find anime"))
        val renamed = AioMetadataAddon.catalogs(settings).single { it.id == AioCatalogs.SEARCH_ANIME_SERIES }
        assertEquals("Find anime", renamed.name)
        val default = AioMetadataAddon.catalogs(AioMetadataSettings()).single { it.id == AioCatalogs.SEARCH_ANIME_SERIES }
        assertEquals("Anime Series Search", default.name)
    }
}

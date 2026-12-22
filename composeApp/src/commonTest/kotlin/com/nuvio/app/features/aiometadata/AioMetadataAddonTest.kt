package com.nuvio.app.features.aiometadata

import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.supportsResource
import com.nuvio.app.features.catalog.buildCatalogUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AioMetadataAddonTest {

    @Test
    fun `manifest url changes with settings but stays on the built-in host`() {
        val first = AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true))
        val second = AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true, language = "de-DE"))
        assertTrue(AioMetadataAddon.isBuiltInUrl(first))
        assertTrue(first.substringBefore('?').endsWith("/manifest.json"))
        assertNotEquals(first, second)
        assertEquals(first, AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true)))
    }

    @Test
    fun `resource urls built from the manifest stay built-in`() {
        val manifestUrl = AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true))
        val metaUrl = buildAddonResourceUrl(manifestUrl, "meta", "series", "tt0903747")
        val catalogUrl = buildCatalogUrl(manifestUrl, "movie", "tmdb.top", genre = "Science Fiction", search = null, skip = 40)
        assertTrue(AioMetadataAddon.isBuiltInUrl(metaUrl))
        assertTrue(AioMetadataAddon.isBuiltInUrl(catalogUrl))
        assertTrue("genre=Science%20Fiction&skip=40" in catalogUrl)
    }

    @Test
    fun `catalogs off home stay in the manifest and follow the anime switch`() {
        val settings = AioMetadataSettings(enabled = true)
        val catalogs = AioMetadataAddon.catalogs(settings)
        val keys = catalogs.map { "${it.id}:${it.type}" }
        assertTrue("tmdb.top:movie" in keys)
        assertTrue("mal.airing:anime" in keys)
        assertTrue("${AioCatalogs.SEARCH}:movie" in keys)
        // Every catalog is offered to Discover; only the chosen ones go on Home.
        assertFalse(catalogs.single { it.id == "mal.upcoming" }.showInHome)
        assertTrue(catalogs.single { it.id == "tmdb.top" && it.type == "movie" }.showInHome)
        // TVDB catalogs need a TVDB key.
        assertFalse("tvdb.trending:series" in keys)
        assertTrue("tvdb.trending:series" in AioMetadataAddon.catalogs(settings.copy(tvdbApiKey = "k")).map { "${it.id}:${it.type}" })

        val noAnime = AioMetadataAddon.catalogs(settings.copy(animeProvider = AioAnimeProvider.OFF, searchEnabled = false))
        assertTrue(noAnime.none { it.type == "anime" })
        assertTrue(noAnime.none { it.id == AioCatalogs.SEARCH })
    }

    @Test
    fun `meta resource covers anime ids only when anime metadata is on`() {
        val url = AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true))
        val withAnime = AioMetadataAddon.manifest(AioMetadataSettings(enabled = true), url)
        val withoutAnime = AioMetadataAddon.manifest(AioMetadataSettings(enabled = true, animeProvider = AioAnimeProvider.OFF), url)
        assertTrue(withAnime.supportsResource("meta", "series", "kitsu:1"))
        assertTrue(withAnime.supportsResource("meta", "movie", "tt0111161"))
        assertFalse(withoutAnime.supportsResource("meta", "series", "mal:1"))
    }

    @Test
    fun `percent decoding handles utf8 and plus`() {
        assertEquals("Sci-Fi & Fantasy", "Sci-Fi%20%26%20Fantasy".aioPercentDecode())
        assertEquals("a b", "a+b".aioPercentDecode())
        assertEquals("Pokémon", "Pok%C3%A9mon".aioPercentDecode())
        assertEquals("Pokémon", "Pokémon".aioPercentEncode().aioPercentDecode())
    }

    @Test
    fun `tmdb genres map both ways`() {
        assertEquals(878, AioTmdbGenres.idForName("movie", "science fiction"))
        assertEquals("Sci-Fi & Fantasy", AioTmdbGenres.nameForId("series", 10765))
    }

    @Test
    fun `streaming services and custom lists become catalogs`() {
        val settings = AioMetadataSettings(
            enabled = true,
            showPrefix = true,
            streamingServices = listOf("nfx"),
            customLists = listOf(AioCustomList(id = "abc", source = AioListSource.TMDB, reference = "8136", name = "Picks", type = "movie")),
        )
        val catalogs = AioMetadataAddon.catalogs(settings)
        val netflixMovies = catalogs.single { it.id == "streaming.nfx" && it.type == "movie" }
        assertEquals("AIOMetadata - Netflix (Movies)", netflixMovies.name)
        assertTrue(catalogs.any { it.id == "streaming.nfx" && it.type == "series" })
        assertEquals(listOf("movie"), catalogs.filter { it.id == "list.abc" }.map { it.type })
        assertTrue(catalogs.filter { it.id == "streaming.nfx" || it.id == "list.abc" }.all { it.showInHome })

        val discoverOnly = AioMetadataAddon.catalogs(
            settings.copy(
                discoverOnlyStreaming = setOf("nfx"),
                customLists = settings.customLists.map { it.copy(showInHome = false) },
            ),
        ).filter { it.id == "streaming.nfx" || it.id == "list.abc" }
        assertEquals(3, discoverOnly.size)
        assertTrue(discoverOnly.none { it.showInHome })
    }

    @Test
    fun `discover parameters follow AIOMetadata`() = kotlinx.coroutines.test.runTest {
        val settings = AioMetadataSettings(enabled = true, language = "en-GB", ageRating = AioAgeRating.PG13)
        val topRated = AioCatalogEngine.discoverParameters(settings, "movie", "tmdb.top_rated", genre = null, page = 2)
        assertEquals("vote_average.desc", topRated["sort_by"])
        assertEquals("500", topRated["vote_count.gte"])
        assertEquals("99,10755", topRated["without_genres"])
        assertEquals("G|PG|PG-13", topRated["certification"])
        assertEquals("2", topRated["page"])

        val year = AioCatalogEngine.discoverParameters(settings, "series", "tmdb.year", genre = "1999", page = 1)
        assertEquals("1999", year["first_air_date_year"])
        assertEquals("TV-Y|TV-Y7|TV-G|TV-PG|TV-14", year["certification"])

        val popularSeries = AioCatalogEngine.discoverParameters(settings, "series", "tmdb.top", genre = null, page = 1)
        assertEquals("primary_release_date.desc", popularSeries["sort_by"])
        assertEquals("GB", popularSeries["watch_region"])

        val airing = AioCatalogEngine.discoverParameters(settings, "series", "tmdb.airing_today", genre = "de", page = 1)
        assertEquals("DE", airing["with_origin_country"])
        assertEquals("2|3|4", airing["with_type"])
        assertFalse(airing.containsKey("vote_count.gte"))
    }

    @Test
    fun `age rating filter matches AIOMetadata`() {
        assertTrue(AioCatalogEngine.passesAgeRating("PG-13", "movie", AioAgeRating.PG13))
        assertFalse(AioCatalogEngine.passesAgeRating("R", "movie", AioAgeRating.PG13))
        assertFalse(AioCatalogEngine.passesAgeRating("TV-MA", "series", AioAgeRating.PG13))
        assertTrue(AioCatalogEngine.passesAgeRating("TV-14", "series", AioAgeRating.PG13))
        // MAL hands MPAA ratings to series.
        assertFalse(AioCatalogEngine.passesAgeRating("R", "series", AioAgeRating.PG13))
        assertTrue(AioCatalogEngine.passesAgeRating(null, "movie", AioAgeRating.G))
        assertTrue(AioCatalogEngine.passesAgeRating("NR", "movie", AioAgeRating.G))
        assertEquals(null, AioCatalogEngine.certificationFilter(AioAgeRating.NC17, "movie"))
    }

    @Test
    fun `url patterns resolve like AIOMetadata`() {
        val settings = AioMetadataSettings(rpdbApiKey = "t0-key", posterRatingProvider = AioPosterRatingProvider.RPDB)
        val withImdb = AioIds(id = "tt1", imdbId = "tt1", tmdbId = 5)
        assertEquals(
            "https://api.ratingposterdb.com/t0-key/imdb/poster-default/tt1.jpg?fallback=true",
            AioArt.resolveCustomArtUrl(AioArt.RPDB_DEFAULT_PATTERN, withImdb, "movie", settings, AioArt.PatternExtra()),
        )
        // Without an IMDb id the rating poster falls back to the TMDB id.
        assertEquals(
            "https://api.ratingposterdb.com/t0-key/tmdb/poster-default/series-5.jpg?fallback=true",
            AioArt.resolveCustomArtUrl(AioArt.RPDB_DEFAULT_PATTERN, AioIds(tmdbId = 5), "series", settings, AioArt.PatternExtra()),
        )
        // A missing required placeholder gives no URL; optional ones and alternatives resolve.
        assertEquals(null, AioArt.resolvePattern("https://x/{mal_id}.jpg", withImdb, "movie", settings, AioArt.PatternExtra()))
        assertEquals("https://x/.jpg", AioArt.resolvePattern("https://x/{mal_id?}.jpg", withImdb, "movie", settings, AioArt.PatternExtra()))
        assertEquals("https://x/5.jpg", AioArt.resolvePattern("https://x/{mal_id|tmdb_id}.jpg", withImdb, "movie", settings, AioArt.PatternExtra()))
        // t0- RPDB keys drop the lang parameter.
        assertEquals(
            "https://api.ratingposterdb.com/t0-key/imdb/poster-default/tt1.jpg",
            AioArt.resolvePattern("https://api.ratingposterdb.com/{rpdb_key}/imdb/poster-default/{imdb_id}.jpg?lang=en", withImdb, "movie", settings, AioArt.PatternExtra()),
        )
    }

    @Test
    fun `release info and descriptions match AIOMetadata`() {
        assertEquals("2021-", AioMetaEngine.buildReleaseInfo("2021-03-01", "2023-01-01", ongoing = true))
        assertEquals("2021", AioMetaEngine.buildReleaseInfo("2021-03-01", "2021-09-01", ongoing = false))
        assertEquals("2021-2023", AioMetaEngine.buildReleaseInfo("2021-03-01", "2023-01-01", ongoing = false))
        val settings = AioMetadataSettings(displayAgeRating = true, showMetaProviderAttribution = true)
        assertEquals("[PG-13] Plot\n\n[Meta provided by TMDB]", AioMetaEngine.describe(settings, "Plot", "TMDB", "PG-13"))
        assertEquals("R", AioMetaEngine.malRatingToCertification("R - 17+ (violence & profanity)"))
        assertEquals("NC-17", AioMetaEngine.malRatingToCertification("Rx - Hentai"))
    }

    @Test
    fun `digital release filter`() {
        val old = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("movie"))
            put("released", kotlinx.serialization.json.JsonPrimitive("2001-01-01T00:00:00.000Z"))
        }
        val future = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("movie"))
            put("released", kotlinx.serialization.json.JsonPrimitive("2999-01-01T00:00:00.000Z"))
        }
        assertTrue(AioCatalogEngine.isReleasedDigitally(old))
        assertFalse(AioCatalogEngine.isReleasedDigitally(future))
    }
}

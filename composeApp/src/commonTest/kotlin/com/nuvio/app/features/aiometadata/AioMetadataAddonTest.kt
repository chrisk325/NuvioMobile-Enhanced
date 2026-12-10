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
    fun `catalogs follow the enabled set and anime switch`() {
        val settings = AioMetadataSettings(enabled = true)
        val catalogs = AioMetadataAddon.catalogs(settings)
        val keys = catalogs.map { "${it.id}:${it.type}" }
        assertTrue("tmdb.top:movie" in keys)
        assertTrue("mal.airing:anime" in keys)
        assertTrue("${AioCatalogs.SEARCH_TMDB}:movie" in keys)
        assertFalse("tmdb.upcoming:movie" in keys)

        val noAnime = AioMetadataAddon.catalogs(settings.copy(animeMetadata = false, searchEnabled = false))
        assertTrue(noAnime.none { it.type == "anime" })
        assertTrue(noAnime.none { it.id == AioCatalogs.SEARCH_TMDB })
    }

    @Test
    fun `meta resource covers anime ids only when anime metadata is on`() {
        val url = AioMetadataAddon.manifestUrl(AioMetadataSettings(enabled = true))
        val withAnime = AioMetadataAddon.manifest(AioMetadataSettings(enabled = true), url)
        val withoutAnime = AioMetadataAddon.manifest(AioMetadataSettings(enabled = true, animeMetadata = false), url)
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
}

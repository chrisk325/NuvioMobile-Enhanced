package com.nuvio.app.features.details

import com.nuvio.app.features.details.glass.imdbParentsGuideUrl
import com.nuvio.app.features.details.glass.ratingPageUrl
import com.nuvio.app.features.details.glass.TitleIdentity
import androidx.compose.ui.graphics.Color
import com.nuvio.app.features.details.glass.artworkAccent
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_LETTERBOXD
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TRAKT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TitleLinksTest {
    private val movie = TitleIdentity("Blade Runner 2049", isSeries = false, imdbId = "tt1856101", tmdbId = "335984")
    private val series = TitleIdentity("Dark & Light", isSeries = true, imdbId = null)

    @Test
    fun `ids lead to the title's own page`() {
        assertEquals("https://www.imdb.com/title/tt1856101/", ratingPageUrl(PROVIDER_IMDB, null, movie))
        assertEquals("https://www.themoviedb.org/movie/335984", ratingPageUrl(PROVIDER_TMDB, null, movie))
        assertEquals("https://trakt.tv/search/imdb/tt1856101", ratingPageUrl(PROVIDER_TRAKT, null, movie))
        assertEquals("https://letterboxd.com/imdb/tt1856101/", ratingPageUrl(PROVIDER_LETTERBOXD, null, movie))
    }

    @Test
    fun `a title without ids is searched for by its escaped name`() {
        val url = ratingPageUrl(PROVIDER_IMDB, null, series)

        assertEquals("https://www.imdb.com/find/?q=Dark%20%26%20Light", url)
    }

    @Test
    fun `the service's link is used only when it leads to the provider`() {
        assertEquals(
            "https://www.rottentomatoes.com/m/blade_runner_2049",
            ratingPageUrl(PROVIDER_TOMATOES, "/m/blade_runner_2049", movie),
        )
        val foreign = assertNotNull(ratingPageUrl(PROVIDER_TOMATOES, "https://example.com/m/x", movie))
        assertTrue(foreign.startsWith("https://www.rottentomatoes.com/search"))
        // Trakt's numeric ids aren't addresses of its pages.
        assertEquals("https://trakt.tv/search/imdb/tt1856101", ratingPageUrl(PROVIDER_TRAKT, "12345", movie))
    }

    @Test
    fun `the age rating opens the parents guide`() {
        assertEquals("https://www.imdb.com/title/tt1856101/parentalguide/", imdbParentsGuideUrl(movie))
    }

    @Test
    fun `an accent keeps the artwork's hue and a grey gives none`() {
        assertNull(artworkAccent(Color(0xFF808080)))

        val blue = assertNotNull(artworkAccent(Color(0xFF203A66)))
        assertTrue(blue.blue > blue.green && blue.green > blue.red)
        assertTrue(maxOf(blue.red, blue.green, blue.blue) > 0.75f)
    }
}

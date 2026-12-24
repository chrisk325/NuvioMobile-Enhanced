package com.nuvio.app.features.tmdb

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MoreLikeThisPage
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TmdbGapFillTest {
    private val settings = TmdbSettings(enabled = true)

    private val completeMovie = MetaDetails(
        id = "tt0120737",
        type = "movie",
        name = "Movie",
        poster = "own-poster",
        background = "own-background",
        logo = "own-logo",
        description = "Own description",
        genres = listOf("Fantasy"),
        status = "Released",
        runtime = "2h",
        country = "New Zealand",
        language = "en",
        budget = 1L,
        revenue = 2L,
        cast = listOf(MetaPerson("Own cast")),
        crew = listOf(MetaPerson("Own crew")),
        trailers = listOf(MetaTrailer(id = "1", key = "own", name = "Trailer", site = "YouTube")),
    )

    private val fill = TmdbGapFill(
        description = "TMDB description",
        genres = listOf("Adventure"),
        status = "TMDB status",
        poster = "tmdb-poster",
        logo = "tmdb-logo",
        cast = listOf(MetaPerson("First"), MetaPerson("Second")),
        crew = listOf(MetaPerson("TMDB crew")),
        moreLikeThis = MoreLikeThisPage(items = listOf(preview("tmdb:1")), hasMore = true),
        collectionName = "Collection",
        collectionItems = listOf(preview("tmdb:2"), preview("tmdb:3")),
    )

    @Test
    fun `only the collection and similar titles are missing from a complete movie`() {
        assertEquals(TmdbGaps(moreLikeThis = true, collection = true), completeMovie.tmdbGaps(settings))
    }

    @Test
    fun `nothing is missing when the toggles leave those rows out`() {
        val gaps = completeMovie.tmdbGaps(settings.copy(useMoreLikeThis = false, useCollections = false))

        assertTrue(gaps.isEmpty)
    }

    @Test
    fun `filling adds the missing rows and keeps everything the meta has`() {
        val result = fill.applyTo(completeMovie, settings)

        assertEquals(
            completeMovie.copy(
                moreLikeThis = listOf(preview("tmdb:1")),
                moreLikeThisSource = MoreLikeThisSource.TMDB,
                moreLikeThisHasMore = true,
                collectionName = "Collection",
                collectionItems = listOf(preview("tmdb:2"), preview("tmdb:3")),
            ),
            result,
        )
    }

    @Test
    fun `blank fields are filled within the options`() {
        val bare = MetaDetails(id = "tt1", type = "movie", name = "Bare", description = "")
        val options = TmdbGapOptions(castLimit = 1)

        assertTrue(bare.tmdbGaps(settings, options).details)
        val result = fill.applyTo(bare, settings, options)

        assertEquals("TMDB description", result.description)
        assertEquals("tmdb-poster", result.poster)
        assertEquals(listOf("First"), result.cast.map { it.name })
        assertEquals(listOf("TMDB crew"), result.crew.map { it.name })
        assertTrue(fill.applyTo(bare, settings, TmdbGapOptions(castLimit = 0)).cast.isEmpty())
    }

    @Test
    fun `turned off parts stay empty`() {
        val bare = MetaDetails(id = "tt1", type = "movie", name = "Bare")
        val off = settings.copy(useArtwork = false, useBasicInfo = false)

        val result = fill.applyTo(bare, off)

        assertNull(result.poster)
        assertNull(result.description)
    }

    @Test
    fun `preferred trailers replace the meta's own but keep direct ones`() {
        val direct = MetaTrailer(id = "2", key = "direct", name = "Trailer", site = "Direct", url = "https://example.com/t.mp4")
        val movie = completeMovie.copy(trailers = completeMovie.trailers + direct)
        val tmdb = MetaTrailer(id = "3", key = "tmdb", name = "Trailer", site = "YouTube")
        val options = TmdbGapOptions(preferredTrailerLanguage = "en")
        val trailerFill = TmdbGapFill(trailers = listOf(tmdb))

        assertTrue(movie.tmdbGaps(settings, options).trailers)
        assertFalse(movie.tmdbGaps(settings).trailers)
        assertFalse(movie.tmdbGaps(settings.copy(useTrailers = false), options).trailers)
        assertEquals(listOf(tmdb, direct), trailerFill.applyTo(movie, settings, options).trailers)
        assertEquals(movie.trailers, trailerFill.applyTo(movie, settings).trailers)
        assertEquals(movie.trailers, TmdbGapFill().applyTo(movie, settings, options).trailers)
    }

    @Test
    fun `episodes are filled only where the air dates agree`() {
        val show = MetaDetails(
            id = "tt2",
            type = "series",
            name = "Show",
            videos = listOf(
                MetaVideo(id = "1", title = "Episode 1", season = 1, episode = 1, released = "2020-01-02T01:00:00.000Z"),
                MetaVideo(id = "2", title = "Own title", overview = "Own", season = 1, episode = 2, released = "2020-01-08"),
                MetaVideo(id = "3", title = "Episode 3", season = 1, episode = 3, released = "2020-06-01"),
            ),
        )
        assertEquals(listOf(1), show.tmdbGaps(settings).seasons)
        assertFalse(show.tmdbGaps(settings).collection)

        val episodes = (1..3).associate { number ->
            (1 to number) to TmdbEpisodeEnrichment(
                title = "Title $number",
                overview = "Overview $number",
                thumbnail = "still-$number",
                airDate = "2020-01-0${if (number == 1) 1 else number + 6}",
                voteAverage = 8.0,
            )
        }
        val result = TmdbGapFill(episodes = episodes)
            .applyTo(show, settings, TmdbGapOptions(episodeThumbnails = false)).videos

        assertEquals("Title 1", result[0].title)
        assertEquals("Overview 1", result[0].overview)
        assertEquals(8.0, result[0].tmdbRating)
        assertNull(result[0].thumbnail)
        assertEquals("Own title", result[1].title)
        assertEquals("Own", result[1].overview)
        assertEquals(show.videos[2], result[2])
    }

    private fun preview(id: String) = MetaPreview(id = id, type = "movie", name = id)
}

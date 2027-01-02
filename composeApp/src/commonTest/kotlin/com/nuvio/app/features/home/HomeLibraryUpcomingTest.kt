package com.nuvio.app.features.home

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaNextEpisode
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeLibraryUpcomingTest {

    private val now = parseReleaseDateToEpochMs("2026-12-02T12:00:00Z")!!

    @Test
    fun unreleasedEpisodesAndMoviesAreFoundWithoutWatchHistory() {
        val show = upcomingReleasesOf(
            item("tt-show", "series"),
            MetaDetails(
                id = "tt-show",
                type = "series",
                name = "Show",
                videos = listOf(
                    MetaVideo(id = "tt-show:4:2", title = "Two", released = "2027-06-08", season = 4, episode = 2),
                    MetaVideo(id = "tt-show:4:1", title = "One", released = "2027-06-01", season = 4, episode = 1),
                    MetaVideo(id = "tt-show:3:1", title = "Old", released = "2025-06-01", season = 3, episode = 1),
                ),
            ),
            now,
        )
        val movie = upcomingReleasesOf(
            item("tt-movie", "movie"),
            MetaDetails(id = "tt-movie", type = "movie", name = "Movie", releaseDate = "2027-03-01"),
            now,
        )

        assertEquals(listOf("tt-show:4:1", "tt-show:4:2"), show.map { it.videoId })
        assertEquals(listOf("2027-03-01"), movie.map { it.released })
    }

    @Test
    fun theAddonsEpisodeThumbnailIsUsed() {
        fun thumbnailOf(video: MetaVideo, next: MetaNextEpisode? = null) = upcomingReleasesOf(
            item("tt-show", "series"),
            MetaDetails(
                id = "tt-show",
                type = "series",
                name = "Show",
                background = "background.jpg",
                videos = listOf(video),
                nextEpisodeToAir = next,
            ),
            now,
        ).single().thumbnail
        val video = MetaVideo(
            id = "tt-show:1:1",
            title = "One",
            released = "2027-06-01",
            season = 1,
            episode = 1,
            thumbnail = "tmdb.jpg",
            addonThumbnail = "addon.jpg",
        )

        assertEquals("addon.jpg", thumbnailOf(video))
        assertEquals("tmdb.jpg", thumbnailOf(video.copy(addonThumbnail = null)))
        assertEquals(null, thumbnailOf(video.copy(addonThumbnail = null, thumbnail = "background.jpg")))
        // Listed without a date, which only the title's next episode tells.
        assertEquals(
            "addon.jpg",
            thumbnailOf(video.copy(released = null), MetaNextEpisode(season = 1, episode = 1, airDate = "2027-06-01")),
        )
    }

    @Test
    fun libraryTitlesJoinTheUpcomingRowSoonestFirstWithoutRepeats() {
        val items = libraryUpcomingItems(
            titles = listOf(title("tt-far", "2027-12-10"), title("tt-near", "2026-12-10"), title("tt-out", "2026-11-01")),
            dismissedNextUpKeys = emptySet(),
            hiddenContentIds = emptySet(),
            nowEpochMs = now,
        )
        val merged = mergeLibraryUpcomingItems(
            upcomingItems = items.take(1),
            otherItems = emptyList(),
            libraryItems = items,
        )

        assertEquals(listOf("tt-near", "tt-far"), merged.map { it.parentMetaId })
    }

    @Test
    fun droppedTitlesAndOldMoviesAreNotCandidates() {
        val candidates = libraryUpcomingCandidates(
            items = listOf(
                item("tt-show", "series", "2010-"),
                item("tt-movie", "movie", "2027"),
                item("tt-old", "movie", "1999"),
                item("tt-dropped", "series"),
            ),
            watchedKeys = emptySet(),
            currentYear = 2026,
            isDropped = { it == "tt-dropped" },
        )

        assertEquals(listOf("tt-show", "tt-movie"), candidates.map { it.id })
    }

    private fun item(id: String, type: String, releaseInfo: String? = null) =
        LibraryItem(id = id, type = type, name = id, releaseInfo = releaseInfo, savedAtEpochMs = 1L)

    private fun title(id: String, released: String) = LibraryUpcomingTitle(
        contentId = id,
        contentType = "movie",
        name = id,
        releases = listOf(LibraryUpcomingRelease(videoId = id, released = released)),
        checkedAtEpochMs = now,
    )
}

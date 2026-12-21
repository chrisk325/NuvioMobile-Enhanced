package com.nuvio.app.features.wetrakr

import com.nuvio.app.features.watched.WatchedItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeTrakrWatchedSyncAdapterTest {
    private fun item(type: String, season: Int? = null, episode: Int? = null) = WatchedItem(
        id = "tt1234567",
        type = type,
        name = "Title",
        season = season,
        episode = episode,
        markedAtEpochMs = 0L,
    )

    @Test
    fun seriesReconciliationUnmarkDoesNotRemoveTheShowFromWeTrakr() {
        assertTrue(weTrakrRemovableWatchedItems(listOf(item("series"))).isEmpty())
    }

    @Test
    fun episodeAndMovieUnmarksStillReachWeTrakr() {
        val episode = item("series", season = 2, episode = 5)
        val movie = item("movie")
        val removable = weTrakrRemovableWatchedItems(listOf(item("series"), episode, movie))
        assertEquals(listOf(episode, movie), removable)
    }
}

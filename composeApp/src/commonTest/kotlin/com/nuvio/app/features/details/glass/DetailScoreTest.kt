package com.nuvio.app.features.details.glass

import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.MetaExternalRating
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetailScoreTest {
    @Test
    fun sitesCountTheSameWhateverTheyRateOutOf() {
        val ratings = listOf(
            MetaExternalRating("imdb", 6.7),
            MetaExternalRating("tmdb", 66.0),
            MetaExternalRating("trakt", 72.0),
            MetaExternalRating("letterboxd", 2.8),
            MetaExternalRating("tomatoes", 52.0),
            MetaExternalRating("audience", 78.0),
            MetaExternalRating("metacritic", 54.0),
        )
        assertEquals(64, averageScore(ratings))
        assertEquals(84, averageScore(listOf(MetaExternalRating("mal", 8.4))))
        assertNull(averageScore(emptyList()))
    }

    @Test
    fun pillsFillTheirRows() {
        // The panel's width inside on phones 360 and 412 wide.
        for (width in listOf(300.dp, 352.dp)) {
            assertEquals(4, scorePillColumns(count = 7, width = width, minWidth = 64.dp))
            assertEquals(4, scorePillColumns(count = 8, width = width, minWidth = 64.dp))
            assertEquals(4, scorePillColumns(count = 4, width = width, minWidth = 64.dp))
            assertEquals(3, scorePillColumns(count = 6, width = width, minWidth = 64.dp))
            assertEquals(3, scorePillColumns(count = 5, width = width, minWidth = 64.dp))
        }
        // Large text leaves room for fewer.
        assertEquals(3, scorePillColumns(count = 7, width = 300.dp, minWidth = 90.dp))
        assertEquals(1, scorePillColumns(count = 2, width = 60.dp, minWidth = 90.dp))
    }
}

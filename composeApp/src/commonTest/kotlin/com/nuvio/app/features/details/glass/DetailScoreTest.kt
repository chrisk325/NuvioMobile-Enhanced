package com.nuvio.app.features.details.glass

import androidx.compose.ui.unit.Dp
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

    private fun cell(count: Int, width: Dp, minWidth: Dp = 48.dp) =
        scoreStripCellWidth(count = count, width = width, minWidth = minWidth, maxWidth = 120.dp).value

    @Test
    fun ratingsThatFitShareTheStrip() {
        // The panel's width inside on phones 360 and 412 wide.
        assertEquals(50f, cell(count = 6, width = 300.dp), 0.01f)
        assertEquals(352f / 7, cell(count = 7, width = 352.dp), 0.01f)
        assertEquals(100f, cell(count = 3, width = 300.dp), 0.01f)
        // On a tablet they stay together.
        assertEquals(120f, cell(count = 3, width = 700.dp), 0.01f)
    }

    @Test
    fun ratingsThatDoNotFitLeaveHalfOfOneInSight() {
        assertEquals(300f / 5.5f, cell(count = 7, width = 300.dp), 0.01f)
        assertEquals(352f / 6.5f, cell(count = 8, width = 352.dp), 0.01f)
        // Large text leaves room for fewer.
        assertEquals(300f / 3.5f, cell(count = 7, width = 300.dp, minWidth = 72.dp), 0.01f)
        assertEquals(90f, cell(count = 2, width = 60.dp, minWidth = 90.dp), 0.01f)
    }
}

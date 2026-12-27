package com.nuvio.app.features.cinema

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CinemaGeometryTest {
    private val phone = cinemaMetrics(width = 1080, height = 2400, statusBar = 80, density = 3f)
    private val phoneLandscape = cinemaMetrics(width = 2400, height = 1080, statusBar = 72, density = 3f)
    private val tablet = cinemaMetrics(width = 1600, height = 2560, statusBar = 48, density = 2f)
    private val tabletLandscape = cinemaMetrics(width = 2560, height = 1600, statusBar = 48, density = 2f)
    private val oddSized = cinemaMetrics(width = 1081, height = 2341, statusBar = 77, density = 2.625f)
    private val screens = listOf(phone, phoneLandscape, tablet, tabletLandscape, oddSized)

    @Test
    fun metricsFollowTheScreenSize() {
        assertEquals(130, phone.inset)
        assertEquals(36, phone.gap)
        assertEquals(158, phone.top)
        assertEquals(84f, phone.corner, Tolerance)
        assertEquals(660f, phone.expandDistance, Tolerance)
        assertEquals(820, phone.cardWidth)
        assertEquals(856, phone.step)

        assertEquals(288, phoneLandscape.inset)
        assertEquals(1824, phoneLandscape.cardWidth)
        assertEquals(192, tablet.inset)
        assertEquals(1216, tablet.cardWidth)
    }

    @Test
    fun sideSpaceStaysWithinItsLimits() {
        // 120 dp on a wide screen, 30 dp on a narrow one.
        assertEquals(240, tabletLandscape.inset)
        assertEquals(60, cinemaMetrics(width = 480, height = 960, statusBar = 48, density = 2f).inset)
    }

    @Test
    fun restingCardHasEqualSideSpaceAndEndsAtTheScreenBottom() = onEachScreen { metrics ->
        val card = metrics.cardBounds(expansion = 0f)

        assertEquals(metrics.inset.toFloat(), card.left, Tolerance)
        assertEquals(metrics.inset.toFloat(), metrics.width - card.right, Tolerance)
        assertEquals(metrics.top.toFloat(), card.top, Tolerance)
        assertEquals(metrics.height.toFloat(), card.bottom, Tolerance)
    }

    @Test
    fun fullyExpandedCardIsExactlyTheScreen() = onEachScreen { metrics ->
        assertEquals(
            Rect(0f, 0f, metrics.width.toFloat(), metrics.height.toFloat()),
            metrics.cardBounds(expansion = 1f),
        )
    }

    @Test
    fun expandingCardGrowsEvenlyAndStaysOnTheBottom() = onEachScreen { metrics ->
        var previous = metrics.cardBounds(expansion = 0f)
        for (step in 1..10) {
            val card = metrics.cardBounds(expansion = step / 10f)
            assertTrue(card.width > previous.width)
            assertTrue(card.top < previous.top)
            assertEquals(card.left, metrics.width - card.right, Tolerance)
            assertEquals(metrics.height.toFloat(), card.bottom, Tolerance)
            previous = card
        }
    }

    @Test
    fun pageFillsItsCardAtEveryExpansionAndPull() = onEachScreen { metrics ->
        for (step in 0..10) {
            for (pull in listOf(0f, metrics.height * 0.2f)) {
                metrics.assertPageFills(metrics.cardBounds(expansion = step / 10f, pull = pull))
            }
        }
    }

    @Test
    fun pageIsOnlyTallerThanTheScreenByWhatItsCardNeeds() {
        onEachScreen { metrics ->
            assertTrue(metrics.overscan > 0)
            assertEquals(metrics.height + metrics.overscan, metrics.pageHeight)
            assertTrue(metrics.top + metrics.pageHeight * metrics.cardScale <= metrics.height * 1.05f)
        }

        // The space above a hardly scaled card can make up for all of it.
        val lowCard = CinemaMetrics(
            width = 1000,
            height = 1000,
            inset = 10,
            gap = 8,
            top = 500,
            corner = 20f,
            expandDistance = 200f,
        )
        assertEquals(1000, lowCard.pageHeight)
        assertEquals(0, lowCard.overscan)
    }

    @Test
    fun pagesAndCardsAreCentredOnWholePixels() {
        for (density in listOf(1f, 1.5f, 2f, 2.625f, 2.75f, 3f, 3.5f)) {
            for (width in 720..2600 step 7) {
                val metrics = cinemaMetrics(width = width, height = 2000, statusBar = 50, density = density)
                assertEquals(0, (metrics.width - metrics.step) % 2, "step at $width x $density")
                assertEquals(0, (metrics.width - metrics.cardWidth) % 2, "card at $width x $density")
                assertTrue(metrics.step in metrics.cardWidth..<metrics.width, "peek at $width x $density")
            }
        }
    }

    @Test
    fun pulledCardShrinksButKeepsItsBottomOffScreen() = onEachScreen { metrics ->
        var previous = metrics.cardBounds(expansion = 0f)
        for (part in listOf(0.01f, 0.1f, 0.25f, 0.5f, 1f)) {
            val pull = metrics.height * part
            val card = metrics.cardBounds(expansion = 0f, pull = pull)

            assertEquals(metrics.top + pull, card.top, Tolerance)
            assertTrue(card.bottom >= metrics.height, "bottom ${card.bottom} at pull $part")
            assertTrue(card.width < previous.width)
            assertEquals(card.left, metrics.width - card.right, Tolerance)
            previous = card
        }
        // It doesn't shrink any further than that.
        assertEquals(previous.width, metrics.cardBounds(0f, metrics.height * 1.5f).width, Tolerance)
    }

    @Test
    fun neighboursPeekInOnTheirSideOfTheGap() = onEachScreen { metrics ->
        val card = metrics.cardBounds(expansion = 0f)
        val gap = (metrics.step - metrics.cardWidth).toFloat()
        val right = metrics.placedAt(1f)
        val left = metrics.placedAt(-1f)

        assertTrue(metrics.gap - gap in 0f..1f)
        assertEquals(gap, right.left - card.right, Tolerance)
        assertEquals(gap, card.left - left.right, Tolerance)
        assertTrue(right.left < metrics.width)
        assertTrue(left.right > 0f)
        for (neighbour in listOf(left, right)) {
            assertTrue(neighbour.width < card.width)
            assertTrue(neighbour.top > card.top)
            assertEquals(card.bottom, neighbour.bottom, Tolerance)
        }
        assertEquals(left.width, right.width, Tolerance)
        assertEquals(left.top, right.top, Tolerance)
    }

    @Test
    fun gapStaysTheSameThroughoutASwipe() = onEachScreen { metrics ->
        val gap = (metrics.step - metrics.cardWidth).toFloat()
        for (step in 0..10) {
            val distance = step / 10f
            val right = metrics.placedAt(distance)
            val left = metrics.placedAt(distance - 1f)
            assertEquals(gap, right.left - left.right, Tolerance)
        }
    }

    @Test
    fun neighbourTurnsIntoTheOpenCardWithoutAJump() = onEachScreen { metrics ->
        val card = metrics.cardBounds(expansion = 0f)

        assertEquals(card, metrics.neighbourBounds(card, 0f))
        for (distance in listOf(-0.0001f, 0.0001f)) {
            val near = metrics.neighbourBounds(card, distance)
            assertEquals(card.left, near.left, 0.05f)
            assertEquals(card.top, near.top, 0.05f)
            assertEquals(card.right, near.right, 0.05f)
            assertEquals(card.bottom, near.bottom, 0.05f)
        }
        // Cards further away look like the one right beside it.
        assertEquals(metrics.neighbourBounds(card, 1f), metrics.neighbourBounds(card, 2f))
        assertEquals(metrics.neighbourBounds(card, -1f), metrics.neighbourBounds(card, -2f))
    }

    /** A neighbour is scaled down further than the open card, which its page has to make up for as well. */
    @Test
    fun pageFillsANeighbouringCard() = onEachScreen { metrics ->
        val card = metrics.cardBounds(expansion = 0f)
        for (distance in listOf(-1f, -0.5f, 0.5f, 1f)) {
            metrics.assertPageFills(metrics.neighbourBounds(card, distance))
        }
    }

    @Test
    fun cardWithoutAPosterRisesFromBelowItsMiddle() = onEachScreen { metrics ->
        val card = metrics.cardBounds(expansion = 0f)
        val sink = metrics.sinkBounds(card)

        assertEquals(card.center.x, sink.center.x, Tolerance)
        assertTrue(sink.top > card.top)
        assertTrue(sink.width < card.width)
        assertEquals(card.height / card.width, sink.height / sink.width, 0.001f)
    }

    @Test
    fun flightStartsAtThePosterAndEndsAtTheCard() {
        val poster = Rect(40f, 900f, 370f, 1395f)
        val card = phone.cardBounds(expansion = 0f)

        assertEquals(poster, flightBounds(poster, card, 0f))
        assertEquals(card, flightBounds(poster, card, 1f))
        assertEquals(Rect(30f, 880f, 360f, 1375f), poster.relativeTo(Offset(10f, 20f)))
    }

    @Test
    fun posterIsAllOfTheCardOnlyAtItsOwnPlace() {
        val poster = Rect(40f, 900f, 370f, 1395f)
        val card = phone.cardBounds(expansion = 0f)

        assertEquals(0f, posterOutgrown(poster, poster.width, poster.height), Tolerance)
        assertEquals(1f, posterOutgrown(card, poster.width, poster.height), Tolerance)
        // A card that is wider than its poster crops it instead.
        assertEquals(0f, posterOutgrown(phoneLandscape.cardBounds(0f), poster.width, poster.height), Tolerance)
        assertEquals(0f, posterOutgrown(Rect.Zero, poster.width, poster.height), Tolerance)
    }

    @Test
    fun pageAtItsTopIsACard() {
        for (scrollable in listOf(null, 0f, 100f, 400f, 5000f)) {
            assertEquals(0f, cinemaExpansion(offset = 0f, expandDistance = 660f, scrollable = scrollable))
            assertEquals(0f, cinemaExpansion(offset = -20f, expandDistance = 660f, scrollable = scrollable))
        }
    }

    @Test
    fun longPageExpandsOverTheWholeDistance() {
        for (scrollable in listOf(null, 660f, 5000f)) {
            assertEquals(0.25f, cinemaExpansion(165f, 660f, scrollable), 0.0001f)
            assertEquals(0.5f, cinemaExpansion(330f, 660f, scrollable), 0.0001f)
            assertEquals(1f, cinemaExpansion(660f, 660f, scrollable))
            assertEquals(1f, cinemaExpansion(4000f, 660f, scrollable))
        }
    }

    @Test
    fun shortPageFillsTheScreenByItsEnd() {
        assertEquals(0.5f, cinemaExpansion(offset = 200f, expandDistance = 660f, scrollable = 400f), 0.0001f)
        assertEquals(1f, cinemaExpansion(offset = 400f, expandDistance = 660f, scrollable = 400f))
    }

    @Test
    fun pageThatHardlyScrollsStaysACard() {
        assertEquals(0f, cinemaExpansion(offset = 50f, expandDistance = 660f, scrollable = 100f))
        assertEquals(0f, cinemaExpansion(offset = 100f, expandDistance = 660f, scrollable = 100f))
        // 198 px are three tenths of the distance.
        assertEquals(0f, cinemaExpansion(offset = 190f, expandDistance = 660f, scrollable = 190f))
        assertEquals(1f, cinemaExpansion(offset = 205f, expandDistance = 660f, scrollable = 205f))
    }

    @Test
    fun expansionReachesItsTargetWithoutOvershooting() {
        for (fps in listOf(30, 60, 120)) {
            for ((from, target) in listOf(0f to 1f, 1f to 0f, 0.2f to 0.7f)) {
                var current = from
                var frames = 0
                while (current != target && frames < fps) {
                    val next = followExpansion(current, target, 1f / fps)
                    assertTrue(abs(target - next) < abs(target - current), "$from to $target stalls at $current")
                    assertTrue(next in minOf(from, target)..maxOf(from, target), "$from to $target overshoots: $next")
                    current = next
                    frames++
                }
                assertEquals(target, current, "at $fps fps")
                assertTrue(frames <= fps / 2, "$frames frames at $fps fps")
            }
        }
    }

    @Test
    fun expansionTakesAsLongAtAnyFrameRate() {
        // A tenth of a second leaves exp(-2.4) of the way.
        for (fps in listOf(30, 60, 120)) {
            var current = 0f
            repeat(fps / 10) { current = followExpansion(current, 1f, 1f / fps) }
            assertEquals(0.9093f, current, 0.001f, "at $fps fps")
        }
    }

    @Test
    fun expansionCopesWithFramesOfAnyLength() {
        assertEquals(0.4f, followExpansion(0.4f, 1f, 0f))
        assertEquals(1f, followExpansion(0f, 1f, 10f))
        assertEquals(0.5f, followExpansion(0.5f, 0.5f, 1f / 60f))
    }

    @Test
    fun posterHidesThePageAtFirstAndIsGoneBeforeTheCardLands() {
        assertEquals(1f, flyingPosterAlpha(0f))
        assertEquals(1f, flyingPosterAlpha(0.1f))
        assertEquals(0.5f, flyingPosterAlpha(0.42f), 0.001f)
        assertEquals(0f, flyingPosterAlpha(0.75f))
        assertEquals(0f, flyingPosterAlpha(1f))
    }

    @Test
    fun cardUnderAHeroIsThereBeforeTheHeroIsGone() {
        assertEquals(0f, cardUnderHeroAlpha(0f))
        assertEquals(1f, cardUnderHeroAlpha(0.45f), 0.0001f)
        for (step in 0..100) {
            val open = step / 100f
            val covered = 1f - (1f - cardUnderHeroAlpha(open)) * (1f - flyingPosterAlpha(open))
            assertTrue(covered > 0.9f, "Only $covered covered at $open")
        }
    }

    @Test
    fun backdropFadesOverTheWholeFlight() {
        assertEquals(0f, backdropAlpha(-0.1f))
        assertEquals(0f, backdropAlpha(0f))
        assertEquals(0.5f, backdropAlpha(0.5f), 0.001f)
        assertEquals(1f, backdropAlpha(1f))
        assertEquals(1f, backdropAlpha(1.1f))
    }

    @Test
    fun neighboursOnlyComeInLate() {
        assertEquals(0f, neighbourReveal(0f))
        assertEquals(0f, neighbourReveal(0.5f))
        assertEquals(0.5f, neighbourReveal(0.775f), 0.001f)
        assertEquals(1f, neighbourReveal(1f), 0.0001f)
    }

    private fun onEachScreen(check: (CinemaMetrics) -> Unit) = screens.forEach(check)

    /** Where the pager shows the card [distance] pages away from the open one. */
    private fun CinemaMetrics.placedAt(distance: Float): Rect =
        neighbourBounds(cardBounds(expansion = 0f), distance).translate(distance * step, 0f)

    /** The page is scaled to the width of [bounds] and must be tall enough to fill them down to the screen's bottom. */
    private fun CinemaMetrics.assertPageFills(bounds: Rect) {
        val pageBottom = bounds.top + pageHeight * (bounds.width / width)
        val visibleBottom = minOf(bounds.bottom, height.toFloat())
        assertTrue(
            pageBottom >= visibleBottom - Tolerance,
            "The page ends at $pageBottom instead of $visibleBottom on $width x $height",
        )
    }

    private companion object {
        const val Tolerance = 0.01f
    }
}

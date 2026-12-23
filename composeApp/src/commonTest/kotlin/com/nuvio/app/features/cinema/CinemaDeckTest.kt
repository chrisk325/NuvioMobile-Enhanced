package com.nuvio.app.features.cinema

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.TabsRoute
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class CinemaDeckTest {
    private val card = Any()
    private val cardOnTop = Any()

    @BeforeTest
    fun resetSharedState() {
        CinemaDeckHolder.consume()
        // Whoever owns the target now, a new owner can always take it over and let it go.
        val owner = Any()
        CinemaReturnTarget.set(owner, source = null, posterKey = "")
        CinemaReturnTarget.clear(owner)
    }

    @Test
    fun deckKeepsTheOrderOfItsList() {
        val deck = deckOf(listOf(title("c"), title("a"), title("b")), opened = title("a"))

        assertEquals("row", deck.source)
        assertEquals(listOf("movie:c", "movie:a", "movie:b"), deck.items.map { it.posterKey })
        assertEquals(listOf("c", "a", "b"), deck.items.map { it.preview.id })
    }

    @Test
    fun deckOpensOnTheClickedTitle() {
        val titles = listOf(title("a"), title("b"), title("c"))

        assertEquals(0, deckOf(titles, opened = title("a")).initialIndex)
        assertEquals(1, deckOf(titles, opened = title("b")).initialIndex)
        assertEquals(2, deckOf(titles, opened = title("c")).initialIndex)
    }

    @Test
    fun onlyTitleOfAListHasNoNeighbours() {
        val deck = deckOf(listOf(title("a")), opened = title("a"))

        assertEquals(1, deck.items.size)
        assertEquals(0, deck.initialIndex)
    }

    @Test
    fun repeatedTitlesAreListedOnceWhereTheyComeFirst() {
        val titles = listOf(title("a", name = "First"), title("b"), title("a", name = "Again"), title("c"))

        val deck = deckOf(titles, opened = title("c"))

        assertEquals(listOf("a", "b", "c"), deck.items.map { it.preview.id })
        assertEquals("First", deck.items.first().preview.name)
        assertEquals(2, deck.initialIndex)
    }

    @Test
    fun sameIdOfAnotherTypeIsAnotherTitle() {
        val titles = listOf(title("1", type = "movie"), title("1", type = "series"))

        val deck = deckOf(titles, opened = title("1", type = "series"))

        assertEquals(listOf("movie:1", "series:1"), deck.items.map { it.posterKey })
        assertEquals(1, deck.initialIndex)
    }

    @Test
    fun titlesThatCannotBeOpenedAreLeftOut() {
        val titles = listOf(title(""), title("a"), title("  "), title("x", type = ""), title("b"))

        val deck = deckOf(titles, opened = title("b"))

        assertEquals(listOf("a", "b"), deck.items.map { it.preview.id })
        assertEquals(1, deck.initialIndex)
    }

    @Test
    fun openedTitleIsMatchedByItsKeyAlone() {
        val deck = deckOf(listOf(title("a"), title("b", name = "Listed")), opened = title("b", name = "Clicked"))

        assertEquals(1, deck.initialIndex)
        assertEquals("Listed", deck.items[1].preview.name)
    }

    @Test
    fun noDeckWithoutTheOpenedTitle() {
        assertNull(CinemaDeck.of("row", listOf(title("a"), title("b")), opened = title("c")))
        assertNull(CinemaDeck.of("row", listOf(title("a")), opened = title("a", type = "series")))
        assertNull(CinemaDeck.of("row", listOf(title("")), opened = title("")))
        assertNull(CinemaDeck.of("row", emptyList(), opened = title("a")))
    }

    @Test
    fun deckRejectsAnIndexOutsideIt() {
        val items = listOf(CinemaItem("movie:a", title("a")))

        assertFailsWith<IllegalArgumentException> { CinemaDeck(source = null, items = items, initialIndex = 1) }
        assertFailsWith<IllegalArgumentException> { CinemaDeck(source = null, items = items, initialIndex = -1) }
        assertFailsWith<IllegalArgumentException> { CinemaDeck(source = null, items = emptyList(), initialIndex = 0) }
    }

    @Test
    fun singleDeckHoldsOneTitleAndNoSource() {
        val deck = CinemaDeck.single(title("a"))

        assertNull(deck.source)
        assertEquals(listOf(CinemaItem("movie:a", title("a"))), deck.items)
        assertEquals(0, deck.initialIndex)
        assertEquals("poster", CinemaDeck.single(title("a"), posterKey = "poster").items.single().posterKey)
    }

    @Test
    fun offerIsConsumedOnce() {
        CinemaDeckHolder.offer("row", listOf(title("a"), title("b")), opened = title("b"))

        val deck = assertNotNull(CinemaDeckHolder.consume())
        assertEquals("row", deck.source)
        assertEquals(1, deck.initialIndex)
        assertNull(CinemaDeckHolder.consume())
    }

    @Test
    fun nothingToConsumeWithoutAnOffer() {
        assertNull(CinemaDeckHolder.consume())
    }

    @Test
    fun laterOfferReplacesAnEarlierOne() {
        CinemaDeckHolder.offer("first", listOf(title("a")), opened = title("a"))
        CinemaDeckHolder.offer("second", listOf(title("b")), opened = title("b"))
        assertEquals("second", CinemaDeckHolder.consume()?.source)

        // Even one that makes no deck: the click it belongs to must not get the list of another.
        CinemaDeckHolder.offer("first", listOf(title("a")), opened = title("a"))
        CinemaDeckHolder.offer("second", listOf(title("b")), opened = title("c"))
        assertNull(CinemaDeckHolder.consume())
    }

    @Test
    fun returnTargetIsOnlyForTheListTheCardCameFrom() {
        assertNull(CinemaReturnTarget.posterKeyFor("row"))

        CinemaReturnTarget.set(card, "row", "movie:a")
        assertEquals("movie:a", CinemaReturnTarget.posterKeyFor("row"))
        assertNull(CinemaReturnTarget.posterKeyFor("other row"))

        CinemaReturnTarget.set(card, "row", "movie:b")
        assertEquals("movie:b", CinemaReturnTarget.posterKeyFor("row"))
    }

    @Test
    fun cardOpenedOnTopTakesTheReturnTargetOver() {
        CinemaReturnTarget.set(card, "row", "movie:a")
        CinemaReturnTarget.set(cardOnTop, "rail", "movie:b")

        assertNull(CinemaReturnTarget.posterKeyFor("row"))
        assertEquals("movie:b", CinemaReturnTarget.posterKeyFor("rail"))
    }

    @Test
    fun cardWithoutAListLeavesNoReturnTarget() {
        CinemaReturnTarget.set(card, "row", "movie:a")
        CinemaReturnTarget.set(cardOnTop, source = null, posterKey = "movie:b")

        assertNull(CinemaReturnTarget.posterKeyFor("row"))
    }

    @Test
    fun returnTargetIsClearedByItsOwnerOnly() {
        CinemaReturnTarget.set(card, "row", "movie:a")
        CinemaReturnTarget.set(cardOnTop, "rail", "movie:b")

        CinemaReturnTarget.clear(card)
        assertEquals("movie:b", CinemaReturnTarget.posterKeyFor("rail"))

        CinemaReturnTarget.clear(cardOnTop)
        assertNull(CinemaReturnTarget.posterKeyFor("rail"))
    }

    @Test
    fun cardBelowTakesTheReturnTargetBackWhileTheOneOnTopCloses() {
        CinemaReturnTarget.set(card, "row", "movie:a")
        CinemaReturnTarget.set(cardOnTop, "rail", "movie:b")
        CinemaReturnTarget.set(card, "row", "movie:a")

        CinemaReturnTarget.clear(cardOnTop)

        assertEquals("movie:a", CinemaReturnTarget.posterKeyFor("row"))
    }

    @Test
    fun openedTitleKeepsTheRouteItWasOpenedWith() {
        // Its poster has the TMDB id that was looked up on the way here.
        val route = DetailRoute(type = "movie", id = "tt1", title = "A", initialSeasonNumber = 2)
        val session = session(route, listOf(title("tmdb:1"), title("tt2")), opened = title("tmdb:1"))

        assertEquals(0, session.page)
        assertSame(route, session.knownRoute(0))
        session.page = 1
        assertSame(route, session.knownRoute(0))
    }

    @Test
    fun neighboursRouteIsKnownFromItsPreview() {
        val session = session(
            route = DetailRoute(type = "movie", id = "tt1"),
            titles = listOf(title("tt1"), title("tt2", type = "series", name = "Two")),
            opened = title("tt1"),
        )

        val route = assertNotNull(session.knownRoute(1))
        assertEquals(DetailRoute(type = "series", id = "tt2", title = "Two"), route)
        assertSame(route, session.knownRoute(1))
    }

    @Test
    fun neighbourWithATmdbIdHasToBeLookedUp() {
        val session = session(
            route = DetailRoute(type = "movie", id = "tt1"),
            titles = listOf(title("tt1"), title("tmdb:2")),
            opened = title("tt1"),
        )

        assertNull(session.knownRoute(1))
    }

    @Test
    fun navigationHandsTheOfferedListToTheDetailsRoute() {
        val navigation = CinemaNavigationState()
        val route = DetailRoute(type = "movie", id = "b")
        CinemaDeckHolder.offer("row", listOf(title("a"), title("b")), opened = title("b"))

        navigation.navigate(from = TabsRoute, to = route)

        val session = navigation.session(route)
        assertSame(route, session.route)
        assertEquals("row", session.deck.source)
        assertEquals(1, session.page)
        assertNull(session.anchorBounds)
        assertSame(session, navigation.session(route))
        assertNull(CinemaDeckHolder.consume())
    }

    @Test
    fun deckGrowsWithItsListButKeepsItsCardsInPlace() {
        val cards = deckOf(listOf(title("a"), title("b")), opened = title("b")).items

        val grown = assertNotNull(cards.grownTo(listOf(title("a"), title("c"), title("b"), title("d"))))

        assertEquals(listOf("a", "b", "c", "d"), grown.map { it.preview.id })
        assertSame(cards, cards.grownTo(listOf(title("a"), title("b"))))
    }

    @Test
    fun deckDoesNotGrowWithAnotherList() {
        val cards = deckOf(listOf(title("a"), title("b")), opened = title("b")).items

        assertNull(cards.grownTo(listOf(title("a"), title("c"))))
        assertNull(cards.grownTo(emptyList()))
    }

    @Test
    fun offerSurvivesTheLookupOfItsTmdbId() {
        val navigation = CinemaNavigationState()
        val slow = DetailRoute(type = "movie", id = "tt9")
        CinemaDeckHolder.offer("row", listOf(title("a"), title("tmdb:9")), opened = title("tmdb:9"))
        navigation.navigate(from = TabsRoute, to = slow)

        // The TMDB title was looked up and opens under its IMDb id.
        assertEquals("row", navigation.session(slow).deck.source)
    }

    @Test
    fun sameTitleTwiceOnTheStackKeepsBothDecks() {
        val navigation = CinemaNavigationState()
        val route = DetailRoute(type = "movie", id = "a")
        CinemaDeckHolder.offer("first", listOf(title("a"), title("b")), opened = title("a"))
        navigation.navigate(from = TabsRoute, to = route)
        CinemaDeckHolder.offer("second", listOf(title("c"), title("a")), opened = title("a"))
        navigation.navigate(from = DetailRoute(type = "movie", id = "b"), to = route)

        assertEquals("second", navigation.session(route).deck.source)
        assertEquals(1, navigation.session(route).ordinal)
        navigation.pop(route)
        assertEquals("first", navigation.session(route).deck.source)
        assertEquals(0, navigation.session(route).ordinal)
    }

    @Test
    fun navigationToAnotherPageDropsTheOffer() {
        CinemaDeckHolder.offer("row", listOf(title("a")), opened = title("a"))

        CinemaNavigationState().navigate(from = null, to = TabsRoute)

        assertNull(CinemaDeckHolder.consume())
    }

    private fun title(id: String, type: String = "movie", name: String = id) =
        MetaPreview(id = id, type = type, name = name)

    private fun deckOf(titles: List<MetaPreview>, opened: MetaPreview): CinemaDeck =
        assertNotNull(CinemaDeck.of("row", titles, opened))

    private fun session(route: DetailRoute, titles: List<MetaPreview>, opened: MetaPreview) =
        CinemaSession(route, anchor = null, deck = deckOf(titles, opened))
}

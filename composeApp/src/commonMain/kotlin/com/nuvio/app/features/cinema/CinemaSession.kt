package com.nuvio.app.features.cinema

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.navigation.AppRoute
import com.nuvio.app.navigation.DetailRoute
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What an open details card remembers for as long as its route is on the back stack. */
internal class CinemaSession(
    val route: DetailRoute,
    anchor: PosterZoomAnchor?,
    val deck: CinemaDeck,
    /** How many cards of the same title are below this one on the back stack. */
    val ordinal: Int = 0,
) {
    /** Where the card was opened from, in root coordinates. */
    val anchorBounds: Rect? = anchor?.boundsInRoot
    val anchorCorner: Dp? = anchor?.cornerRadius

    /** The poster the card grows out of. Let go once the card is open, as it holds on to its list. */
    var openingSource: PosterLiftSource? = anchor?.source
        private set

    /** The cards of the deck, and those that joined it since. */
    var items: List<CinemaItem> by mutableStateOf(deck.items)

    /** The title the card shows, or was last swiped to. */
    var page: Int = deck.initialIndex

    /** True once the card has opened; from then on it returns to view without flying in. */
    var hasOpened: Boolean = false

    /** True while the card fills the screen, so that a page returned to does not grow again. */
    var isFullScreen: Boolean = false

    private var measuredWidth = 0
    private var knownStatusBar = 0

    /**
     * Height the card keeps clear for the status bar in a host of [width]. The player hides the bar
     * and shows it again only after its page is gone, which must not move the card.
     */
    fun statusBar(width: Int, current: Int): Int {
        if (width != measuredWidth) {
            // Turned or unfolded: the lists show other posters now than when the card was opened.
            if (measuredWidth != 0) forgetCinemaListWindows()
            measuredWidth = width
            knownStatusBar = 0
        }
        if (current > 0) knownStatusBar = current
        return knownStatusBar
    }

    /** True once the card was let go of after a pull, and closes while it is still moving. */
    var isLetGo: Boolean = false

    /** Goes up when the title the card was opened for is opened again from another card's page. */
    var reopenings: Int by mutableIntStateOf(0)

    private val routes = HashMap<Int, DetailRoute>()

    fun releaseOpeningSource() {
        openingSource = null
    }

    /** The details route of the title at [index], or null while its id still has to be looked up. */
    fun knownRoute(index: Int): DetailRoute? {
        if (index == deck.initialIndex) return route
        routes[index]?.let { return it }
        val preview = items[index].preview
        if (preview.id.startsWith(TmdbPrefix)) return null
        return remember(index, preview.id)
    }

    /** As opening a title from a list does: TMDB ids are swapped for the IMDb id the page works with. */
    suspend fun resolveRoute(index: Int): DetailRoute {
        knownRoute(index)?.let { return it }
        val preview = items[index].preview
        val tmdbId = preview.id.removePrefix(TmdbPrefix).toIntOrNull()
        val id = tmdbId?.let { TmdbService.tmdbToImdb(tmdbId = it, mediaType = preview.type) }
        // A lookup that was cut short or failed says nothing about the title; ask again next time.
        currentCoroutineContext().ensureActive()
        return if (id != null) remember(index, id) else DetailRoute(preview.type, preview.id, preview.name)
    }

    private fun remember(index: Int, id: String): DetailRoute {
        val preview = items[index].preview
        return DetailRoute(type = preview.type, id = id, title = preview.name).also { routes[index] = it }
    }

    private companion object {
        const val TmdbPrefix = "tmdb:"
    }
}

/** Turns poster clicks into [CinemaSession]s: what was clicked, and which titles are next to it. */
internal class CinemaNavigationState {
    private var pendingAnchor: PosterZoomAnchor? = null
    private var pendingSince: TimeMark? = null

    /** By route; the same title can be on the back stack more than once, the latest last. */
    private val sessions = HashMap<DetailRoute, ArrayDeque<CinemaSession>>()

    fun prepare(anchor: PosterZoomAnchor) {
        pendingAnchor = anchor
        pendingSince = TimeSource.Monotonic.markNow()
    }

    fun navigate(from: AppRoute?, to: AppRoute) {
        val anchor = pendingAnchor?.takeIf { pendingSince?.elapsedNow()?.let { it < CinemaOfferLifetime } == true }
        val deck = CinemaDeckHolder.consume()
        pendingAnchor = null
        pendingSince = null
        if (to !is DetailRoute || from == to) return
        // What was offered may be of a title that is still being looked up, while another one opens.
        val ownAnchor = anchor?.takeIf { it.source?.posterKey?.let { key -> to.matches(key) } != false }
        val ownDeck = deck?.takeIf { to.matches(it.items[it.initialIndex].posterKey) }
        val open = sessions.getOrPut(to) { ArrayDeque() }
        open.addLast(
            CinemaSession(
                route = to,
                anchor = ownAnchor,
                deck = ownDeck ?: to.defaultDeck(ownAnchor?.source?.posterKey),
                ordinal = (open.lastOrNull()?.ordinal ?: -1) + 1,
            ),
        )
    }

    /** The open card goes back to the title it was opened for, instead of the same page opening twice. */
    fun reopen(route: AppRoute): Boolean {
        val session = sessions[route as? DetailRoute ?: return false]?.lastOrNull() ?: return false
        CinemaDeckHolder.consume()
        pendingAnchor = null
        pendingSince = null
        session.reopenings++
        return true
    }

    fun session(route: DetailRoute): CinemaSession =
        sessions.getOrPut(route) {
            val session = CinemaSession(route, anchor = null, deck = route.defaultDeck(posterKey = null))
            // Not opened just now, but found on the back stack: it is simply there.
            session.hasOpened = true
            ArrayDeque(listOf(session))
        }.last()

    /** Forgets all cards but those of [routes], the back stack this state is taken up for. */
    fun retain(routes: Set<DetailRoute>) {
        sessions.keys.retainAll(routes)
    }

    /** [route] is about to leave the top of the back stack. Its last session stays until [dispose]. */
    fun pop(route: DetailRoute) {
        sessions[route]?.let { if (it.size > 1) it.removeLast() }
    }

    fun dispose(route: DetailRoute) {
        sessions.remove(route)
    }

    companion object {
        /** Outlives the activity, whose back stack is restored without the decks. */
        val shared = CinemaNavigationState()
    }

    /** Whether the poster with [posterKey] opens this route; TMDB ids may have been swapped for another. */
    private fun DetailRoute.matches(posterKey: String): Boolean =
        posterKey == "$type:$id" || posterKey.startsWith("$type:tmdb:")

    /** A title opened by itself, e.g. from a link: a card without neighbours. */
    private fun DetailRoute.defaultDeck(posterKey: String?): CinemaDeck = CinemaDeck.single(
        preview = MetaDetailsRepository.listedPreview(type, id)
            ?: MetaPreview(id = id, type = type, name = title.orEmpty()),
        posterKey = posterKey ?: "$type:$id",
    )
}

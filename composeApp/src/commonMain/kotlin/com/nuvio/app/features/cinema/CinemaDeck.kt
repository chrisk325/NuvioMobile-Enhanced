package com.nuvio.app.features.cinema

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.servers.ServerCatalog
import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** One title of a [CinemaDeck]. [posterKey] is the key its poster was drawn with in the list. */
internal data class CinemaItem(
    val posterKey: String,
    val preview: MetaPreview,
)

/**
 * The titles a details card can be swiped through: the ones listed next to the poster it was opened
 * from, in the same order. [source] names the list, so that it can scroll back to the title the
 * card is closed on.
 */
internal data class CinemaDeck(
    val source: String?,
    val items: List<CinemaItem>,
    val initialIndex: Int,
    val feed: CinemaDeckFeed? = null,
) {
    init {
        require(initialIndex in items.indices) { "The opened title must be in its deck" }
    }

    companion object {
        /** A deck of [previews] opened on [opened], or null if that title isn't among them. */
        fun of(
            source: String?,
            previews: List<MetaPreview>,
            opened: MetaPreview,
            feed: CinemaDeckFeed? = null,
        ): CinemaDeck? {
            val items = previews.toCinemaItems()
            val openedKey = opened.stableKey()
            val index = items.indexOfFirst { it.posterKey == openedKey }
            return if (index >= 0) CinemaDeck(source, items, index, feed) else null
        }

        fun single(preview: MetaPreview, posterKey: String = preview.stableKey()): CinemaDeck =
            CinemaDeck(source = null, items = listOf(CinemaItem(posterKey, preview)), initialIndex = 0)
    }
}

/** The titles that can be a card. A media server's collection opens a catalog instead of a page. */
private fun List<MetaPreview>.toCinemaItems(): List<CinemaItem> = asSequence()
    .filter { it.id.isNotBlank() && it.type.isNotBlank() && ServerCatalog.collectionTarget(it) == null }
    .distinctBy { it.stableKey() }
    .map { CinemaItem(posterKey = it.stableKey(), preview = it) }
    .toList()

/**
 * The list behind a deck, for lists that load more titles as they are scrolled: swiping the cards
 * towards the end loads the next page just the same, and its titles join the deck.
 */
internal class CinemaDeckFeed(
    val state: Flow<State>,
    /** Loads the page after the last one, into the list itself. */
    val loadMore: () -> Unit,
) {
    /**
     * [titles] is all the list has loaded. [nextPage] is any value that tells the next page to load
     * from the one before it, or null once there is nothing more to load. It must not change back
     * and forth over a page that fails to load, as every change asks for the page again.
     */
    data class State(val titles: List<MetaPreview>, val nextPage: Int?)
}

/**
 * These cards followed by the titles [listed] has beyond them, or null if [listed] is another list
 * by now. Cards never move or leave, whatever the list does.
 */
internal fun List<CinemaItem>.grownTo(listed: List<MetaPreview>): List<CinemaItem>? {
    val known = mapTo(HashSet(size)) { it.posterKey }
    val (shown, added) = listed.toCinemaItems().partition { it.posterKey in known }
    return when {
        shown.size < size -> null
        added.isEmpty() -> this
        else -> this + added
    }
}

/** Opening some titles waits for an id lookup first, so what a click offers outlives it for a while. */
internal val CinemaOfferLifetime = 15.seconds

/**
 * Hand-off slot between the list a poster is clicked in and the page the click opens. The list
 * offers its titles right before it reports the click; the navigation that follows takes them.
 */
internal object CinemaDeckHolder {
    private var pending: CinemaDeck? = null
    private var pendingSince: TimeMark? = null

    /** Call from a poster's click handler, before the callback that opens [opened]. */
    fun offer(
        source: String?,
        previews: List<MetaPreview>,
        opened: MetaPreview,
        feed: CinemaDeckFeed? = null,
    ) {
        pending = CinemaDeck.of(source, previews, opened, feed)
        pendingSince = TimeSource.Monotonic.markNow()
    }

    fun consume(): CinemaDeck? {
        val deck = pending?.takeIf { pendingSince?.elapsedNow()?.let { it < CinemaOfferLifetime } == true }
        pending = null
        pendingSince = null
        return deck
    }
}

/**
 * The title a details card was swiped to, for the list it came from. The list leaves the screen
 * while the card is open and is built again as the card closes, which is when it reads this and
 * scrolls to the title, so that the card has its poster to shrink into.
 */
internal object CinemaReturnTarget {
    private var owner: Any? = null
    private var source: String? = null
    private var posterKey: String? = null

    /** [owner] is the card; a card opened from another one's page takes over, and hands back later. */
    fun set(owner: Any, source: String?, posterKey: String) {
        this.owner = owner
        this.source = source
        this.posterKey = posterKey.takeIf { source != null }
    }

    /** The poster the list named [source] should show, or null if the card belongs to another list. */
    fun posterKeyFor(source: String): String? = posterKey.takeIf { this.source == source }

    /** Does nothing if another card has taken over since. */
    fun clear(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        source = null
        posterKey = null
    }
}

package com.nuvio.app.features.streams

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.app.core.ui.nuvioAnimateItem

/** How long the results take to come in once the page is open. */
internal const val StreamsAppearMillis = 200

/** A page transition that was interrupted may never report its end; the results do not wait longer. */
internal const val StreamsSettleTimeoutMillis = 1_000L

/** The results as they come in, [progress] from 0 to 1, painted once for all of it. */
internal fun Modifier.streamsAppear(progress: () -> Float): Modifier = graphicsLayer {
    val shown = progress()
    if (shown < 1f) {
        alpha = shown
        compositingStrategy = CompositingStrategy.Offscreen
    }
}

/**
 * Motion for a stream list item: a new result fades in, and results already shown glide to their
 * new place (the app's list placement spring) instead of jumping when an addon answers. Removed
 * results leave at once, so a fading-out card never overlaps the card taking its place.
 */
internal fun LazyItemScope.streamItemMotion(): Modifier = nuvioAnimateItem(fadeOut = false)

/**
 * Lazy-list keys for [streams] that follow each stream rather than its position, so a result keeps
 * its key when results arrive above it, and the list can move it instead of re-creating it. Equal
 * streams (the same link from two places) are told apart by how many came before them.
 */
internal fun stableStreamCardKeys(prefix: String, streams: List<StreamItem>): List<String> {
    val seen = HashMap<String, Int>(streams.size)
    return streams.map { stream ->
        val identity = buildString {
            append(stream.url ?: stream.infoHash ?: stream.clientResolve?.infoHash ?: stream.streamLabel)
            stream.externalUrl?.let {
                append(':')
                append(it)
            }
        }
        val occurrence = seen[identity] ?: 0
        seen[identity] = occurrence + 1
        "$prefix:$identity#$occurrence"
    }
}

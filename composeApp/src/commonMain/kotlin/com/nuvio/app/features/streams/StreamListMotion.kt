package com.nuvio.app.features.streams

import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.Modifier

private const val StreamItemFadeInMillis = 260

/**
 * Motion for a stream list item: a new result fades in, and results already shown glide to their
 * new place (the default placement spring) instead of jumping when an addon answers. Removed
 * results leave at once, so a fading-out card never overlaps the card taking its place.
 */
internal fun LazyItemScope.streamItemMotion(): Modifier =
    Modifier.animateItem(
        fadeInSpec = tween(durationMillis = StreamItemFadeInMillis),
        fadeOutSpec = null,
    )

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

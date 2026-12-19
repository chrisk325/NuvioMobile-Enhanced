package com.nuvio.app.features.shorts

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.home.MetaPreview
import kotlinx.serialization.Serializable

enum class ShortsReasonKind {
    /** Similar to something in Continue Watching or the trackers' watch history. */
    Watched,

    /** Similar to something liked in Shorts. */
    Liked,

    /** No history to go on yet: a popular title from the home catalogs. */
    Popular,
}

data class ShortsReason(
    val kind: ShortsReasonKind,
    val sourceTitle: String? = null,
)

data class ShortsItem(
    val key: String,
    val preview: MetaPreview,
    val reason: ShortsReason,
)

data class ShortsUiState(
    val isNavigationEnabled: Boolean = true,
    val items: List<ShortsItem> = emptyList(),
    /** Full metadata for the items fetched so far, by [ShortsItem.key]. */
    val metaByKey: Map<String, MetaDetails> = emptyMap(),
    val likedKeys: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasLoaded: Boolean = false,
)

@Serializable
internal data class StoredShortsLike(
    val type: String,
    val id: String,
    val name: String,
    val poster: String? = null,
    val likedAtEpochMs: Long = 0L,
)

internal fun shortsKey(type: String, id: String): String = "${normalizeShortsType(type)}:$id"

internal fun normalizeShortsType(type: String): String = when (type.trim().lowercase()) {
    "movie", "film" -> "movie"
    "series", "show", "tv", "tvshow" -> "series"
    else -> type.trim().lowercase()
}

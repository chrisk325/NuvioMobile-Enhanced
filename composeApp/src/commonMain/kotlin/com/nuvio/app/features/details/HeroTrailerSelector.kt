package com.nuvio.app.features.details

/**
 * Picks the trailer to play in the hero: the best YouTube trailer when YouTube trailers can play
 * in the app, otherwise (or when there's none) the best trailer with a direct URL.
 */
internal fun selectHeroTrailer(
    trailers: List<MetaTrailer>,
    youTubePlaybackEnabled: Boolean = true,
): MetaTrailer? =
    (if (youTubePlaybackEnabled) bestHeroTrailer(trailers) { it.isPlayableYouTubeTrailerCandidate() } else null)
        ?: bestHeroTrailer(trailers) { it.isDirect }

private inline fun bestHeroTrailer(
    trailers: List<MetaTrailer>,
    crossinline isCandidate: (MetaTrailer) -> Boolean,
): MetaTrailer? =
    trailers
        .asSequence()
        .filter { isCandidate(it) }
        .distinctBy { it.key }
        .maxWithOrNull(
            compareBy<MetaTrailer>(
                { it.heroTrailerPriority() },
                { it.publishedAt.orEmpty() },
                { it.size ?: 0 },
                { it.name },
            ),
        )

internal fun MetaTrailer.youtubePlaybackUrl(): String =
    key.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        ?: "https://www.youtube.com/watch?v=$key"

private fun MetaTrailer.isPlayableYouTubeTrailerCandidate(): Boolean =
    !isDirect && key.isNotBlank() && site.equals("YouTube", ignoreCase = true)

private fun MetaTrailer.heroTrailerPriority(): Int {
    val isSeriesTrailer = seasonNumber != null
    val isTrailerType = type.equals("Trailer", ignoreCase = true)
    return when {
        !isSeriesTrailer && isTrailerType && official -> 70
        !isSeriesTrailer && isTrailerType -> 60
        !isSeriesTrailer && official -> 50
        !isSeriesTrailer -> 40
        isTrailerType && official -> 30
        isTrailerType -> 20
        official -> 10
        else -> 0
    }
}

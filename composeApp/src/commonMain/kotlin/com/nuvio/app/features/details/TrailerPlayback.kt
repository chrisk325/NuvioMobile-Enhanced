package com.nuvio.app.features.details

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource

/**
 * Whether this trailer plays in the app's trailer player. A direct URL plays in every build; a
 * YouTube trailer only where it can be resolved in the app, otherwise its watch page opens.
 */
internal fun MetaTrailer.playsInApp(): Boolean =
    isDirect || (
        AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP &&
            AppFeaturePolicy.youTubeTrailerPlaybackEnabled
        )

/** The source to play: the direct URL as is, or the YouTube video resolved on the device. */
internal suspend fun MetaTrailer.resolvePlaybackSource(): TrailerPlaybackSource? {
    directUrl?.let { return TrailerPlaybackSource(videoUrl = it) }
    if (!AppFeaturePolicy.youTubeTrailerPlaybackEnabled) return null
    return TrailerPlaybackResolver.resolveFromYouTubeUrl(youtubePlaybackUrl())
}

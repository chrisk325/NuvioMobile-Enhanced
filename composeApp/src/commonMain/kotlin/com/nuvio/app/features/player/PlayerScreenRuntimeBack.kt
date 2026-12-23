package com.nuvio.app.features.player

/** The episode the player is on, which may no longer be the one it was opened with. */
data class PlayerEpisodeTarget(
    val videoId: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
    val episodeThumbnail: String?,
)

/** While a source loads or after it failed, back opens the streams page the player replaced. */
internal val PlayerScreenRuntime.backOpensStreams: Boolean
    get() = args.onBackToStreams != null && (!initialLoadCompleted || errorMessage != null)

internal fun PlayerScreenRuntime.exitPlayer() {
    val openStreams = args.onBackToStreams.takeIf { backOpensStreams }
    flushWatchProgress()
    if (openStreams == null) {
        args.onBack()
        return
    }
    openStreams(
        PlayerEpisodeTarget(
            videoId = activeVideoId,
            seasonNumber = activeSeasonNumber,
            episodeNumber = activeEpisodeNumber,
            episodeTitle = activeEpisodeTitle,
            episodeThumbnail = activeEpisodeThumbnail,
        ),
    )
}

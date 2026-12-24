package com.nuvio.app.features.trailer

expect object TrailerPlaybackResolver {
    suspend fun resolveFromYouTubeUrl(youtubeUrl: String): TrailerPlaybackSource?

    /** One URL with video and audio together, for playing a YouTube video as a stream. */
    suspend fun resolveSingleUrlFromYouTubeUrl(youtubeUrl: String): String?

    /** One URL to play a YouTube video's sound from, without the picture where the platform allows. */
    suspend fun resolveAudioFromYouTubeUrl(youtubeUrl: String): String?
}

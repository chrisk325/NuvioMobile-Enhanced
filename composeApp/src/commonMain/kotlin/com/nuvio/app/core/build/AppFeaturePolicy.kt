package com.nuvio.app.core.build

enum class TrailerPlaybackMode {
    IN_APP,
    EXTERNAL,
}

expect object AppFeaturePolicy {
    val pluginsEnabled: Boolean
    val supportersContributorsPageEnabled: Boolean
    val donationActionsEnabled: Boolean
    val donationProgressEnabled: Boolean
    val accountDeletionEnabled: Boolean
    val personalMediaAddonCopyEnabled: Boolean
    val p2pEnabled: Boolean
    /** Built-in Usenet sources and NZB playback; needs the Usenet engine, which runs only on Android. */
    val usenetEnabled: Boolean
    val trailerPlaybackMode: TrailerPlaybackMode
    /**
     * Whether YouTube trailers can be resolved and played in the app. Trailers with a direct
     * http(s) URL play in the app in every build; without this, YouTube ones open the watch page.
     */
    val youTubeTrailerPlaybackEnabled: Boolean
    val heroTrailerPlaybackSupported: Boolean
    val inAppUpdaterEnabled: Boolean
    val imdbRatingLogoEnabled: Boolean
    val mediaPlaybackForegroundServiceEnabled: Boolean
    val downloadForegroundServiceEnabled: Boolean
    val customServerConnectionsEnabled: Boolean
}

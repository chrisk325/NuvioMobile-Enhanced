package com.nuvio.app.features.shorts

/** Shorts settings and likes, kept per profile. */
internal expect object ShortsStorage {
    fun loadNavigationEnabled(): Boolean?
    fun saveNavigationEnabled(enabled: Boolean)
    fun loadLikesBlob(): String?
    fun saveLikesBlob(blob: String)

    /** Tells the native iOS tab bar whether to show the Shorts tab. Does nothing on Android. */
    fun publishNavigationVisibility(visible: Boolean)
}

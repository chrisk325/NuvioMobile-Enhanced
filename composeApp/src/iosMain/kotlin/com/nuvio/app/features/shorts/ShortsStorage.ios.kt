package com.nuvio.app.features.shorts

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUserDefaults

internal actual object ShortsStorage {
    private const val navigationEnabledKey = "shorts_navigation_enabled"
    private const val likesBlobKey = "shorts_likes_blob"
    private const val nativeNavigationVisibleKey = "NuvioShortsNavigationVisible"
    private const val nativeNavigationDidChangeNotification = "NuvioShortsNavigationVisibilityDidChange"

    actual fun loadNavigationEnabled(): Boolean? {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = ProfileScopedKey.of(navigationEnabledKey)
        return if (defaults.objectForKey(key) == null) null else defaults.boolForKey(key)
    }

    actual fun saveNavigationEnabled(enabled: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(enabled, forKey = ProfileScopedKey.of(navigationEnabledKey))
    }

    actual fun loadLikesBlob(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(likesBlobKey))

    actual fun saveLikesBlob(blob: String) {
        NSUserDefaults.standardUserDefaults.setObject(blob, forKey = ProfileScopedKey.of(likesBlobKey))
    }

    actual fun publishNavigationVisibility(visible: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(visible, forKey = nativeNavigationVisibleKey)
        NSNotificationCenter.defaultCenter.postNotificationName(nativeNavigationDidChangeNotification, null)
    }
}

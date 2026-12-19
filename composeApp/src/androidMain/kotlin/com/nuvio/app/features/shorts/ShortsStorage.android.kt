package com.nuvio.app.features.shorts

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object ShortsStorage {
    private const val preferencesName = "nuvio_shorts"
    private const val navigationEnabledKey = "navigation_enabled"
    private const val likesBlobKey = "likes_blob"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadNavigationEnabled(): Boolean? {
        val preferences = preferences ?: return null
        val key = ProfileScopedKey.of(navigationEnabledKey)
        return if (preferences.contains(key)) preferences.getBoolean(key, true) else null
    }

    actual fun saveNavigationEnabled(enabled: Boolean) {
        preferences
            ?.edit()
            ?.putBoolean(ProfileScopedKey.of(navigationEnabledKey), enabled)
            ?.apply()
    }

    actual fun loadLikesBlob(): String? =
        preferences?.getString(ProfileScopedKey.of(likesBlobKey), null)

    actual fun saveLikesBlob(blob: String) {
        preferences
            ?.edit()
            ?.putString(ProfileScopedKey.of(likesBlobKey), blob)
            ?.apply()
    }

    actual fun publishNavigationVisibility(visible: Boolean) = Unit
}

package com.nuvio.app.features.aiometadata

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object AioMetadataStorage {
    private const val preferencesName = "nuvio_aiometadata_settings"
    private const val settingsKey = "aiometadata_settings"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual val isReady: Boolean
        get() = preferences != null

    actual fun load(): String? =
        preferences?.getString(ProfileScopedKey.of(settingsKey), null)

    actual fun save(value: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of(settingsKey), value)?.apply()
    }
}

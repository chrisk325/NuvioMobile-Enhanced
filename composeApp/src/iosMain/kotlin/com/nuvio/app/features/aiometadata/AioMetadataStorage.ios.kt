package com.nuvio.app.features.aiometadata

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object AioMetadataStorage {
    private const val settingsKey = "aiometadata_settings"

    actual val isReady: Boolean = true

    actual fun load(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(settingsKey))

    actual fun save(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = ProfileScopedKey.of(settingsKey))
    }
}

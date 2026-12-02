package com.nuvio.app.core.network

import platform.Foundation.NSUserDefaults

internal actual object AppUserAgentStorage {
    private const val userAgentKey = "custom_user_agent"

    actual fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(userAgentKey)

    actual fun save(value: String) {
        if (value.isEmpty()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(userAgentKey)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(value, forKey = userAgentKey)
        }
    }
}

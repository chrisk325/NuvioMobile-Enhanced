package com.nuvio.app.core.network

import platform.Foundation.NSUserDefaults

internal actual object LastPlayedStreamStorage {
    private const val streamKey = "network_tests_last_played_stream"

    actual fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(streamKey)

    actual fun save(value: String?) {
        if (value == null) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(streamKey)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(value, forKey = streamKey)
        }
    }
}

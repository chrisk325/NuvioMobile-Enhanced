package com.nuvio.app.core.network

import android.content.Context
import android.content.SharedPreferences

internal actual object LastPlayedStreamStorage {
    private const val preferencesName = "nuvio_network_tests"
    private const val streamKey = "last_played_stream"
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(streamKey, null)

    actual fun save(value: String?) {
        preferences?.edit()?.apply {
            if (value == null) remove(streamKey) else putString(streamKey, value)
        }?.apply()
    }
}

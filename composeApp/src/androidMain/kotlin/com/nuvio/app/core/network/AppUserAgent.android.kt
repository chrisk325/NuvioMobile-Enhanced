package com.nuvio.app.core.network

import android.content.Context
import android.content.SharedPreferences
import okhttp3.Interceptor
import okhttp3.Response

internal actual object AppUserAgentStorage {
    private const val preferencesName = "nuvio_network"
    private const val userAgentKey = "custom_user_agent"
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(userAgentKey, null)

    actual fun save(value: String) {
        preferences?.edit()?.apply {
            if (value.isEmpty()) remove(userAgentKey) else putString(userAgentKey, value)
        }?.apply()
    }
}

/** Adds the user's User-Agent to OkHttp requests that do not set one themselves. */
internal class AppUserAgentInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val agent = AppUserAgentRepository.custom
        if (agent == null || request.header("User-Agent") != null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("User-Agent", agent).build())
    }
}

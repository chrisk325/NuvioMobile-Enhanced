package com.nuvio.app.features.discord

import androidx.compose.ui.platform.UriHandler
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.WebSockets
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.WebKit.WKWebsiteDataRecord
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

internal actual object DiscordRpcPlatform {
    actual val isSupported: Boolean = true
    actual val osName: String = "iOS"

    actual fun openAuthorization(authorizeUrl: String, uriHandler: UriHandler) {
        val appUrl = NSURL.URLWithString(discordAppAuthorizeUrl(authorizeUrl))
        if (appUrl == null) {
            uriHandler.openUri(authorizeUrl)
            return
        }
        UIApplication.sharedApplication.openURL(
            url = appUrl,
            options = emptyMap<Any?, Any>(),
            completionHandler = { opened -> if (!opened) uriHandler.openUri(authorizeUrl) },
        )
    }

    actual fun clearLegacyLoginSession() {
        dispatch_async(dispatch_get_main_queue()) {
            val store = WKWebsiteDataStore.defaultDataStore()
            val types = WKWebsiteDataStore.allWebsiteDataTypes()
            store.fetchDataRecordsOfTypes(types) { records ->
                val discord = records.orEmpty()
                    .filterIsInstance<WKWebsiteDataRecord>()
                    .filter { it.displayName == "discord.com" }
                store.removeDataOfTypes(types, forDataRecords = discord, completionHandler = {})
            }
        }
    }
}

internal actual fun createDiscordGatewayHttpClient(): HttpClient = HttpClient(Darwin) {
    install(WebSockets)
}

package com.nuvio.app.features.discord

import android.os.Handler
import android.os.Looper
import android.webkit.WebStorage
import androidx.compose.ui.platform.UriHandler
import com.nuvio.app.core.logging.InAppLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import java.util.concurrent.TimeUnit

internal actual object DiscordRpcPlatform {
    actual val isSupported: Boolean = true
    actual val osName: String = "Android"

    actual fun openAuthorization(authorizeUrl: String, uriHandler: UriHandler) {
        runCatching { uriHandler.openUri(discordAppAuthorizeUrl(authorizeUrl)) }
            .recoverCatching { uriHandler.openUri(authorizeUrl) }
            .onFailure { InAppLogger.error("DiscordRPC", "No app can open the Discord login") }
    }

    actual fun clearLegacyLoginSession() {
        Handler(Looper.getMainLooper()).post {
            runCatching { WebStorage.getInstance().deleteOrigin("https://discord.com") }
        }
    }
}

internal actual fun createDiscordGatewayHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(WebSockets)
    engine {
        config {
            dns(com.nuvio.app.core.network.NuvioDns)
            connectTimeout(15, TimeUnit.SECONDS)
            readTimeout(0, TimeUnit.MILLISECONDS)
            writeTimeout(15, TimeUnit.SECONDS)
            retryOnConnectionFailure(true)
        }
    }
}

package com.nuvio.app.features.discord

import androidx.compose.ui.platform.UriHandler
import io.ktor.client.HttpClient

internal expect object DiscordRpcPlatform {
    val isSupported: Boolean
    val osName: String

    /** Opens the login in the Discord app, or in the browser if the app isn't installed. */
    fun openAuthorization(authorizeUrl: String, uriHandler: UriHandler)

    /** Removes the discord.com session that the old login page left in the app's web view. */
    fun clearLegacyLoginSession()
}

internal expect fun createDiscordGatewayHttpClient(): HttpClient

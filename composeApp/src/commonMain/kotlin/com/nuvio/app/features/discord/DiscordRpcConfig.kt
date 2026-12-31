package com.nuvio.app.features.discord

import com.nuvio.app.core.build.AppVersionConfig

internal object DiscordRpcConfig {
    /** The name Discord shows on the profile. */
    const val APP_NAME = "Kuvio"
    const val APPLICATION_ID = "1588098478528270459"
    const val DISCORD_API_URL = "https://discord.com/api/v10"
    const val AUTHORIZE_URL = "https://discord.com/oauth2/authorize"
    const val TOKEN_URL = "$DISCORD_API_URL/oauth2/token"
    const val OAUTH_SCOPES = "openid sdk.social_layer_presence"

    /**
     * Discord's redirect format for mobile apps. The scheme is unique to this application, so no other
     * app can take the callback. It is also declared in AndroidManifest.xml and Info.plist, and must be
     * listed under OAuth2 > Redirects in the Discord Developer Portal.
     */
    const val REDIRECT_SCHEME = "discord-$APPLICATION_ID"
    const val REDIRECT_URI = "$REDIRECT_SCHEME:/authorize/callback"

    const val KIZZY_API_URL = "https://kizzy-api.cjjdxhdjd.workers.dev"
    const val MAX_TEXT_LENGTH = 128
    const val MAX_BUTTON_LABEL_LENGTH = 32
    const val MAX_ASSET_KEY_LENGTH = 256
    const val MAX_ARTWORK_URL_LENGTH = 200

    /** Names of the images under Rich Presence > Art Assets in the Discord Developer Portal. */
    const val LOGO_ASSET = "nuvio"
    const val PLAY_ASSET = "play"
    const val PAUSE_ASSET = "pause"

    /** Discord's API requires clients to identify themselves in this format. */
    val userAgent: String
        get() = "DiscordBot (https://github.com/chrisk325/NuvioMobile-Enhanced, ${AppVersionConfig.VERSION_NAME})"

    fun metahubPosterUrl(imdbId: String): String = "https://images.metahub.space/poster/medium/$imdbId/img"
}

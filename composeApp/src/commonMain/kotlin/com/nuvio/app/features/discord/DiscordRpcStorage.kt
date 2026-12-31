package com.nuvio.app.features.discord

internal expect object DiscordRpcStorage {
    fun loadSettingsPayload(): String?
    fun saveSettingsPayload(payload: String)
    fun loadUserPayload(): String?
    fun saveUserPayload(payload: String?)
    fun loadCredentialsPayload(): String?
    fun saveCredentialsPayload(payload: String?)
    fun loadPendingLoginPayload(): String?
    fun savePendingLoginPayload(payload: String?)

    /** Deletes the account token that versions before the OAuth login stored. True if there was one. */
    fun removeLegacyToken(): Boolean
}

package com.nuvio.app.features.localaiostreams

import com.nuvio.app.features.addons.AddonManifestParser
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/** Where AIOStreams on this device is. */
sealed interface LocalAioStreamsState {
    /** This build has no runtime, or not for this device. */
    data object Unavailable : LocalAioStreamsState
    data object Stopped : LocalAioStreamsState
    data class Starting(val step: String) : LocalAioStreamsState
    /** [networkAddress] is set while other devices can reach it. */
    data class Running(val port: Int, val networkAddress: String? = null) : LocalAioStreamsState
    data class Failed(val message: String) : LocalAioStreamsState
}

/** The configuration the app uses, to sign in on the configure page. */
data class LocalAioStreamsAccount(val uuid: String, val password: String, val encryptedPassword: String) {
    companion object {
        /** The admin user, who shares [password]: for the dashboard, SABnzbd, qBittorrent, WebDAV and the proxy. */
        const val ADMIN_USER = "admin"
    }
}

/**
 * AIOStreams running on this device, with its own usenet and torrent engine: only Android Full
 * builds carry it. It listens on loopback, and its addon joins the addon list as a built-in addon
 * while it runs. Nothing about it is synced.
 */
expect object LocalAioStreamsPlatform {
    val state: StateFlow<LocalAioStreamsState>
    val enabled: StateFlow<Boolean>

    /** Whether other devices on the network can reach it, as they can a hosted AIOStreams. */
    val allowNetwork: StateFlow<Boolean>
    val account: StateFlow<LocalAioStreamsAccount?>

    /** The addon's base URL (its manifest is `<url>/manifest.json`) while the server runs. */
    val addonBaseUrl: StateFlow<String?>

    /** Bumped when the configuration may have changed, so the manifest is read again. */
    val addonRevision: StateFlow<Int>

    /** The server's last lines. */
    val log: StateFlow<List<String>>

    fun isAvailable(): Boolean
    fun setEnabled(value: Boolean)
    fun setAllowNetwork(value: Boolean)
    fun restart()
    fun refreshAddon()
    fun resetConfiguration()

    /** The configure page on this device, signed in by UUID; the password is [account]'s. */
    fun configureUrl(): String?

    /** The dashboard, where the admin user changes the server's settings. */
    fun dashboardUrl(): String?

    /** The device's address on the local network, if it has one. */
    fun networkAddress(): String?
}

object LocalAioStreamsAddon {
    const val NAME = "AIOStreams (On device)"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The addon while the server runs, its manifest read again on each start or change. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val addon: StateFlow<ManagedAddon?> =
        combine(LocalAioStreamsPlatform.addonBaseUrl, LocalAioStreamsPlatform.addonRevision) { url, _ -> url }
            .mapLatest { baseUrl ->
                baseUrl ?: return@mapLatest null
                val manifestUrl = "$baseUrl/manifest.json"
                runCatching {
                    val payload = fetchAddonResponseText(manifestUrl, forceRefresh = true)
                    ManagedAddon(
                        manifestUrl = manifestUrl,
                        manifest = AddonManifestParser.parse(manifestUrl, payload),
                        userSetName = NAME,
                    )
                }.getOrElse { error ->
                    ManagedAddon(manifestUrl = manifestUrl, userSetName = NAME, errorMessage = error.message)
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, null)

    fun isLocalUrl(url: String): Boolean {
        val base = LocalAioStreamsPlatform.addonBaseUrl.value ?: return false
        return url.startsWith(base)
    }
}

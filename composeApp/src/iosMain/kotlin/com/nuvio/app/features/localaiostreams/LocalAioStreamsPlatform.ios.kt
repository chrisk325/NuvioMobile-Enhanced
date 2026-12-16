package com.nuvio.app.features.localaiostreams

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** iOS can't run other programs, so AIOStreams can't run on the device there. */
actual object LocalAioStreamsPlatform {
    actual val state: StateFlow<LocalAioStreamsState> = MutableStateFlow(LocalAioStreamsState.Unavailable)
    actual val enabled: StateFlow<Boolean> = MutableStateFlow(false)
    actual val allowNetwork: StateFlow<Boolean> = MutableStateFlow(false)
    actual val account: StateFlow<LocalAioStreamsAccount?> = MutableStateFlow(null)
    actual val addonBaseUrl: StateFlow<String?> = MutableStateFlow(null)
    actual val addonRevision: StateFlow<Int> = MutableStateFlow(0)
    actual val log: StateFlow<List<String>> = MutableStateFlow(emptyList())

    actual fun isAvailable(): Boolean = false
    actual fun setEnabled(value: Boolean) = Unit
    actual fun setAllowNetwork(value: Boolean) = Unit
    actual fun restart() = Unit
    actual fun refreshAddon() = Unit
    actual fun resetConfiguration() = Unit
    actual fun configureUrl(): String? = null
    actual fun dashboardUrl(): String? = null
    actual fun networkAddress(): String? = null
}

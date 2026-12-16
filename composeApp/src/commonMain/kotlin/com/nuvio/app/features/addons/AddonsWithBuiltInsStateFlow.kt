package com.nuvio.app.features.addons

import com.nuvio.app.features.aiometadata.AioMetadataRepository
import com.nuvio.app.features.aiometadata.AioMetadataIntegration
import com.nuvio.app.features.localaiostreams.LocalAioStreamsAddon
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The installed addons with the built-in ones added. Its [value] is worked out on every read, so
 * it is never behind either source, as a StateFlow made with `stateIn` can be.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class AddonsWithBuiltInsStateFlow(
    private val installed: StateFlow<AddonsUiState>,
) : StateFlow<AddonsUiState> {
    private val builtIn: StateFlow<ManagedAddon?> = AioMetadataRepository.addon

    /** AIOStreams running on this device (Android Full builds), while it runs. */
    private val localAioStreams: StateFlow<ManagedAddon?> = LocalAioStreamsAddon.addon

    override val value: AddonsUiState
        get() = merge(installed.value, builtIn.value, localAioStreams.value)

    override val replayCache: List<AddonsUiState>
        get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<AddonsUiState>): Nothing {
        combine(installed, builtIn, localAioStreams) { state, builtInAddon, local ->
            merge(state, builtInAddon, local)
        }.distinctUntilChanged().collect(collector)
        awaitCancellation()
    }

    private fun merge(state: AddonsUiState, builtInAddon: ManagedAddon?, local: ManagedAddon?): AddonsUiState {
        // AIOStreams on this device comes after everything the user installed.
        val withLocal = if (local == null) state.addons
            else state.addons.filterNot { LocalAioStreamsAddon.isLocalUrl(it.manifestUrl) } + local
        if (builtInAddon == null) return if (local == null) state else state.copy(addons = withLocal)
        val addons = if (AioMetadataIntegration.isPrimary()) {
            listOf(builtInAddon) + withLocal
        } else {
            withLocal + builtInAddon
        }
        return state.copy(addons = addons)
    }
}

package com.nuvio.app.features.addons

import com.nuvio.app.features.aiometadata.AioMetadataRepository
import com.nuvio.app.features.aiometadata.AioPlacement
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

    override val value: AddonsUiState
        get() = merge(installed.value, builtIn.value)

    override val replayCache: List<AddonsUiState>
        get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<AddonsUiState>): Nothing {
        combine(installed, builtIn) { state, builtInAddon -> merge(state, builtInAddon) }.distinctUntilChanged().collect(collector)
        awaitCancellation()
    }

    private fun merge(state: AddonsUiState, builtInAddon: ManagedAddon?): AddonsUiState {
        if (builtInAddon == null) return state
        val placement = AioMetadataRepository.settings.value.placement
        val addons = if (placement == AioPlacement.PRIMARY) {
            listOf(builtInAddon) + state.addons
        } else {
            state.addons + builtInAddon
        }
        return state.copy(addons = addons)
    }
}

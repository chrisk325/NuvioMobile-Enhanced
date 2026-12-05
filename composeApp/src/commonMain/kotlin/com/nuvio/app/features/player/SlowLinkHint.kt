package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_slow_link_hint_full
import nuvio.composeapp.generated.resources.player_slow_link_hint_partial
import org.jetbrains.compose.resources.stringResource

/**
 * The link is slower than the playing file, so no buffer can keep up. [pauseMinutes] is how long
 * a pause builds enough lead on disk; [smoothMinutes] is how much playback that lead then covers,
 * or -1 when it covers the rest of the title. Published by the platform's disk read-ahead.
 */
data class SlowLinkHint(
    val linkMbps: Int,
    val fileMbps: Int,
    val pauseMinutes: Int,
    val smoothMinutes: Int,
)

object SlowLinkHintState {
    private val mutableHint = MutableStateFlow<SlowLinkHint?>(null)
    val hint: StateFlow<SlowLinkHint?> = mutableHint.asStateFlow()

    fun publish(hint: SlowLinkHint?) {
        if (mutableHint.value != hint) mutableHint.value = hint
    }
}

/** The hint as text for the buffering overlay, or null when the link keeps up. */
@Composable
internal fun slowLinkHintMessage(): String? {
    val hint by SlowLinkHintState.hint.collectAsStateWithLifecycle()
    val current = hint ?: return null
    return if (current.smoothMinutes < 0) {
        stringResource(
            Res.string.player_slow_link_hint_full,
            current.linkMbps,
            current.fileMbps,
            current.pauseMinutes,
        )
    } else {
        stringResource(
            Res.string.player_slow_link_hint_partial,
            current.linkMbps,
            current.fileMbps,
            current.pauseMinutes,
            current.smoothMinutes,
        )
    }
}

package com.nuvio.app.features.streams

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.nuvio.app.core.ui.NuvioPosterZoomActionOverlay
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.glass.GlassBackdrop
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_copy_link
import nuvio.composeapp.generated.resources.streams_download_file
import nuvio.composeapp.generated.resources.streams_open_external_player
import nuvio.composeapp.generated.resources.streams_open_internal_player
import nuvio.composeapp.generated.resources.streams_pin_source
import nuvio.composeapp.generated.resources.streams_unpin_source
import org.jetbrains.compose.resources.stringResource

/** What was held on the streams page, and where it stands. */
internal sealed interface StreamHoldMenu {
    val anchor: PosterZoomAnchor?

    class Stream(val stream: StreamItem, override val anchor: PosterZoomAnchor?) : StreamHoldMenu

    class Source(val target: PinTarget, override val anchor: PosterZoomAnchor?) : StreamHoldMenu
}

/** Opens the menu of a held source. Null where sources cannot be pinned, as in the player. */
internal val LocalOpenSourceMenu = staticCompositionLocalOf<((PinTarget) -> Unit)?> { null }

/** The menu a held stream or source opens, over the blurred page. */
@Composable
internal fun StreamHoldMenuOverlay(
    menu: StreamHoldMenu,
    externalPlayerEnabled: Boolean,
    backdrop: GlassBackdrop,
    onDismissed: () -> Unit,
    onCopyLink: (StreamItem) -> Unit,
    onDownload: (StreamItem) -> Unit,
    onOpen: (StreamItem, openExternally: Boolean) -> Unit,
) {
    val title: String
    val actions: List<PosterZoomOverlayAction>
    when (menu) {
        is StreamHoldMenu.Source -> {
            title = menu.target.label
            actions = listOf(pinSourceAction(menu.target.key))
        }
        is StreamHoldMenu.Stream -> {
            val stream = menu.stream
            title = stream.streamLabel
            val pin = if (stream.addonId.isNotBlank() && !stream.isDirectDebridStream) {
                pinSourceAction(PinnedStreamSourcesRepository.sourceKeyFor(stream))
            } else {
                null
            }
            actions = listOfNotNull(
                pin,
                PosterZoomOverlayAction(
                    icon = Icons.Rounded.ContentCopy,
                    label = stringResource(Res.string.streams_copy_link),
                    startsGroup = true,
                    onSelected = { onCopyLink(stream) },
                ),
                PosterZoomOverlayAction(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = stringResource(
                        if (externalPlayerEnabled) {
                            Res.string.streams_open_internal_player
                        } else {
                            Res.string.streams_open_external_player
                        },
                    ),
                    onSelected = { onOpen(stream, !externalPlayerEnabled) },
                ),
                PosterZoomOverlayAction(
                    icon = Icons.Rounded.Download,
                    label = stringResource(Res.string.streams_download_file),
                    onSelected = { onDownload(stream) },
                ),
            )
        }
    }
    NuvioPosterZoomActionOverlay(
        imageUrl = null,
        title = title,
        anchor = menu.anchor,
        actions = actions,
        backdrop = backdrop,
        onDismissed = onDismissed,
    )
}

@Composable
private fun pinSourceAction(sourceKey: String): PosterZoomOverlayAction {
    val pinnedSourceIds by rememberPinnedStreamSourceIds()
    val isPinned = sourceKey in pinnedSourceIds
    return PosterZoomOverlayAction(
        icon = Icons.Rounded.PushPin,
        label = stringResource(if (isPinned) Res.string.streams_unpin_source else Res.string.streams_pin_source),
        onSelected = { PinnedStreamSourcesRepository.setPinned(sourceKey, !isPinned) },
    )
}

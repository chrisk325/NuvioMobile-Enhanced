package com.nuvio.app.features.streams

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.glass.softened
import com.nuvio.app.core.ui.heldCard
import com.nuvio.app.core.ui.hold
import com.nuvio.app.core.ui.rememberHeldCard
import coil3.compose.AsyncImage
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_best_match
import nuvio.composeapp.generated.resources.streams_best_match_play
import org.jetbrains.compose.resources.stringResource

/** Artwork behind the Best match card: the title's backdrop (or poster), set by the streams screen. */
internal val LocalBestMatchArtwork = staticCompositionLocalOf<String?> { null }

/** Whether stream cards draw the quality edge; set by the stream list from the user's setting. */
internal val LocalStreamQualityEdge = staticCompositionLocalOf { false }

/** Quality tiers the stream card edge tells apart at a glance. */
internal enum class StreamQualityTier { Premium, High, Standard }

internal fun streamQualityTier(info: SmartStreamInfo): StreamQualityTier? = when {
    info.hdr == SmartHdr.DOLBY_VISION -> StreamQualityTier.Premium
    info.resolution == SmartResolution.UHD4K && info.hdr != null -> StreamQualityTier.Premium
    info.resolution == SmartResolution.UHD4K || info.resolution == SmartResolution.FHD1080 -> StreamQualityTier.High
    info.resolution != null -> StreamQualityTier.Standard
    else -> null
}

private val PremiumEdgeColor = Color(0xFFE8C46A)
private val HighEdgeColor = Color(0xFFC9CED6)
private val StandardEdgeColor = Color.White.copy(alpha = 0.16f)

internal fun StreamQualityTier.edgeColor(): Color = when (this) {
    StreamQualityTier.Premium -> PremiumEdgeColor
    StreamQualityTier.High -> HighEdgeColor
    StreamQualityTier.Standard -> StandardEdgeColor
}

/**
 * A thin bar down the card's leading edge in its quality tier's colour. Put it after the card's
 * clip, so the bar follows the rounded corners. Does nothing while the setting is off or the
 * quality cannot be read.
 */
@Composable
internal fun Modifier.streamQualityEdge(stream: StreamItem): Modifier {
    if (!LocalStreamQualityEdge.current) return this
    val color = remember(stream) { streamQualityTier(SmartStreamQuality.cached(stream))?.edgeColor() }
        ?: return this
    return drawWithContent {
        drawContent()
        drawRect(color = color, size = Size(width = 3.dp.toPx(), height = size.height))
    }
}

/** "4K · Dolby Vision · Atmos · Remux · 18.2 GB": the strongest facts about a stream, in order. */
internal fun bestMatchQualityLine(info: SmartStreamInfo): String = listOfNotNull(
    info.resolution?.label,
    info.hdr?.label,
    when {
        SmartAudio.ATMOS in info.audio -> SmartAudio.ATMOS.label
        SmartAudio.DTS_TRUEHD in info.audio -> SmartAudio.DTS_TRUEHD.label
        SmartAudio.DOLBY_DIGITAL in info.audio -> SmartAudio.DOLBY_DIGITAL.label
        else -> null
    },
    info.source?.takeIf { it == SmartSource.REMUX || it == SmartSource.BLURAY }?.label,
    info.sizeBytes?.let(::formatSmartSize),
).joinToString(" · ")

/**
 * The Smart sorting pick, shown large above the list: the title's backdrop blurred behind it, the
 * stream's name, a one-line quality summary and a Play button. The whole card plays; a long press
 * opens the usual stream actions.
 */
@Composable
internal fun BestMatchStreamCard(
    stream: StreamItem,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val artwork = LocalBestMatchArtwork.current
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(18.dp)
    val info = remember(stream) { SmartStreamQuality.cached(stream) }
    val qualityLine = remember(info) { bestMatchQualityLine(info) }
    val held = if (onLongClick != null) rememberHeldCard() else null
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "bestMatchPressScale",
    )

    Box(
        modifier = modifier
            .then(if (held != null) Modifier.heldCard(held) else Modifier)
            .fillMaxWidth()
            .heightIn(min = 150.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(accent.copy(alpha = 0.18f).compositeOverBlack())
            .border(width = 1.dp, color = accent.copy(alpha = 0.55f), shape = shape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick?.let { longClick -> { held?.hold(18.dp, longClick) ?: longClick() } },
            ),
    ) {
        if (!artwork.isNullOrBlank()) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .softened(22.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.30f),
                        1f to Color.Black.copy(alpha = 0.82f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.streams_best_match).uppercase(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stream.addonName,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Text(
                text = stream.streamLabel,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = qualityLine,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (enabled) accent else accent.copy(alpha = 0.4f))
                        .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(Res.string.streams_best_match_play),
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun Color.compositeOverBlack(): Color = compositeOver(Color.Black)

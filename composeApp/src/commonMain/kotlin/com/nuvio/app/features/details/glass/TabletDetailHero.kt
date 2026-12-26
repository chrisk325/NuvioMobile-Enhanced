package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.extractReleaseYearForDisplay
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.ExpandableDescription
import com.nuvio.app.features.details.components.detailStatusBadge
import com.nuvio.app.features.details.formatRuntimeForDisplay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.detail_logo_content_description
import nuvio.composeapp.generated.resources.details_director
import nuvio.composeapp.generated.resources.details_season_count
import nuvio.composeapp.generated.resources.details_writer
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun TabletDetailHero(
    meta: MetaDetails,
    showOverview: Boolean,
    /** Shown under the actions, or here for a page without them. */
    ratings: List<MetaExternalRating>,
    horizontalPadding: Dp,
    viewportHeight: Dp,
    heroTrailerSourceUrl: String?,
    heroTrailerReady: Boolean,
    heroTrailerMuted: Boolean,
    onHeroTrailerMuteToggle: () -> Unit,
    onHeightChanged: (Int) -> Unit,
    actions: (@Composable () -> Unit)?,
) {
    val colorScheme = MaterialTheme.colorScheme
    val space = NuvioTokens.Space
    val trailerAlpha by animateFloatAsState(
        targetValue = if (heroTrailerReady) 1f else 0f,
        animationSpec = tween(durationMillis = NuvioTokens.Motion.sheetEnterMillis),
        label = "tablet_detail_hero_controls_alpha",
    )
    var logoLoadError by remember(meta.id, meta.logo) { mutableStateOf(false) }
    val logoUrl = meta.logo?.takeIf { it.isNotBlank() }
    val heroMinHeight = if (viewportHeight > 0.dp) viewportHeight else TabletHeroHeight
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = heroMinHeight)
            .onSizeChanged { onHeightChanged(it.height) },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(LocalVerticalBarPadding.current)
                .fillMaxWidth()
                .padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = TabletHeroTopInset,
                    bottom = bottomInset + space.s24,
                ),
        ) {
            if (logoUrl != null && !logoLoadError) {
                AsyncImage(
                    model = logoUrl,
                    contentDescription = stringResource(Res.string.detail_logo_content_description, meta.name),
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .height(150.dp)
                        .holdToCopy(meta.name),
                    alignment = Alignment.CenterStart,
                    contentScale = ContentScale.Fit,
                    onError = { logoLoadError = true },
                )
            } else {
                Text(
                    text = meta.name,
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = NuvioTokens.Type.displayMd,
                        lineHeight = NuvioTokens.LineHeight.displayMd,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = NuvioTokens.LetterSpacing.none,
                    ),
                    color = colorScheme.onBackground,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.holdToCopy(meta.name),
                )
            }
            if (!meta.tagline.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(space.s12))
                DetailTagline(
                    tagline = meta.tagline,
                    modifier = Modifier.widthIn(max = 560.dp),
                    textAlign = TextAlign.Start,
                )
            }
            if (showOverview) {
                Spacer(modifier = Modifier.height(space.s20))
                TabletHeroMetaRow(meta = meta)
                if (actions == null) {
                    DetailRatingsPill(
                        ratings = ratings,
                        modifier = Modifier.widthIn(max = 520.dp),
                        topSpacing = space.s12,
                    )
                }
                DetailNextEpisodeLine(
                    meta = meta,
                    modifier = Modifier.padding(top = space.s12),
                )
            }
            if (meta.genres.isNotEmpty()) {
                Spacer(modifier = Modifier.height(space.s12))
                val genres = remember(meta.genres) { meta.genres.take(4).joinToString(" • ") }
                Text(
                    text = genres,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = NuvioTokens.Type.bodyMd,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = NuvioTokens.LetterSpacing.none,
                    ),
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.holdToCopy(genres),
                )
            }
            if (showOverview) {
                val credit = when {
                    meta.director.isNotEmpty() -> stringResource(Res.string.details_director) to meta.director
                    meta.writer.isNotEmpty() -> stringResource(Res.string.details_writer) to meta.writer
                    else -> null
                }
                credit?.let { (label, names) ->
                    Spacer(modifier = Modifier.height(space.s8))
                    MetaLabelValueRow(label = label, value = names.joinToString(", "))
                }
            }
            meta.description?.takeIf { showOverview && it.isNotBlank() }?.let { synopsis ->
                val copy = rememberDetailCopy()
                Spacer(modifier = Modifier.height(space.s16))
                ExpandableDescription(
                    text = synopsis,
                    collapsedMaxLines = 4,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = NuvioTokens.Type.bodyLg,
                        lineHeight = NuvioTokens.LineHeight.bodyLg,
                        letterSpacing = NuvioTokens.LetterSpacing.none,
                    ),
                    onLongClick = { copy(synopsis) },
                )
            }
            if (actions != null) {
                Spacer(modifier = Modifier.height(space.s24))
                actions()
            }
        }

        if (heroTrailerSourceUrl != null) {
            Surface(
                onClick = onHeroTrailerMuteToggle,
                enabled = heroTrailerReady,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(LocalVerticalBarPadding.current)
                    .padding(
                        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + space.s8,
                        end = horizontalPadding,
                    )
                    .size(40.dp)
                    .graphicsLayer { alpha = trailerAlpha },
                shape = CircleShape,
                color = colorScheme.surfaceVariant.copy(alpha = 0.82f),
                contentColor = colorScheme.onSurface,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (heroTrailerMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TabletHeroMetaRow(meta: MetaDetails) {
    val colorScheme = MaterialTheme.colorScheme
    val seasonCount = remember(meta.videos) {
        meta.videos.mapNotNull { it.season }.filter { it > 0 }.toSet().size
    }
    val metaItems = buildList {
        meta.releaseInfo?.let(::extractReleaseYearForDisplay)?.let { add(it.toString()) }
        if (seasonCount > 0) add(pluralStringResource(Res.plurals.details_season_count, seasonCount, seasonCount))
        formatRuntimeForDisplay(meta.runtime)?.let(::add)
    }
    val itemStyle = MaterialTheme.typography.titleSmall.copy(
        fontSize = NuvioTokens.Type.bodyLg,
        fontWeight = FontWeight.Bold,
        letterSpacing = NuvioTokens.LetterSpacing.none,
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s16),
    ) {
        metaItems.forEach { item ->
            Text(
                text = item,
                style = itemStyle,
                color = colorScheme.onBackground,
                maxLines = 1,
                modifier = Modifier.holdToCopy(item),
            )
        }
        DetailRatingStatusBadge(
            ageRating = meta.ageRating?.trim()?.takeIf { it.isNotBlank() },
            status = detailStatusBadge(meta),
        )
    }
}

private val TabletHeroHeight = 660.dp

private val TabletHeroTopInset = 96.dp

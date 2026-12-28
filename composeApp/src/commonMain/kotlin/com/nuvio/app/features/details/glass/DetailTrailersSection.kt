package com.nuvio.app.features.details.glass

import com.nuvio.app.core.build.TrailerPlaybackMode
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.CardRowSheen
import com.nuvio.app.core.ui.LocalNuvioSheetBackdrop
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.rememberCardRowMotion
import com.nuvio.app.core.ui.rememberLookAheadRowState
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.components.DetailSectionTitle
import nuvio.composeapp.generated.resources.*
import nuvio.composeapp.generated.resources.detail_tab_trailer
import nuvio.composeapp.generated.resources.detail_trailer_category_count
import nuvio.composeapp.generated.resources.detail_trailers_title
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DetailTrailersSection(
    trailers: List<MetaTrailer>,
    onTrailerClick: (MetaTrailer) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
    fallbackThumbnail: String? = null,
    categories: TrailerCategories? = rememberTrailerCategories(trailers),
    /** Unset where a [TrailerCategorySelector] for [categories] is shown elsewhere. */
    showSelector: Boolean = true,
) {
    if (categories == null) return

    val selectedTrailers = categories.selectedTrailers
    val posterCardStyle = rememberPosterCardStyleUiState()
    val userCornerRadius = posterCardStyle.cornerRadiusDp.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (showHeader || showSelector) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val sizing = trailerSectionSizing(maxWidth.value, userCornerRadius)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showHeader) {
                        DetailSectionTitle(
                            title = stringResource(Res.string.detail_trailers_title),
                            fullWidth = false,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (showSelector) TrailerCategorySelector(categories, sizing)
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sizing = trailerSectionSizing(maxWidth.value, userCornerRadius)
            val glide = rememberRowGlideFlingBehavior()
            val rowState = rememberLookAheadRowState()
            val motion = rememberCardRowMotion(rowState)
            LazyRow(
                flingBehavior = glide,
                state = rowState,
                modifier = Modifier
                    .nuvioHorizontalScrollBleed(horizontalScrollPadding)
                    .detailRowFade(horizontalScrollPadding)
                    .fillMaxWidth()
                    .releaseGlideOnTouch(glide)
                    .cardRowMotion(motion),
                contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
                horizontalArrangement = Arrangement.spacedBy(sizing.cardSpacing),
            ) {
                itemsIndexed(
                    items = selectedTrailers,
                    key = { index, trailer -> "${trailer.type}-${trailer.id}-${trailer.seasonNumber ?: 0}#$index" },
                ) { index, trailer ->
                    CardRowItem(motion, index) {
                        TrailerCard(
                            trailer = trailer,
                            fallbackThumbnail = fallbackThumbnail,
                            cardWidth = sizing.cardWidth,
                            cornerRadius = sizing.cardRadius,
                            titleFontSize = sizing.titleFontSize,
                            metaFontSize = sizing.metaFontSize,
                            onClick = { onTrailerClick(trailer) },
                        )
                    }
                }
            }
        }
    }
}

/** A title's trailers by their kind, and the kind that is shown. */
@Stable
internal class TrailerCategories(val grouped: Map<String, List<MetaTrailer>>, initial: String) {
    var selected by mutableStateOf(initial)

    val selectedTrailers: List<MetaTrailer>
        get() = grouped[selected].orEmpty()
}

/** Null for a title without trailers. */
@Composable
internal fun rememberTrailerCategories(trailers: List<MetaTrailer>): TrailerCategories? {
    val trailerLabel = stringResource(Res.string.detail_tab_trailer)
    return remember(trailers, trailerLabel) {
        // Where YouTube trailers only open externally, list the ones that play in the app first.
        val orderedTrailers = if (AppFeaturePolicy.youTubeTrailerPlaybackEnabled) {
            trailers
        } else {
            trailers.sortedByDescending { it.isDirect }
        }
        val grouped = orderedTrailers.groupBy { it.type.ifBlank { trailerLabel } }
        val initial = grouped.keys.firstOrNull { it.equals(trailerLabel, ignoreCase = true) } ?: grouped.keys.firstOrNull()
        initial?.let { TrailerCategories(grouped, it) }
    }
}

/** Opens the menu of a title's kinds of trailers. */
@Composable
internal fun TrailerCategorySelector(categories: TrailerCategories) {
    val cornerRadius = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    TrailerCategorySelector(categories, trailerSectionSizing(0f, cornerRadius))
}

@Composable
private fun TrailerCategorySelector(categories: TrailerCategories, sizing: TrailerSectionSizing) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Box(
            modifier = Modifier
                .detailGlassControl(shape = RoundedCornerShape(sizing.selectorRadius))
                .clickable { menuExpanded = true },
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = sizing.selectorHorizontalPadding,
                    vertical = sizing.selectorVerticalPadding,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = categories.selected,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(sizing.selectorIconSize),
                )
            }
        }

        Menu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = trailerMenuColor(),
            liquid = true,
        ) {
            categories.grouped.keys.forEach { category ->
                val count = categories.grouped[category]?.size ?: 0
                MenuItem(
                    text = stringResource(Res.string.detail_trailer_category_count, category, count),
                    selected = category == categories.selected,
                    onClick = {
                        categories.selected = category
                        menuExpanded = false
                    },
                )
            }
        }
    }
}

/** The tint of the menu's glass: light, as the menu of a held item is. Without glass the menu is as elsewhere. */
@Composable
private fun trailerMenuColor(): Color {
    val color = MaterialTheme.nuvio.colors.surfacePopover
    val glass = LocalNuvioSheetBackdrop.current != null && isLiquidGlassSupported()
    return if (glass) lerp(color.copy(alpha = 1f), Color.White, 0.16f) else color
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrailerCard(
    trailer: MetaTrailer,
    fallbackThumbnail: String?,
    cardWidth: androidx.compose.ui.unit.Dp,
    cornerRadius: androidx.compose.ui.unit.Dp,
    titleFontSize: androidx.compose.ui.unit.TextUnit,
    metaFontSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit,
) {
    val title = trailer.displayName ?: trailer.name
    val thumbnailUrl = if (trailer.isDirect) {
        trailer.thumbnail ?: fallbackThumbnail
    } else {
        "https://img.youtube.com/vi/${trailer.key}/hqdefault.jpg"
    }
    val youTubeUrl = "https://www.youtube.com/watch?v=${trailer.key}".takeUnless { trailer.isDirect }
    val openHoldMenu = LocalDetailHoldMenu.current
    val placement = rememberDetailHoldPlacement()
    val haptics = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val copy = rememberDetailCopy()
    val playLabel = stringResource(Res.string.action_play)
    val playsInApp = AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP
    val youTubeLabel = stringResource(Res.string.details_hold_open_youtube)
    val copyLinkLabel = stringResource(Res.string.details_copy_link)
    val copyNameLabel = stringResource(Res.string.details_copy_name)
    Column(
        modifier = Modifier.width(cardWidth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(cornerRadius))
                .nuvioCardDepth(
                    shape = RoundedCornerShape(cornerRadius),
                    surface = NuvioCardDepthSurface.Trailers,
                )
                .detailHoldPlacement(placement)
                .combinedClickable(
                    onLongClick = openHoldMenu?.let { open ->
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            open(
                                DetailHoldTarget(
                                    title = title,
                                    imageUrl = thumbnailUrl,
                                    anchor = placement.anchor(thumbnailUrl, cornerRadius),
                                    actions = buildList {
                                        add(PosterZoomOverlayAction(Icons.Rounded.PlayArrow, playLabel, onSelected = onClick))
                                        // Elsewhere playing it opens YouTube already.
                                        youTubeUrl?.takeIf { playsInApp }?.let { url ->
                                            add(
                                                PosterZoomOverlayAction(
                                                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                                    label = youTubeLabel,
                                                    onSelected = { runCatching { uriHandler.openUri(url) } },
                                                ),
                                            )
                                        }
                                        add(
                                            PosterZoomOverlayAction(
                                                icon = Icons.Rounded.ContentCopy,
                                                label = if (youTubeUrl != null) copyLinkLabel else copyNameLabel,
                                                onSelected = { copy(youTubeUrl ?: title) },
                                            ),
                                        )
                                    },
                                ),
                            )
                        }
                    },
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clip(RoundedCornerShape(cornerRadius)),
                    contentScale = ContentScale.Crop,
                )

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.12f))
                )
                CardRowSheen()
            }
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.34f))
                    .border(1.dp, Color.White.copy(alpha = 0.32f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Text(
            text = title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = titleFontSize,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )

        val year = trailer.publishedAt?.take(4).orEmpty()
        if (year.isNotBlank()) {
            Text(
                text = year,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = metaFontSize),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class TrailerSectionSizing(
    val cardWidth: androidx.compose.ui.unit.Dp,
    val cardSpacing: androidx.compose.ui.unit.Dp,
    val cardRadius: androidx.compose.ui.unit.Dp,
    val selectorRadius: androidx.compose.ui.unit.Dp,
    val selectorHorizontalPadding: androidx.compose.ui.unit.Dp,
    val selectorVerticalPadding: androidx.compose.ui.unit.Dp,
    val selectorIconSize: androidx.compose.ui.unit.Dp,
    val titleFontSize: androidx.compose.ui.unit.TextUnit,
    val metaFontSize: androidx.compose.ui.unit.TextUnit,
)

private fun trailerSectionSizing(maxWidthDp: Float, userCornerRadius: androidx.compose.ui.unit.Dp = 16.dp): TrailerSectionSizing =
    when {
        maxWidthDp >= 1200f -> TrailerSectionSizing(
            cardWidth = 280.dp,
            cardSpacing = 16.dp,
            cardRadius = userCornerRadius,
            selectorRadius = 20.dp,
            selectorHorizontalPadding = 14.dp,
            selectorVerticalPadding = 8.dp,
            selectorIconSize = 22.dp,
            titleFontSize = 16.sp,
            metaFontSize = 14.sp,
        )

        maxWidthDp >= 1024f -> TrailerSectionSizing(
            cardWidth = 260.dp,
            cardSpacing = 14.dp,
            cardRadius = userCornerRadius,
            selectorRadius = 18.dp,
            selectorHorizontalPadding = 12.dp,
            selectorVerticalPadding = 6.dp,
            selectorIconSize = 20.dp,
            titleFontSize = 15.sp,
            metaFontSize = 13.sp,
        )

        maxWidthDp >= 768f -> TrailerSectionSizing(
            cardWidth = 240.dp,
            cardSpacing = 12.dp,
            cardRadius = userCornerRadius,
            selectorRadius = 16.dp,
            selectorHorizontalPadding = 10.dp,
            selectorVerticalPadding = 5.dp,
            selectorIconSize = 18.dp,
            titleFontSize = 14.sp,
            metaFontSize = 12.sp,
        )

        else -> TrailerSectionSizing(
            cardWidth = 232.dp,
            cardSpacing = 12.dp,
            cardRadius = userCornerRadius,
            selectorRadius = 16.dp,
            selectorHorizontalPadding = 10.dp,
            selectorVerticalPadding = 5.dp,
            selectorIconSize = 18.dp,
            titleFontSize = 13.sp,
            metaFontSize = 11.sp,
        )
    }

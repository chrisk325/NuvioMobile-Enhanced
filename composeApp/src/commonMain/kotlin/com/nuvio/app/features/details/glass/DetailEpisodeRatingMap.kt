package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.rememberLookAheadRowState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.features.details.EpisodeRatingsVisibility
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.SPECIALS_SEASON_NUMBER
import com.nuvio.app.features.details.components.DetailSectionTitle
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private enum class RatingMapSource(val label: String) {
    IMDB("IMDb"),
    TMDB("TMDB"),
    OTHER(""),
}

private data class RatingMapCell(
    val video: MetaVideo,
    val season: Int,
    val episode: Int,
    val rating: Double?,
    val source: RatingMapSource?,
    val isHidden: Boolean,
) {
    val key: String = "$season:$episode:${video.id}"
    val visibleRating: Double? get() = rating.takeUnless { isHidden }
}

private data class RatingMapSeason(
    val number: Int,
    val cells: List<RatingMapCell>,
) {
    val visibleRated: List<RatingMapCell> = cells.filter { it.visibleRating != null }
    val average: Double? = visibleRated.mapNotNull { it.visibleRating }.takeIf { it.isNotEmpty() }?.average()
}

private data class RatingMapTier(
    val minRating: Double,
    val fill: Color,
    val content: Color,
)

private val ratingMapTiers = listOf(
    RatingMapTier(9.0, Color(0xFF16864C), Color.White),
    RatingMapTier(8.0, Color(0xFF27AE6B), Color.White),
    RatingMapTier(7.5, Color(0xFFE9D04B), Color(0xFF453A05)),
    RatingMapTier(6.0, Color(0xFFFBA834), Color(0xFF452600)),
    RatingMapTier(0.0, Color(0xFFDC4A42), Color.White),
)

private fun tierFor(rating: Double): RatingMapTier =
    ratingMapTiers.first { rating >= it.minRating }

private fun MetaVideo.ratingMapScore(): Pair<Double, RatingMapSource>? {
    imdbRating?.takeIf { it > 0.0 }?.let { return it to RatingMapSource.IMDB }
    tmdbRating?.takeIf { it > 0.0 }?.let { return it to RatingMapSource.TMDB }
    rating?.takeIf { it > 0.0 }?.let { return it to RatingMapSource.OTHER }
    return null
}

private fun formatRatingMapScore(rating: Double): String {
    val roundedTenths = (rating * 10.0).roundToInt()
    val whole = roundedTenths / 10
    val tenth = (roundedTenths % 10).absoluteValue
    return "$whole.$tenth"
}

@Composable
fun DetailEpisodeRatingMap(
    meta: MetaDetails,
    episodeRatingsVisibility: EpisodeRatingsVisibility,
    isEpisodeWatched: (MetaVideo) -> Boolean,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
) {
    if (!episodeRatingsVisibility.showRatings) return

    val seasons: List<RatingMapSeason> = remember(meta.videos, episodeRatingsVisibility, isEpisodeWatched) {
        meta.groupedEpisodesForDisplay()
            .filterKeys { it > SPECIALS_SEASON_NUMBER }
            .toList()
            .sortedBy { it.first }
            .map { (season, episodes) ->
                RatingMapSeason(
                    number = season,
                    cells = episodes
                        .filter { it.episode != null }
                        .distinctBy { it.episode }
                        .map { video ->
                            val score = video.ratingMapScore()
                            RatingMapCell(
                                video = video,
                                season = season,
                                episode = video.episode ?: 0,
                                rating = score?.first,
                                source = score?.second,
                                isHidden = score != null &&
                                    !episodeRatingsVisibility.showRating(isEpisodeWatched(video)),
                            )
                        },
                )
            }
            .filter { it.cells.isNotEmpty() }
    }
    if (seasons.isEmpty()) return

    var selectedSeasonNumber by rememberSaveable(meta.id) { mutableStateOf(seasons.first().number) }
    val season = seasons.firstOrNull { it.number == selectedSeasonNumber } ?: seasons.first()
    var selectedKey by rememberSaveable(meta.id, season.number) { mutableStateOf<String?>(null) }
    val selectedCell = season.cells.firstOrNull { it.key == selectedKey }

    Column(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showHeader) {
                DetailSectionTitle(title = stringResource(Res.string.settings_tracking_ratings_section))
            }
            if (seasons.size > 1) {
                RatingMapSeasonRow(
                    seasons = seasons,
                    selectedNumber = season.number,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onSelect = { selectedSeasonNumber = it },
                )
            }
            RatingMapCaption(season)

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val rowWidth = maxWidth
                AnimatedContent(
                    targetState = season.number,
                    transitionSpec = {
                        val direction = if (targetState >= initialState) 1 else -1
                        (fadeIn(NuvioMotion.standard()) +
                            slideInHorizontally(NuvioMotion.standard()) { direction * it / 5 })
                            .togetherWith(
                                fadeOut(NuvioMotion.exit()) +
                                    slideOutHorizontally(NuvioMotion.exit()) { -direction * it / 5 },
                            )
                            // The tiles scroll through the panel's padding, which is outside of this.
                            .using(SizeTransform(clip = false))
                    },
                    label = "rating_map_season",
                ) { number ->
                    val shown = seasons.firstOrNull { it.number == number } ?: return@AnimatedContent
                    RatingMapTileRow(
                        cells = shown.cells,
                        rowWidth = rowWidth,
                        selectedKey = selectedKey,
                        horizontalScrollPadding = horizontalScrollPadding,
                        onSelect = { cell -> selectedKey = cell.key.takeIf { it != selectedKey } },
                        onLongPress = { cell -> onEpisodeLongPress(cell.video) },
                    )
                }
            }
        }

        AnimatedContent(
            targetState = selectedCell,
            contentKey = { it?.key },
            transitionSpec = {
                fadeIn(NuvioMotion.standard())
                    .togetherWith(fadeOut(NuvioMotion.exit()))
                    .using(SizeTransform { _, _ -> NuvioMotion.standard() })
            },
            label = "rating_map_selection",
        ) { cell ->
            // Always as wide as the panel, for only its height to change.
            Box(modifier = Modifier.fillMaxWidth()) {
                if (cell != null) {
                    RatingMapSelectionPanel(
                        cell = cell,
                        shape = RoundedCornerShape(22.dp),
                        onPlay = { onEpisodeClick(cell.video) },
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RatingMapSeasonRow(
    seasons: List<RatingMapSeason>,
    selectedNumber: Int,
    horizontalScrollPadding: Dp,
    onSelect: (Int) -> Unit,
) {
    val glide = rememberRowGlideFlingBehavior()
    LazyRow(
        flingBehavior = glide,
        state = rememberLookAheadRowState(),
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth()
            .releaseGlideOnTouch(glide),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(seasons, key = { it.number }) { season ->
            RatingMapSeasonChip(
                number = season.number,
                selected = season.number == selectedNumber,
                onClick = { onSelect(season.number) },
            )
        }
    }
}

/** Looks like a glass control of the page, but glides from one state to the other. */
@Composable
private fun RatingMapSeasonChip(number: Int, selected: Boolean, onClick: () -> Unit) {
    val onBackground = MaterialTheme.colorScheme.onBackground
    val description = stringResource(Res.string.episodes_season, number)
    val fill = animateFloatAsState(
        targetValue = if (selected) 0.32f else 0.15f,
        animationSpec = NuvioMotion.quick(),
        label = "rating_map_season_chip",
    )
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .drawBehind { drawRect(onBackground.copy(alpha = fill.value)) }
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = description
            }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "S$number",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = onBackground.copy(alpha = if (selected) 1f else 0.78f),
            maxLines = 1,
        )
    }
}

/** Which season it is and how many episodes it has, and at the end what they are rated on average. */
@Composable
private fun RatingMapCaption(season: RatingMapSeason) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(Res.string.episodes_season, season.number) + " - " +
                pluralStringResource(Res.plurals.downloads_episodes, season.cells.size, season.cells.size),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        season.average?.let { average ->
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = Color(0xFFF5C518),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = formatRatingMapScore(average),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

private val RatingMapTileGap = 8.dp

private val RatingMapTileShape = RoundedCornerShape(16.dp)

/** A season's tiles side by side: as wide as they all fit into the row, or else scrolling through it. */
@Composable
private fun RatingMapTileRow(
    cells: List<RatingMapCell>,
    rowWidth: Dp,
    selectedKey: String?,
    horizontalScrollPadding: Dp,
    onSelect: (RatingMapCell) -> Unit,
    onLongPress: (RatingMapCell) -> Unit,
) {
    val large = rowWidth >= 600.dp
    val minWidth = if (large) 76.dp else 64.dp
    val fittingWidth = (rowWidth - RatingMapTileGap * (cells.size - 1)) / cells.size
    val tileWidth = fittingWidth.coerceIn(minWidth, if (large) 104.dp else 84.dp)
    val glide = rememberRowGlideFlingBehavior()
    LazyRow(
        flingBehavior = glide,
        state = rememberLookAheadRowState(),
        userScrollEnabled = fittingWidth < minWidth,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth()
            .releaseGlideOnTouch(glide),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(RatingMapTileGap),
    ) {
        items(cells, key = { it.key }) { cell ->
            RatingMapTile(
                cell = cell,
                width = tileWidth,
                large = large,
                selected = cell.key == selectedKey,
                onClick = { onSelect(cell) },
                onLongClick = { onLongPress(cell) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RatingMapTile(
    cell: RatingMapCell,
    width: Dp,
    large: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val rating = cell.visibleRating
    val tier = rating?.let(::tierFor)
    // Without a rating it is a patch of the panel's own glass.
    val fill = tier?.fill ?: colorScheme.onBackground.copy(alpha = 0.15f)
    val content = tier?.content ?: colorScheme.onSurfaceVariant
    val label = when {
        rating != null -> formatRatingMapScore(rating)
        cell.isHidden -> "?"
        else -> "–"
    }
    val description = localizedSeasonEpisodeCode(cell.season, cell.episode).orEmpty() +
        (rating?.let { " · ${formatRatingMapScore(it)}" } ?: "")
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = NuvioMotion.spring(),
        label = "rating_map_tile_press",
    )
    val rim by animateColorAsState(
        targetValue = Color.White.copy(alpha = if (selected) 1f else 0.20f),
        animationSpec = NuvioMotion.quick(),
        label = "rating_map_tile_rim",
    )
    // A plain array: being placed must not recompose the tile.
    val placement = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(
        modifier = Modifier
            .width(width)
            .onPlaced { placement[0] = it }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(RatingMapTileShape)
            .background(fill)
            // Light from above, as on the glass it lies on.
            .background(RatingMapTileGloss)
            .border(width = if (selected) 2.dp else 1.dp, color = rim, shape = RatingMapTileShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = {
                    placement[0]?.takeIf { it.isAttached }?.let { placed ->
                        PosterZoomAnchorHolder.stash(
                            PosterZoomAnchor(
                                // Both corners, as the page may be shown scaled down.
                                boundsInRoot = Rect(
                                    topLeft = placed.localToRoot(Offset.Zero),
                                    bottomRight = placed.localToRoot(
                                        Offset(placed.size.width.toFloat(), placed.size.height.toFloat()),
                                    ),
                                ),
                                imageUrl = null,
                                cornerRadius = 16.dp,
                                previewAspectRatio = 16f / 9f,
                            ),
                        )
                    }
                    onLongClick()
                },
            )
            .semantics {
                contentDescription = description
                this.selected = selected
            }
            .padding(vertical = if (large) 9.dp else 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "E${cell.episode}",
            color = content.copy(alpha = 0.82f),
            fontSize = if (large) 13.sp else 12.sp,
            lineHeight = if (large) 16.sp else 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(
            text = label,
            color = content,
            fontSize = if (large) 19.sp else 17.sp,
            lineHeight = if (large) 23.sp else 21.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

private val RatingMapTileGloss = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.16f),
    0.6f to Color.Transparent,
)

@Composable
private fun RatingMapSelectionPanel(
    cell: RatingMapCell,
    shape: RoundedCornerShape,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val code = localizedSeasonEpisodeCode(cell.season, cell.episode).orEmpty()
    val title = cell.video.title.takeIf { it.isNotBlank() }
    val rating = cell.visibleRating
    val subtitle = when {
        rating != null && cell.source != null && cell.source.label.isNotEmpty() ->
            stringResource(Res.string.details_rating_map_rated, formatRatingMapScore(rating), cell.source.label)
        rating != null -> formatRatingMapScore(rating)
        cell.isHidden -> stringResource(Res.string.details_rating_map_hidden)
        else -> stringResource(Res.string.details_rating_map_unrated)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .detailGlassControl(shape = shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        rating?.let {
            val tier = tierFor(it)
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tier.fill),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatRatingMapScore(it),
                    color = tier.content,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (title != null) "$code · $title" else code,
                style = MaterialTheme.typography.titleSmall,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colorScheme.primary)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = stringResource(Res.string.action_play),
                tint = colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

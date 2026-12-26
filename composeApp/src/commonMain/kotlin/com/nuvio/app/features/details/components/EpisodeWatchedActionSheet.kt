package com.nuvio.app.features.details.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAddCheckCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalNuvioSheetBackdrop
import com.nuvio.app.core.ui.LocalNuvioThemeTokens
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.background.isGlassUiActive
import com.nuvio.app.core.ui.dismissNuvioBottomSheet
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.usesNativeNuvioBottomSheet
import com.nuvio.app.features.details.glass.artworkAccent
import com.nuvio.app.features.details.rememberGlassDetailsDesign
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.features.details.MetaVideo
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.core.i18n.localizedEpisodeTitle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeWatchedActionSheet(
    episode: MetaVideo,
    seasonLabel: String,
    isEpisodeWatched: Boolean,
    canMarkPreviousEpisodes: Boolean,
    arePreviousEpisodesWatched: Boolean,
    isSeasonWatched: Boolean,
    onDismiss: () -> Unit,
    onToggleWatched: () -> Unit,
    onTogglePreviousWatched: () -> Unit,
    onToggleSeasonWatched: () -> Unit,
    showPlayManually: Boolean = false,
    onPlayManually: (() -> Unit)? = null,
    userRating: Int? = null,
    onRate: (() -> Unit)? = null,
    onViewDescription: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    DetailModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            EpisodeActionSheetHeader(
                episode = episode,
                seasonLabel = seasonLabel,
            )
            NuvioBottomSheetDivider()
            if (onViewDescription != null) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Default.Description,
                    title = stringResource(Res.string.episode_view_full_description),
                    onClick = {
                        // Open only once the sheet is gone so the overlay isn't drawn under it.
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState) {
                                onDismiss()
                                onViewDescription()
                            }
                        }
                    },
                )
            }
            NuvioBottomSheetActionRow(
                icon = Icons.Default.CheckCircle,
                title = if (isEpisodeWatched) {
                    stringResource(Res.string.episode_mark_unwatched)
                } else {
                    stringResource(Res.string.episode_mark_watched)
                },
                onClick = {
                    onToggleWatched()
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (canMarkPreviousEpisodes) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Default.DoneAll,
                    title = if (arePreviousEpisodesWatched) {
                        stringResource(Res.string.episode_mark_previous_unwatched)
                    } else {
                        stringResource(Res.string.episode_mark_previous_watched)
                    },
                    onClick = {
                        onTogglePreviousWatched()
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
            NuvioBottomSheetActionRow(
                icon = Icons.Default.PlaylistAddCheckCircle,
                title = if (isSeasonWatched) {
                    stringResource(Res.string.episode_mark_season_unwatched, seasonLabel)
                } else {
                    stringResource(Res.string.episode_mark_season_watched, seasonLabel)
                },
                onClick = {
                    onToggleSeasonWatched()
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (onRate != null) {
                UserRatingActionRow(
                    title = stringResource(Res.string.user_rating_rate_episode),
                    userRating = userRating,
                    onClick = {
                        onRate()
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
            if (showPlayManually && onPlayManually != null) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Default.PlayArrow,
                    title = stringResource(Res.string.play_manually),
                    onClick = {
                        onPlayManually()
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeasonWatchedActionSheet(
    seasonLabel: String,
    isSeasonWatched: Boolean,
    canMarkPreviousSeasons: Boolean,
    onDismiss: () -> Unit,
    onToggleSeasonWatched: () -> Unit,
    onMarkPreviousSeasonsWatched: () -> Unit,
    userRating: Int? = null,
    onRate: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    DetailModalBottomSheet(
        onDismissRequest = {
            coroutineScope.launch {
                dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
            }
        },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = nuvioSafeBottomPadding(16.dp)),
        ) {
            Text(
                text = seasonLabel,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
            NuvioBottomSheetDivider()
            NuvioBottomSheetActionRow(
                icon = Icons.Default.PlaylistAddCheckCircle,
                title = if (isSeasonWatched) {
                    stringResource(Res.string.episode_mark_season_unwatched, seasonLabel)
                } else {
                    stringResource(Res.string.episode_mark_season_watched, seasonLabel)
                },
                onClick = {
                    onToggleSeasonWatched()
                    coroutineScope.launch {
                        dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                    }
                },
            )
            if (onRate != null) {
                UserRatingActionRow(
                    title = stringResource(Res.string.user_rating_rate_season, seasonLabel),
                    userRating = userRating,
                    onClick = {
                        onRate()
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
            if (canMarkPreviousSeasons) {
                NuvioBottomSheetActionRow(
                    icon = Icons.Default.DoneAll,
                    title = stringResource(Res.string.episode_mark_previous_seasons_watched),
                    onClick = {
                        onMarkPreviousSeasonsWatched()
                        coroutineScope.launch {
                            dismissNuvioBottomSheet(sheetState = sheetState, onDismiss = onDismiss)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun UserRatingActionRow(
    title: String,
    userRating: Int?,
    onClick: () -> Unit,
) {
    NuvioBottomSheetActionRow(
        icon = if (userRating != null) Icons.Rounded.Star else Icons.Rounded.StarBorder,
        title = title,
        onClick = onClick,
        trailingContent = if (userRating != null) {
            {
                Text(
                    text = stringResource(Res.string.user_rating_value, userRating),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.nuvio.colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            null
        },
    )
}

@Composable
private fun EpisodeActionSheetHeader(
    episode: MetaVideo,
    seasonLabel: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = localizedEpisodeTitle(episode.title, episode.episode) ?: episode.title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                localizedSeasonEpisodeCode(
                    seasonNumber = episode.season,
                    episodeNumber = episode.episode,
                )?.let {
                    append(it)
                    append(" • ")
                }
                append(seasonLabel)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** [NuvioModalBottomSheet] draws its glass with this share of the container colour's opacity. */
private const val SheetGlassTintShare = 0.65f

/** Light, but enough of a veil to read white text on over bright artwork. */
private const val DetailSheetTintAlpha = 0.52f

/**
 * [NuvioModalBottomSheet] for the title's page: the same glass with a light tint instead of a
 * near-black one, and greys and lines that are readable on it. On the classic page, and where the sheet
 * has no glass (no blur support, glass turned off, the native iOS sheet), it is the app's opaque sheet, unchanged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    modifier: Modifier = Modifier,
    fullHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = LocalNuvioSheetBackdrop.current?.backdrop
    val glass = rememberGlassDetailsDesign() &&
        backdrop != null &&
        isLiquidGlassSupported() &&
        (!usesNativeNuvioBottomSheet || isGlassUiActive())
    if (!glass) {
        NuvioModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            modifier = modifier,
            fullHeight = fullHeight,
            content = content,
        )
        return
    }

    val tokens = MaterialTheme.nuvio
    val scheme = MaterialTheme.colorScheme
    val accent = remember(tokens) { artworkAccent(tokens.colors.accent) ?: tokens.colors.accent }
    val onAccent = when {
        accent == tokens.colors.accent -> tokens.colors.onAccent
        accent.luminance() > 0.32f -> Color(0xFF111111)
        else -> Color.White
    }
    val sheetTokens = remember(tokens, accent, onAccent) {
        tokens.copy(
            colors = tokens.colors.copy(
                textSecondary = Color.White.copy(alpha = 0.86f),
                textMuted = Color.White.copy(alpha = 0.72f),
                accent = accent,
                onAccent = onAccent,
                borderSubtle = Color.White.copy(alpha = 0.12f),
                borderDefault = Color.White.copy(alpha = 0.18f),
                borderStrong = Color.White.copy(alpha = 0.40f),
                danger = lerp(tokens.colors.danger, Color.White, 0.4f),
            ),
        )
    }
    val sheetScheme = remember(scheme, accent, onAccent) {
        scheme.copy(
            primary = accent,
            onPrimary = onAccent,
            surfaceVariant = Color.White.copy(alpha = 0.16f),
            onSurfaceVariant = Color.White.copy(alpha = 0.80f),
            outline = Color.White.copy(alpha = 0.28f),
        )
    }
    // Until the page behind is captured the sheet is drawn in this colour as it is, so it stays opaque.
    val containerColor = if (backdrop?.isReady == true) {
        lerp(tokens.colors.surfaceSheet.copy(alpha = 1f), Color.White, 0.16f)
            .copy(alpha = DetailSheetTintAlpha / SheetGlassTintShare)
    } else {
        tokens.colors.surfaceSheet
    }
    CompositionLocalProvider(LocalNuvioThemeTokens provides sheetTokens) {
        MaterialTheme(
            colorScheme = sheetScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
        ) {
            NuvioModalBottomSheet(
                onDismissRequest = onDismissRequest,
                sheetState = sheetState,
                modifier = modifier,
                containerColor = containerColor,
                fullHeight = fullHeight,
                content = content,
            )
        }
    }
}

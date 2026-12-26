package com.nuvio.app.features.details.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.cache.rememberPosterImageLoader
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.rememberArtworkDominantColor
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.core.ui.verticalBarWidth
import com.nuvio.app.features.cinema.LocalCinemaCard
import com.nuvio.app.features.cinema.backdropAlpha
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_IN_FRACTION
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_OUT
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.details.MetaScreenSectionKey
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.MetaScreenSettingsUiState
import com.nuvio.app.features.details.components.TabletDetailBackdrop
import com.nuvio.app.features.details.components.detailHeroHeight
import com.nuvio.app.features.details.detailHeroBlendBrush
import com.nuvio.app.features.details.detailTabletContentMaxWidth
import com.nuvio.app.features.details.dominantBackdropBlendColor
import com.nuvio.app.features.details.toPlaceholderMeta
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.ratings.rememberCanRate
import com.nuvio.app.features.ratings.userRatingTarget
import com.nuvio.app.features.watchprogress.WatchProgressRepository

/**
 * A light stand-in for a title's details page: its hero exactly where the page has it, and what the
 * list already knows about the title below. Shown by the cards beside the open one, and by the open
 * one until its page fades in over it.
 */
@Composable
internal fun GlassCardPreview(preview: MetaPreview, modifier: Modifier = Modifier) {
    val settings by remember {
        MetaScreenSettingsRepository.ensureLoaded()
        MetaScreenSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val mdbListSettings by remember {
        MdbListSettingsRepository.ensureLoaded()
        MdbListSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val meta = remember(preview) {
        MetaDetailsRepository.peek(preview.type, preview.id) ?: preview.toCardMeta()
    }
    val canRate = rememberCanRate(remember(meta) { meta.userRatingTarget() })
    val overscanBottom = LocalCinemaCard.current?.overscanBottom ?: 0.dp

    val backgroundColor = MaterialTheme.colorScheme.background
    val backdropUrl = (meta.background ?: meta.poster)?.takeIf { it.isNotBlank() }
    val cinematic = settings.backgroundMode == MetaScreenBackgroundMode.Cinematic && backdropUrl != null
    val cinematicBackdrop = rememberArtworkBackdrop(backdropUrl.takeIf { cinematic })
    val dominantColorEnabled = settings.backgroundMode == MetaScreenBackgroundMode.DominantColor && backdropUrl != null
    val extractedColor = rememberArtworkDominantColor(url = backdropUrl, enabled = dominantColorEnabled)
    val pageColor by animateColorAsState(
        targetValue = if (dominantColorEnabled && extractedColor != null) {
            dominantBackdropBlendColor(extractedColor, backgroundColor)
        } else {
            backgroundColor
        },
        animationSpec = NuvioMotion.emphasized(),
        label = "cinema_preview_color",
    )
    val heroGradientColor = pageColor.takeIf { dominantColorEnabled }
    val ratings = overallRatings(
        meta = meta,
        showOverallRatings = settings.showOverallRatings,
        isMdbListActive = mdbListSettings.isActive,
    )
    val artworkBackdrop = rememberNuvioBackdrop()
    val glassBackdrop = artworkBackdrop.takeIf { cinematic || dominantColorEnabled }

    DetailPageTheme(
        artworkUrl = backdropUrl,
        blursArtwork = cinematic,
        artwork = cinematicBackdrop,
        glassBackdrop = glassBackdrop,
    ) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .clipToBounds()
                .background(pageColor),
        ) {
            // The same measures as the page takes.
            val screenHeight = maxHeight - overscanBottom
            if (minOf(maxWidth, screenHeight) >= 600.dp) {
                TabletCardPreview(
                    meta = meta,
                    poster = preview.poster,
                    settings = settings,
                    ratings = ratings,
                    cinematic = cinematic,
                    cinematicBackdrop = cinematicBackdrop,
                    glassBackdrop = glassBackdrop,
                    heroGradientColor = heroGradientColor,
                    viewportHeight = screenHeight,
                    landscape = maxWidth > screenHeight,
                    canRate = canRate,
                )
            } else {
                val isTablet = maxWidth >= 720.dp
                val heroHeight = detailHeroHeight(maxWidth - verticalBarWidth(), isTablet)
                val contentMaxWidth = detailTabletContentMaxWidth(maxWidth, isTablet)

                var heroLoaded by remember(backdropUrl) { mutableStateOf(false) }
                // Under the hero, whose own backdrop is transparent until it has loaded. Where that dissolves
                // at its lower edge the poster does too, and is gone once it would only show through there.
                val posterAlpha = animateFloatAsState(
                    targetValue = if (cinematic && heroLoaded) 0f else 1f,
                    // After the hero's backdrop, which is framed first and then faded in.
                    animationSpec = NuvioMotion.standard(delayMillis = NuvioMotion.EmphasizedMillis),
                    label = "cinema_preview_poster",
                )
                if (cinematic) {
                    val artworkSource = Modifier.nuvioBackdropSource(artworkBackdrop)
                    val blursHero = detailGlassEffects()
                    Box(Modifier.fillMaxSize().then(if (blursHero) artworkSource else Modifier)) {
                        DetailArtworkBackdrop(
                            image = cinematicBackdrop,
                            background = backgroundColor,
                            modifier = if (blursHero) Modifier else artworkSource,
                        )
                        PosterStandIn(
                            poster = preview.poster,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(heroHeight + HeroArtworkOverlap)
                                .graphicsLayer { alpha = posterAlpha.value }
                                .dissolveHeroArtwork(),
                        )
                        DetailHeroArtwork(
                            meta = meta,
                            isTablet = isTablet,
                            scrollOffsetPx = { 0f },
                            onBackdropLoaded = { _, _ -> heroLoaded = true },
                            panEnabled = false,
                        )
                    }
                } else if (dominantColorEnabled) {
                    Box(Modifier.fillMaxSize().nuvioBackdropSource(artworkBackdrop).background(pageColor))
                }
                if (settings.backgroundMode.usesBackdropBackground && !cinematic) {
                    HeroBlendBand(color = pageColor, heroHeight = heroHeight)
                }
                if (!cinematic) {
                    PosterStandIn(
                        poster = preview.poster,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight)
                            .graphicsLayer { alpha = posterAlpha.value },
                    )
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    DetailHero(
                        meta = meta,
                        isTablet = isTablet,
                        contentMaxWidth = contentMaxWidth,
                        heroGradientColor = heroGradientColor,
                        cinematicBackground = cinematic,
                        onBackdropLoaded = { _, _ -> heroLoaded = true },
                        panEnabled = false,
                    )
                    PreviewSections(
                        meta = meta,
                        settings = settings,
                        ratings = ratings,
                        isTablet = isTablet,
                        canRate = canRate,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = if (isTablet) 32.dp else 12.dp)
                            .widthIn(max = contentMaxWidth)
                            .fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The user rating stars with their padding, on a tablet. */
private val TabletRatingStarsHeight = 46.dp

/** What the list knows about the title, for the info below the hero. */
private fun MetaPreview.toCardMeta(): MetaDetails =
    toPlaceholderMeta().copy(
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        runtime = runtime,
        ageRating = ageRating,
        status = status,
        externalRatings = externalRatings,
    )

@Composable
private fun PosterStandIn(poster: String?, modifier: Modifier) {
    if (poster.isNullOrBlank()) return
    AsyncImage(
        model = poster,
        contentDescription = null,
        imageLoader = rememberPosterImageLoader(),
        modifier = modifier,
        alignment = Alignment.TopCenter,
        contentScale = ContentScale.Crop,
    )
}

/** Melts the hero's lower edge into a page background that isn't plain, as the page does. */
@Composable
private fun HeroBlendBand(color: Color, heroHeight: Dp) {
    val fadeIn = heroHeight * DETAIL_HERO_BLEND_FADE_IN_FRACTION
    val bandHeight = fadeIn + DETAIL_HERO_BLEND_FADE_OUT
    val brush = remember(color, fadeIn, bandHeight) {
        detailHeroBlendBrush(
            color = color,
            peakFraction = fadeIn / bandHeight,
        )
    }
    Box(
        modifier = Modifier
            .offset(y = heroHeight - fadeIn)
            .fillMaxWidth()
            .height(bandHeight)
            .background(brush),
    )
}

/** The page's opening sections, in the order they are set up in. */
@Composable
private fun PreviewSections(
    meta: MetaDetails,
    settings: MetaScreenSettingsUiState,
    ratings: List<MetaExternalRating>,
    isTablet: Boolean,
    canRate: Boolean,
    modifier: Modifier,
) {
    val sections = remember(settings.items) {
        settings.items
            .filter { it.enabled }
            .map { it.key }
            .takeWhile { it == MetaScreenSectionKey.ACTIONS || it == MetaScreenSectionKey.OVERVIEW }
    }
    // Wherever the actions are on the page, the ratings are with them.
    val actionsShown = settings.items.any { it.enabled && it.key == MetaScreenSectionKey.ACTIONS }
    Column(modifier = modifier) {
        sections.forEach { section ->
            if (section == MetaScreenSectionKey.ACTIONS) {
                PreviewActions(
                    metaId = meta.id,
                    ratings = ratings,
                    dockShown = settings.iconActionRow,
                    isTablet = isTablet,
                    canRate = canRate,
                )
            } else {
                DetailGlassPanel {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        DetailMetaInfo(
                            meta = meta,
                            ratings = if (actionsShown) emptyList() else ratings,
                        )
                        if (meta.description.isNullOrBlank()) PreviewTextLines()
                    }
                }
            }
            Spacer(Modifier.height(DetailPanelGap))
        }
    }
}

/** The page's play panel, ratings, own rating and dock, with quiet shapes for what can be played and done. */
@Composable
private fun PreviewActions(
    metaId: String,
    ratings: List<MetaExternalRating>,
    dockShown: Boolean,
    isTablet: Boolean,
    canRate: Boolean,
) {
    val color = MaterialTheme.nuvio.colors.skeleton
    val progress = rememberWatchedFraction(metaId)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().detailGlassSurface()) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(PlayCircleSize).background(MaterialTheme.themePalette.accentBrush(), CircleShape))
                Box(Modifier.size(width = 120.dp, height = 16.dp).background(color, CircleShape))
            }
            progress?.let {
                NuvioProgressBar(
                    progress = it,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp),
                    height = 5.dp,
                    trackColor = Color.White.copy(alpha = 0.45f),
                    fillColor = MaterialTheme.nuvio.colors.accent,
                )
            }
        }
        DetailRatingsPill(ratings = ratings, topSpacing = DetailActionsGap)
        if (canRate) {
            Row(
                modifier = Modifier
                    .padding(top = DetailActionsGap)
                    .fillMaxWidth()
                    .height(RatingsPillHeight)
                    .detailGlassSurface(shape = CircleShape)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.size(width = 84.dp, height = 12.dp).background(color, CircleShape))
                Box(Modifier.size(width = 136.dp, height = 12.dp).background(color, CircleShape))
            }
        }
        if (dockShown) {
            val iconSize = if (isTablet) 52.dp else 48.dp
            Column(
                modifier = Modifier
                    .padding(top = DetailActionsGap)
                    .fillMaxWidth()
                    .detailGlassSurface()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(if (isTablet) 20.dp else 12.dp)) {
                    repeat(5) {
                        Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(24.dp).background(color, CircleShape))
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .padding(top = DetailActionsGap)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 140.dp, height = CollapsedDockHeight)
                    .detailGlassSurface(shape = CircleShape),
            )
        }
    }
}

/** How much was watched of what the page would play, which has a bar for it. Null for nothing. */
@Composable
private fun rememberWatchedFraction(metaId: String): Float? {
    val watchProgress by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    return remember(watchProgress.entries, metaId) {
        watchProgress.entries
            .filter { it.parentMetaId == metaId }
            .maxByOrNull { it.lastUpdatedEpochMs }
            ?.takeIf { !it.isEffectivelyCompleted && it.progressFraction > 0f }
            ?.progressFraction
    }
}

@Composable
private fun PreviewTextLines() {
    val color = MaterialTheme.nuvio.colors.skeleton
    val shape = RoundedCornerShape(6.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(12.dp).background(color, shape))
        Box(Modifier.fillMaxWidth(0.94f).height(12.dp).background(color, shape))
        Box(Modifier.fillMaxWidth(0.6f).height(12.dp).background(color, shape))
    }
}

/** Tablets have their artwork across the whole page and the title over its lower corner. */
@Composable
private fun TabletCardPreview(
    meta: MetaDetails,
    poster: String?,
    settings: MetaScreenSettingsUiState,
    ratings: List<MetaExternalRating>,
    cinematic: Boolean,
    cinematicBackdrop: ImageBitmap?,
    glassBackdrop: NuvioBackdrop?,
    heroGradientColor: Color?,
    viewportHeight: Dp,
    landscape: Boolean,
    canRate: Boolean,
) {
    val hasArtwork = meta.background != null || meta.poster != null
    var backdropLoaded by remember(meta.background, meta.poster) { mutableStateOf(!hasArtwork) }
    val backdropAlpha = animateFloatAsState(
        targetValue = if (backdropLoaded) 1f else 0f,
        animationSpec = NuvioMotion.standard(),
        label = "cinema_preview_backdrop",
    )
    val enabledSections = remember(settings.items) {
        settings.items.filter { it.enabled }.map { it.key }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (glassBackdrop != null) Modifier.nuvioBackdropSource(glassBackdrop) else Modifier),
        ) {
            PosterStandIn(poster = poster, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background((heroGradientColor ?: MaterialTheme.colorScheme.background).copy(alpha = 0.6f)),
            )
            Box(modifier = Modifier.graphicsLayer { alpha = backdropAlpha.value }) {
                TabletDetailBackdrop(
                    meta = meta,
                    cinematic = cinematic,
                    backdropImage = cinematicBackdrop,
                    scrollOffsetPx = { 0f },
                    heroHeightPx = { 0 },
                    heroTrailerSourceUrl = null,
                    heroTrailerSourceAudioUrl = null,
                    heroTrailerReady = false,
                    heroTrailerPlayWhenReady = { false },
                    heroTrailerMuted = true,
                    heroGradientColor = heroGradientColor,
                    onBackdropLoaded = { _, _ -> backdropLoaded = true },
                    onHeroTrailerReady = {},
                    onHeroTrailerFinished = {},
                )
            }
        }
        TabletDetailHero(
            meta = meta,
            showOverview = MetaScreenSectionKey.OVERVIEW in enabledSections,
            ratings = ratings,
            horizontalPadding = 32.dp,
            viewportHeight = viewportHeight,
            heroTrailerSourceUrl = null,
            heroTrailerReady = false,
            heroTrailerMuted = true,
            onHeroTrailerMuteToggle = {},
            onHeightChanged = {},
            // Keeps the room the page's actions take, so that the title above sits where the page has it.
            actions = if (MetaScreenSectionKey.ACTIONS in enabledSections) {
                {
                    // In portrait the icons and the rating stars each have a row of their own.
                    val height = when {
                        landscape -> 56.dp
                        canRate -> 128.dp + 16.dp + TabletRatingStarsHeight
                        else -> 128.dp
                    }
                    Spacer(Modifier.height(if (ratings.isEmpty()) height else height + 16.dp + RatingsPillHeight))
                }
            } else {
                null
            },
        )
    }
}

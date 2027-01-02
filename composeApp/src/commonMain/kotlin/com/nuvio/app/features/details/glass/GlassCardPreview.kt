package com.nuvio.app.features.details.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.cache.rememberPosterImageLoader
import com.nuvio.app.core.ui.AppIconResource
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.appIconPainter
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberArtworkDominantColor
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
    val pageArtwork = rememberPageArtwork(backdropUrl.takeIf { cinematic })
    val pageScene = rememberPageScene(backdropUrl.takeIf { cinematic })
    val dominantColorEnabled = settings.backgroundMode == MetaScreenBackgroundMode.DominantColor && backdropUrl != null
    val extractedColor = rememberArtworkDominantColor(url = backdropUrl, enabled = dominantColorEnabled)
    // Read only where it is drawn: it runs while the card is still moving.
    val pageColor = animateColorAsState(
        targetValue = if (dominantColorEnabled && extractedColor != null) {
            dominantBackdropBlendColor(extractedColor, backgroundColor)
        } else {
            backgroundColor
        },
        animationSpec = NuvioMotion.emphasized(),
        label = "cinema_preview_color",
    )
    val heroGradientColor: () -> Color? = remember(pageColor, dominantColorEnabled) {
        { pageColor.value.takeIf { dominantColorEnabled } }
    }
    val ratings = overallRatings(
        meta = meta,
        showOverallRatings = settings.showOverallRatings,
        isMdbListActive = mdbListSettings.isActive,
    )
    val artworkBackdrop = rememberNuvioBackdrop()
    val glassBackdrop = artworkBackdrop.takeIf { cinematic || dominantColorEnabled }

    DetailPageTheme(
        posterUrl = meta.poster,
        artworkUrl = backdropUrl,
        glassBackdrop = glassBackdrop,
    ) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .clipToBounds()
                .drawBehind { drawRect(pageColor.value) },
        ) {
            // The same measures as the page takes.
            val screenHeight = maxHeight - overscanBottom
            if (minOf(maxWidth, screenHeight) >= 600.dp) {
                if (glassBackdrop != null) {
                    PreviewFrostSource(backdrop = glassBackdrop, artwork = pageArtwork, background = { pageColor.value })
                }
                TabletCardPreview(
                    meta = meta,
                    poster = preview.poster,
                    settings = settings,
                    ratings = ratings,
                    cinematic = cinematic,
                    pageScene = pageScene,
                    heroGradientColor = heroGradientColor,
                    viewportHeight = screenHeight,
                    landscape = maxWidth > screenHeight,
                    canRate = canRate,
                )
            } else {
                val isTablet = maxWidth >= 720.dp
                val heroHeight = detailHeroHeight(maxWidth - verticalBarWidth(), isTablet)
                val contentMaxWidth = detailTabletContentMaxWidth(maxWidth, isTablet)
                if (glassBackdrop != null) {
                    PreviewFrostSource(backdrop = glassBackdrop, artwork = pageArtwork, background = { pageColor.value })
                }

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
                    Box(Modifier.fillMaxSize()) {
                        DetailArtworkBackdrop(image = pageScene, background = backgroundColor, measured = pageArtwork)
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
                }
                if (settings.backgroundMode.usesBackdropBackground && !cinematic) {
                    HeroBlendBand(color = { pageColor.value }, heroHeight = heroHeight)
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

/** [DetailFrostSource] on a colour that is being animated, which only this is composed for. */
@Composable
private fun PreviewFrostSource(backdrop: NuvioBackdrop, artwork: ImageBitmap?, background: () -> Color) {
    DetailFrostSource(backdrop = backdrop, artwork = artwork, background = background())
}

/** Melts the hero's lower edge into a page background that isn't plain, as the page does. */
@Composable
private fun HeroBlendBand(color: () -> Color, heroHeight: Dp) {
    val fadeIn = heroHeight * DETAIL_HERO_BLEND_FADE_IN_FRACTION
    val bandHeight = fadeIn + DETAIL_HERO_BLEND_FADE_OUT
    Box(
        modifier = Modifier
            .offset(y = heroHeight - fadeIn)
            .fillMaxWidth()
            .height(bandHeight)
            .drawWithCache {
                val brush = detailHeroBlendBrush(color = color(), peakFraction = fadeIn / bandHeight)
                onDrawBehind { drawRect(brush) }
            },
    )
}

/** The play bar and, where the page has it next, the overview. */
@Composable
private fun PreviewSections(
    meta: MetaDetails,
    settings: MetaScreenSettingsUiState,
    ratings: List<MetaExternalRating>,
    modifier: Modifier,
) {
    val shown = remember(settings.items) { settings.items.filter { it.enabled }.map { it.key } }
    Column(modifier = modifier) {
        PreviewPlayBar(
            meta = meta,
            // Else they are in the overview.
            ratings = if (MetaScreenSectionKey.OVERVIEW in shown) emptyList() else ratings,
            actionsShown = MetaScreenSectionKey.ACTIONS in shown,
        )
        Spacer(Modifier.height(DetailPanelGap))
        // The actions are in the play bar, wherever they are in the order.
        if (shown.firstOrNull { it != MetaScreenSectionKey.ACTIONS } == MetaScreenSectionKey.OVERVIEW) {
            DetailGlassPanel {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    DetailMetaInfo(meta = meta, ratings = ratings)
                    if (meta.description.isNullOrBlank()) PreviewTextLines()
                }
            }
        }
    }
}

/** The page's play panel and ratings, with a quiet shape for what can be played. */
@Composable
private fun PreviewPlayBar(meta: MetaDetails, ratings: List<MetaExternalRating>, actionsShown: Boolean) {
    // Only what the page made before: a row of cards is not the place to prepare any.
    val art = rememberShownPlayArt(meta.id)
    val scale = playPanelScale()
    val progress = rememberWatchedFraction(meta.id)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PlayPanelHeight * scale)
                .detailGlassSurface(shape = CircleShape)
                .background(PlayPanelSmoke),
        ) {
            PlayArtwork(state = art, shown = { 1f }, modifier = Modifier.matchParentSize())
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = PlayPillInset)
                    .size(width = art.art?.spec?.pillWidth?.dp ?: PlayPillMinWidth, height = PlayPillHeight * scale)
                    .playGlass(state = art) { it.pill },
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    painter = appIconPainter(AppIconResource.PlayerPlay),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 15.dp).size(24.dp),
                    tint = Color.White,
                )
                progress?.let {
                    NuvioProgressBar(
                        progress = it,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                        height = 3.dp,
                        trackColor = Color.White.copy(alpha = 0.32f),
                    )
                }
            }
            if (actionsShown) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = PlayToggleInset)
                        .size(PlayToggleSize)
                        .playGlass(state = art) { it.toggle },
                )
            }
        }
        DetailRatingsPill(ratings = ratings, topSpacing = DetailActionsGap)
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
    pageScene: ImageBitmap?,
    heroGradientColor: () -> Color?,
    viewportHeight: Dp,
    landscape: Boolean,
    canRate: Boolean,
) {
    val hasArtwork = meta.background != null || meta.poster != null
    val plainColor = MaterialTheme.colorScheme.background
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
        Box(modifier = Modifier.fillMaxSize()) {
            PosterStandIn(poster = poster, modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect((heroGradientColor() ?: plainColor).copy(alpha = 0.6f)) },
            )
            Box(modifier = Modifier.graphicsLayer { alpha = backdropAlpha.value }) {
                TabletDetailBackdrop(
                    meta = meta,
                    cinematic = cinematic,
                    backdropImage = pageScene,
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

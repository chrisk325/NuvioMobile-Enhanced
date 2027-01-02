package com.nuvio.app.features.cinema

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.app.core.cache.rememberPosterImageLoader
import com.nuvio.app.core.ui.ArtworkBackdrop
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.core.ui.rememberArtworkDominantColor
import com.nuvio.app.core.ui.verticalBarWidth
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_IN_FRACTION
import com.nuvio.app.features.details.DETAIL_HERO_BLEND_FADE_OUT
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaScreenBackgroundMode
import com.nuvio.app.features.details.MetaScreenSectionKey
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.details.glass.GlassCardPreview
import com.nuvio.app.features.details.rememberGlassDetailsDesign
import com.nuvio.app.features.details.MetaScreenSettingsUiState
import com.nuvio.app.features.details.components.DetailHero
import com.nuvio.app.features.details.components.DetailMetaInfo
import com.nuvio.app.features.details.components.TabletDetailBackdrop
import com.nuvio.app.features.details.components.TabletDetailHero
import com.nuvio.app.features.details.components.detailHeroHeight
import com.nuvio.app.features.details.detailHeroBlendBrush
import com.nuvio.app.features.details.detailTabletContentMaxWidth
import com.nuvio.app.features.details.dominantBackdropBlendColor
import com.nuvio.app.features.details.toPlaceholderMeta
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.mdblist.MdbListSettingsRepository
import com.nuvio.app.features.ratings.rememberCanRate
import com.nuvio.app.features.ratings.userRatingTarget

/**
 * A light stand-in for a title's details page: its hero exactly where the page has it, and what the
 * list already knows about the title below. Shown by the cards beside the open one, and by the open
 * one until its page fades in over it.
 */
@Composable
internal fun CinemaCardPreview(preview: MetaPreview, modifier: Modifier = Modifier) {
    if (rememberGlassDetailsDesign()) {
        GlassCardPreview(preview = preview, modifier = modifier)
        return
    }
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

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .drawBehind { drawRect(pageColor.value) },
    ) {
        // The same measures as the page takes.
        val screenHeight = maxHeight - overscanBottom
        if (minOf(maxWidth, screenHeight) >= 600.dp) {
            TabletCardPreview(
                meta = meta,
                poster = preview.poster,
                settings = settings,
                isMdbListActive = mdbListSettings.isActive,
                cinematic = cinematic,
                cinematicBackdrop = cinematicBackdrop,
                heroGradientColor = heroGradientColor,
                viewportHeight = screenHeight,
                landscape = maxWidth > screenHeight,
                canRate = canRate,
            )
        } else {
            val isTablet = maxWidth >= 720.dp
            val heroHeight = detailHeroHeight(maxWidth - verticalBarWidth(), isTablet)
            val contentMaxWidth = detailTabletContentMaxWidth(maxWidth, isTablet)

            if (cinematic) {
                val scrim = remember(backgroundColor) { SolidColor(backgroundColor.copy(alpha = 0.36f)) }
                ArtworkBackdrop(image = cinematicBackdrop, scrim = scrim)
            }
            if (settings.backgroundMode.usesBackdropBackground) {
                HeroBlendBand(color = { pageColor.value }, heroHeight = heroHeight)
            }
            // Under the hero, whose own backdrop is transparent until it has loaded.
            PosterStandIn(
                poster = preview.poster,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                DetailHero(
                    meta = meta,
                    isTablet = isTablet,
                    contentMaxWidth = contentMaxWidth,
                    heroGradientColor = heroGradientColor,
                    cinematicBackground = cinematic,
                    panEnabled = false,
                )
                PreviewSections(
                    meta = meta,
                    settings = settings,
                    isMdbListActive = mdbListSettings.isActive,
                    isTablet = isTablet,
                    canRate = canRate,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(horizontal = if (isTablet) 32.dp else 18.dp)
                        .widthIn(max = contentMaxWidth)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

/** The user rating stars with their padding, on a phone and on a tablet. */
private val RatingStarsHeight = 42.dp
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

/** The page's opening sections, in the order they are set up in. */
@Composable
private fun PreviewSections(
    meta: MetaDetails,
    settings: MetaScreenSettingsUiState,
    isMdbListActive: Boolean,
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
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        sections.forEach { section ->
            if (section == MetaScreenSectionKey.ACTIONS) {
                PreviewActions(iconActionRow = settings.iconActionRow, isTablet = isTablet, canRate = canRate)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DetailMetaInfo(
                        meta = meta,
                        showOverallRatings = settings.showOverallRatings,
                        isMdbListActive = isMdbListActive,
                    )
                    if (meta.description.isNullOrBlank()) PreviewTextLines()
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** Quiet shapes where the page has its play button and actions. */
@Composable
private fun PreviewActions(iconActionRow: Boolean, isTablet: Boolean, canRate: Boolean) {
    val color = MaterialTheme.nuvio.colors.skeleton
    val buttonHeight = if (isTablet) 56.dp else 52.dp
    val playShape = RoundedCornerShape(40.dp)
    Column(
        modifier = Modifier
            .widthIn(max = if (isTablet) 520.dp else 420.dp)
            .fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (iconActionRow) {
            Box(Modifier.fillMaxWidth().height(buttonHeight).background(color, playShape))
            Row(horizontalArrangement = Arrangement.spacedBy(if (isTablet) 20.dp else 16.dp)) {
                repeat(4) { Box(Modifier.size(buttonHeight).background(color, CircleShape)) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).height(buttonHeight).background(color, playShape))
                Box(Modifier.size(buttonHeight).background(color, CircleShape))
            }
        }
        if (canRate) Spacer(Modifier.height(RatingStarsHeight))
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
    isMdbListActive: Boolean,
    cinematic: Boolean,
    cinematicBackdrop: ImageBitmap?,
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
        TabletDetailHero(
            meta = meta,
            showOverview = MetaScreenSectionKey.OVERVIEW in enabledSections,
            showOverallRatings = settings.showOverallRatings,
            isMdbListActive = isMdbListActive,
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
                    Spacer(Modifier.height(height))
                }
            } else {
                null
            },
        )
    }
}

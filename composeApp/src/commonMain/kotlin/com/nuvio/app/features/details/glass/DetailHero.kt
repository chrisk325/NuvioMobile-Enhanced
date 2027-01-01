package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.focusedAlignment
import com.nuvio.app.core.ui.heroStretchHeight
import com.nuvio.app.core.ui.heroStretchZoom
import com.nuvio.app.core.ui.platformPhysicalTopInset
import com.nuvio.app.core.ui.rememberBackdropFocusState
import com.nuvio.app.core.ui.revealAlpha
import com.nuvio.app.core.ui.verticalBarWidth
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.details.components.detailHeroHeight
import com.nuvio.app.features.details.components.loadedBackdropImageBitmap
import com.nuvio.app.features.player.MiniPlayerController
import com.nuvio.app.isIos
import com.nuvio.app.navigation.LocalUseNativeNavigation
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun DetailHero(
    meta: MetaDetails,
    isTablet: Boolean = false,
    scrollOffset: () -> Int = { 0 },
    stretchPx: () -> Float = { 0f },
    contentMaxWidth: Dp = 560.dp,
    onHeightChanged: (Int) -> Unit = {},
    heroTrailerSourceUrl: String? = null,
    heroTrailerSourceAudioUrl: String? = null,
    heroTrailerReady: Boolean = false,
    heroTrailerPlayWhenReady: () -> Boolean = { false },
    heroTrailerMuted: Boolean = true,
    /** Read only where it is drawn, as it is animated. */
    heroGradientColor: () -> Color? = { null },
    cinematicBackground: Boolean = false,
    /** For a page without the overview, which tells them otherwise. */
    showGenres: Boolean = false,
    onBackdropLoaded: (Painter, ImageBitmap?) -> Unit = { _, _ -> },
    onHeroTrailerMuteToggle: () -> Unit = {},
    onHeroTrailerReady: () -> Unit = {},
    onHeroTrailerEnded: () -> Unit = {},
    onHeroTrailerError: () -> Unit = {},
    /** False keeps the backdrop centered and still, for a hero that only stands in for the page's. */
    panEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
    ) {
        val heroContainerWidth = maxWidth
        val heroHeight = detailHeroHeight(maxWidth - verticalBarWidth(), isTablet)
        val trailerAlpha by animateFloatAsState(
            targetValue = if (heroTrailerReady) 1f else 0f,
            animationSpec = NuvioMotion.standard(),
            label = "detail_hero_trailer_alpha",
        )
        val muteIconSize = if (isTablet) 20.dp else 22.dp
        val heroChromeTopPadding = if (LocalUseNativeNavigation.current) {
            platformPhysicalTopInset() + 8.dp
        } else {
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
        }
        val plainBackground = MaterialTheme.colorScheme.background
        var logoLoadError by remember(meta.id, meta.logo) {
            mutableStateOf(false)
        }
        val logoUrl = meta.logo?.takeIf { it.isNotBlank() }

        val heroBaseHeightPx = with(LocalDensity.current) { heroHeight.roundToPx() }
        LaunchedEffect(heroBaseHeightPx) { onHeightChanged(heroBaseHeightPx) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heroStretchHeight(heroHeight, stretchPx)
                .graphicsLayer {
                    clip = true
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                // On a cinematic page the picture lies below the list, for the panels to be glass over it.
                if (!cinematicBackground) {
                    HeroArtworkLayers(
                        meta = meta,
                        isTablet = isTablet,
                        width = heroContainerWidth,
                        height = heroHeight,
                        scrollOffset = scrollOffset,
                        stretchPx = stretchPx,
                        heroTrailerSourceUrl = heroTrailerSourceUrl,
                        heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                        heroTrailerReady = heroTrailerReady,
                        heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                        heroTrailerMuted = heroTrailerMuted,
                        trailerAlpha = { trailerAlpha },
                        bottomColor = { heroGradientColor() ?: plainBackground },
                        dissolves = false,
                        panEnabled = panEnabled,
                        onBackdropLoaded = onBackdropLoaded,
                        onHeroTrailerReady = onHeroTrailerReady,
                        onHeroTrailerEnded = onHeroTrailerEnded,
                        onHeroTrailerError = onHeroTrailerError,
                    )
                }
                if (heroTrailerSourceUrl != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                enabled = heroTrailerReady,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onHeroTrailerMuteToggle,
                            ),
                    )
                    AnimatedContent(
                        targetState = heroTrailerMuted,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(LocalVerticalBarPadding.current)
                            .padding(top = heroChromeTopPadding, end = if (isTablet) 24.dp else 12.dp)
                            .graphicsLayer { alpha = trailerAlpha }
                            .size(HeroMuteButtonSize)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.34f)),
                        contentAlignment = Alignment.Center,
                        transitionSpec = {
                            (fadeIn(animationSpec = NuvioMotion.quick()) + scaleIn(
                                initialScale = 0.82f,
                                animationSpec = NuvioMotion.quick(),
                            )) togetherWith (fadeOut(animationSpec = NuvioMotion.exit()) + scaleOut(
                                targetScale = 1.12f,
                                animationSpec = NuvioMotion.exit(),
                            ))
                        },
                        label = "detail_hero_trailer_mute_icon",
                    ) { muted ->
                        // Without a box of its own the icon would be stretched to the button's size.
                        Box(modifier = Modifier.size(HeroMuteButtonSize), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(muteIconSize),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isTablet) 32.dp else 18.dp)
                        .padding(bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (logoUrl != null && !logoLoadError) {
                        AsyncImage(
                            model = logoUrl,
                            contentDescription = stringResource(Res.string.detail_logo_content_description, meta.name),
                            modifier = Modifier
                                .fillMaxWidth(if (isTablet) 0.72f else 0.82f)
                                .widthIn(max = contentMaxWidth)
                                .height(if (isTablet) 100.dp else 116.dp)
                                .holdToCopy(meta.name, onTap = onHeroTrailerMuteToggle.takeIf { heroTrailerReady }),
                            alignment = Alignment.Center,
                            contentScale = ContentScale.Fit,
                            onError = { logoLoadError = true },
                        )
                    } else {
                        Text(
                            text = meta.name,
                            style = if (isTablet) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.holdToCopy(meta.name, onTap = onHeroTrailerMuteToggle.takeIf { heroTrailerReady }),
                        )
                    }

                    if (!meta.tagline.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        DetailTagline(
                            tagline = meta.tagline,
                            onTap = onHeroTrailerMuteToggle.takeIf { heroTrailerReady },
                            modifier = Modifier.widthIn(max = contentMaxWidth),
                        )
                    }

                    if (showGenres && meta.genres.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = meta.genres.take(3).joinToString(" \u2022 "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The hero's picture and trailer for a cinematic page, behind its list. They reach on below the hero,
 * to under the play bar, and melt into the page on the way.
 */
@Composable
internal fun DetailHeroArtwork(
    meta: MetaDetails,
    isTablet: Boolean,
    /** How far the hero has been scrolled up. */
    scrollOffsetPx: () -> Float,
    modifier: Modifier = Modifier,
    stretchPx: () -> Float = { 0f },
    heroTrailerSourceUrl: String? = null,
    heroTrailerSourceAudioUrl: String? = null,
    heroTrailerReady: Boolean = false,
    heroTrailerPlayWhenReady: () -> Boolean = { false },
    heroTrailerMuted: Boolean = true,
    onBackdropLoaded: (Painter, ImageBitmap?) -> Unit = { _, _ -> },
    onHeroTrailerReady: () -> Unit = {},
    onHeroTrailerEnded: () -> Unit = {},
    onHeroTrailerError: () -> Unit = {},
    panEnabled: Boolean = true,
    /** Whether any of it can be seen; its picture rests while none can. */
    visible: () -> Boolean = { true },
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val width = maxWidth
        val height = detailHeroHeight(maxWidth - verticalBarWidth(), isTablet) + HeroArtworkOverlap
        val plainBackground = MaterialTheme.colorScheme.background
        val trailerAlpha = animateFloatAsState(
            targetValue = if (heroTrailerReady) 1f else 0f,
            animationSpec = NuvioMotion.standard(),
            label = "detail_hero_artwork_trailer_alpha",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // Taller than the screen itself in landscape.
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .heroStretchHeight(height, stretchPx)
                .graphicsLayer {
                    translationY = -scrollOffsetPx()
                    clip = true
                },
        ) {
            HeroArtworkLayers(
                meta = meta,
                isTablet = isTablet,
                width = width,
                height = height,
                scrollOffset = { scrollOffsetPx().roundToInt() },
                stretchPx = stretchPx,
                heroTrailerSourceUrl = heroTrailerSourceUrl,
                heroTrailerSourceAudioUrl = heroTrailerSourceAudioUrl,
                heroTrailerReady = heroTrailerReady,
                heroTrailerPlayWhenReady = heroTrailerPlayWhenReady,
                heroTrailerMuted = heroTrailerMuted,
                trailerAlpha = { trailerAlpha.value },
                bottomColor = { plainBackground },
                dissolves = true,
                panEnabled = panEnabled,
                panRunning = visible,
                onBackdropLoaded = onBackdropLoaded,
                onHeroTrailerReady = onHeroTrailerReady,
                onHeroTrailerEnded = onHeroTrailerEnded,
                onHeroTrailerError = onHeroTrailerError,
            )
        }
    }
}

private val HeroMuteButtonSize = 40.dp

/** The room below the hero that its picture is still behind: the play panel's and the next one's. */
internal val HeroArtworkOverlap = 150.dp

@Composable
private fun HeroArtworkLayers(
    meta: MetaDetails,
    isTablet: Boolean,
    width: Dp,
    height: Dp,
    scrollOffset: () -> Int,
    stretchPx: () -> Float,
    heroTrailerSourceUrl: String?,
    heroTrailerSourceAudioUrl: String?,
    heroTrailerReady: Boolean,
    heroTrailerPlayWhenReady: () -> Boolean,
    heroTrailerMuted: Boolean,
    trailerAlpha: () -> Float,
    /** What a page without blurred artwork, and a trailer, end in at the lower edge. */
    bottomColor: () -> Color,
    dissolves: Boolean,
    panEnabled: Boolean,
    panRunning: () -> Boolean = { true },
    onBackdropLoaded: (Painter, ImageBitmap?) -> Unit,
    onHeroTrailerReady: () -> Unit,
    onHeroTrailerEnded: () -> Unit,
    onHeroTrailerError: () -> Unit,
) {
    // Dissolving with the picture leaves the trailer no edge either; iOS plays it on a surface of its own,
    // which can't be drawn into a layer.
    val trailerDissolves = dissolves && !isIos
    val trailer: @Composable () -> Unit = {
        if (heroTrailerSourceUrl != null) {
            HeroTrailerPlayerSurface(
                sourceUrl = heroTrailerSourceUrl,
                sourceAudioUrl = heroTrailerSourceAudioUrl,
                playWhenReady = heroTrailerPlayWhenReady() && !MiniPlayerController.isActive,
                muted = heroTrailerMuted,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .heroStretchZoom(stretchPx)
                    .graphicsLayer {
                        alpha = trailerAlpha()
                        translationY = scrollOffset() * HERO_PARALLAX
                        scaleX = HERO_PICTURE_SCALE
                        scaleY = HERO_PICTURE_SCALE
                    },
                onReady = onHeroTrailerReady,
                onEnded = onHeroTrailerEnded,
                onError = onHeroTrailerError,
            )
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        // Over blurred artwork the picture has no lower edge: it dissolves into it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (dissolves) Modifier.dissolveHeroArtwork() else Modifier),
        ) {
            val imageUrl = meta.background ?: meta.poster
            if (imageUrl != null) {
                val backdropFocus = rememberBackdropFocusState(imageUrl)
                val panBackdrop = !isTablet
                // Phones lay the backdrop out at its full (landscape) width and slide it
                // with a float translation, which moves sub-pixel for a smooth pan.
                var backdropAspect by remember(imageUrl) { mutableStateOf(DefaultBackdropAspect) }
                val panBias = rememberBackdropPanBias(
                    key = imageUrl,
                    enabled = panBackdrop && panEnabled && panRunning() && backdropFocus.isResolved && !heroTrailerReady,
                )
                val containerWidth = width
                val panWidth = maxOf(containerWidth, height * backdropAspect)
                val panOverflowPx = with(LocalDensity.current) { (panWidth - containerWidth).toPx() }
                // A stand-in has other artwork under its backdrop, so the backdrop dissolves in over it.
                val dissolve = if (panEnabled) {
                    null
                } else {
                    animateFloatAsState(
                        targetValue = backdropFocus.revealAlpha,
                        animationSpec = NuvioMotion.standard(),
                        label = "detail_hero_backdrop_dissolve",
                    )
                }
                AsyncImage(
                    model = imageUrl,
                    contentDescription = meta.name,
                    imageLoader = com.nuvio.app.core.cache.rememberBackgroundImageLoader(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .then(
                            if (panBackdrop) Modifier.requiredWidth(panWidth) else Modifier.fillMaxWidth(),
                        )
                        .height(height)
                        .heroStretchZoom(stretchPx)
                        .graphicsLayer {
                            alpha = dissolve?.value ?: backdropFocus.revealAlpha
                            translationY = scrollOffset() * HERO_PARALLAX
                            // bias -1 shows the left edge, 1 the right edge.
                            translationX = if (panBackdrop) -panBias.value * panOverflowPx / 2f else 0f
                            scaleX = HERO_PICTURE_SCALE
                            scaleY = HERO_PICTURE_SCALE
                        },
                    alignment = if (panBackdrop) {
                        Alignment.Center
                    } else {
                        backdropFocus.focusedAlignment(Alignment.TopCenter)
                    },
                    contentScale = ContentScale.Crop,
                    onSuccess = { state ->
                        val image = state.result.image
                        if (image.width > 0 && image.height > 0) {
                            backdropAspect = image.width.toFloat() / image.height
                        }
                        backdropFocus.onImageLoaded(state.result.image)
                        onBackdropLoaded(
                            state.painter,
                            loadedBackdropImageBitmap(state.result),
                        )
                    },
                    onError = { backdropFocus.onImageFailed() },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                )
            }
            if (trailerDissolves) trailer()
            if (dissolves) Box(Modifier.fillMaxSize().background(CinematicHeroShade))
        }
        if (!trailerDissolves) trailer()
        if (!trailerDissolves) Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isTablet) 360.dp else 320.dp)
                .align(Alignment.BottomCenter)
                .graphicsLayer {
                    // The trailer has a hard edge, which needs the shade at its full strength.
                    alpha = if (dissolves) trailerAlpha() else 1f
                }
                .drawWithCache {
                    val color = bottomColor()
                    val shade = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.16f to color.copy(alpha = 0.04f),
                            0.32f to color.copy(alpha = 0.14f),
                            0.50f to color.copy(alpha = 0.34f),
                            0.68f to color.copy(alpha = 0.62f),
                            0.84f to color.copy(alpha = 0.84f),
                            1.00f to color,
                        ),
                    )
                    onDrawBehind { drawRect(shade) }
                },
        )
    }
}

/**
 * Horizontal pan position of the hero backdrop, from -1 (left edge) to 1 (right edge):
 * from the center out to the left edge, then left to right and back again, forever.
 * Pauses (keeping its position) while [enabled] is false, e.g. while the trailer plays.
 */
@Composable
private fun rememberBackdropPanBias(key: Any?, enabled: Boolean): State<Float> {
    val bias = remember(key) { Animatable(0f) }
    // Edge the pan is heading to; kept across pauses so it resumes the same way.
    val target = remember(key) { floatArrayOf(-1f) }
    LaunchedEffect(bias, enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            // A full edge-to-edge sweep (distance 2) takes BackdropPanSweepMillis.
            val remaining = kotlin.math.abs(target[0] - bias.value) / 2f
            bias.animateTo(
                targetValue = target[0],
                animationSpec = tween(
                    durationMillis = (BackdropPanSweepMillis * remaining).roundToInt().coerceAtLeast(1),
                    easing = EaseInOutSine,
                ),
            )
            target[0] = -target[0]
        }
    }
    return bias.asState()
}

/** Symmetric sine ease-in-out: gentle, even turnarounds at both edges. */
private val EaseInOutSine = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/** TMDB backdrops are 16:9; used until the real image size is known. */
private const val DefaultBackdropAspect = 16f / 9f

private const val BackdropPanSweepMillis = 12_000

/** Behind the title and the tagline, and on under the first panels, where the picture dissolves. */
private val CinematicHeroShade = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.38f to Color.Transparent,
    0.58f to Color.Black.copy(alpha = 0.22f),
    0.78f to Color.Black.copy(alpha = 0.36f),
    1.00f to Color.Black.copy(alpha = 0.36f),
)

/** The picture is a little larger than the hero, for its edges not to show as it moves. */
private const val HERO_PICTURE_SCALE = 1.08f

/** The part of the page's scrolling the picture lags behind by. */
private const val HERO_PARALLAX = 0.5f

/** The part of its height below which the picture dissolves: from about the middle of the logo. */
private const val HERO_FADE_START = 0.44f

/** The part of its height at which nothing is left of it: under the play bar, whose glass shows the page. */
private const val HERO_FADE_END = 0.88f

/** Eased at both ends, as a straight gradient shows a line where it starts and where it ends. */
private val HeroFadeStops: Array<Pair<Float, Color>> = Array(17) { index ->
    val t = index / 16f
    t to Color.Black.copy(alpha = 1f - t * t * t * (t * (t * 6f - 15f) + 10f))
}

/** Lets the picture melt into the blurred page below it, as the home screen's hero does. */
internal fun Modifier.dissolveHeroArtwork(): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val fade = Brush.verticalGradient(
        colorStops = HeroFadeStops,
        startY = size.height * HERO_FADE_START,
        endY = size.height * HERO_FADE_END,
    )
    onDrawWithContent {
        drawContent()
        drawRect(fade, blendMode = BlendMode.DstIn)
    }
}

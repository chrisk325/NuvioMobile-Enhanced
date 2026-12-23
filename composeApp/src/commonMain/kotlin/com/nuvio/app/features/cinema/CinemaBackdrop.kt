package com.nuvio.app.features.cinema

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import com.nuvio.app.core.cache.rememberPosterImageLoader
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.rememberArtworkBackdrop
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import kotlin.math.floor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull

/** Hides the soft edges the blur leaves. */
private const val BackdropScale = 1.08f

private val BackdropScrim = Brush.verticalGradient(
    // Darker where the status bar's white icons are.
    0f to Color.Black.copy(alpha = 0.55f),
    0.5f to Color.Black.copy(alpha = 0.35f),
    1f to Color.Black.copy(alpha = 0.45f),
)

/**
 * The blurred artwork behind the cards, which dissolves from one title to the next as they are
 * swiped.
 *
 * [position] is the pager's page plus its offset fraction, and [alpha] fades the whole backdrop.
 * Both may change every frame: they are only read while drawing.
 */
@Composable
internal fun CinemaBackdrop(
    items: List<CinemaItem>,
    position: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val currentPosition by rememberUpdatedState(position)
    val currentAlpha by rememberUpdatedState(alpha)
    val layers = remember(items) { BackdropLayers(items.size) { currentPosition() } }
    val page by remember(layers) { derivedStateOf { layers.basePage } }
    val visible by remember { derivedStateOf { currentAlpha() > 0f } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = currentAlpha().coerceIn(0f, 1f)
                // Drawn once and then only faded, while it fades.
                compositingStrategy = if (this.alpha < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent { if (visible) drawContent() }
            .background(MaterialTheme.colorScheme.background),
    ) {
        // The two pages on screen and one ahead on either side.
        for (index in (page - 1).coerceAtLeast(0)..(page + 2).coerceAtMost(items.lastIndex)) {
            val item = items[index]
            key(index, item.posterKey) {
                BackdropPage(
                    preview = item.preview,
                    reveal = layers.reveals[index],
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            this.alpha = layers.alphaOf(index)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            scaleX = BackdropScale
                            scaleY = BackdropScale
                        },
                )
            }
        }
        Box(Modifier.fillMaxSize().background(BackdropScrim))
    }
}

private class BackdropLayers(private val count: Int, private val position: () -> Float) {
    /** How far each page's artwork has faded in since it loaded. */
    val reveals = Array(count) { mutableFloatStateOf(0f) }

    private val clampedPosition: Float
        get() = position().coerceIn(0f, (count - 1).toFloat())

    /** The lower of the two pages on screen. */
    val basePage: Int
        get() = floor(clampedPosition).toInt()

    /**
     * The upper page dissolves in over the lower one, which stays opaque so that the background
     * never shines through. Only while the upper one has no artwork yet does the lower one fade.
     */
    fun alphaOf(page: Int): Float {
        val position = clampedPosition
        val base = floor(position).toInt()
        val fraction = position - base
        return when (page) {
            base -> {
                val covered = if (fraction > 0f) 1f - reveals[base + 1].floatValue else 0f
                reveals[page].floatValue * (1f - fraction * covered)
            }
            base + 1 -> reveals[page].floatValue * fraction
            else -> 0f
        }
    }
}

@Composable
private fun BackdropPage(
    preview: MetaPreview,
    reveal: MutableFloatState,
    modifier: Modifier,
) {
    val detailsBackground by produceState(
        initialValue = MetaDetailsRepository.peek(preview.type, preview.id)?.background?.takeIf { it.isNotBlank() },
        preview.type,
        preview.id,
    ) {
        if (value != null || !preview.banner.isNullOrBlank()) return@produceState
        // A title listed without wide artwork gets it with its details.
        value = MetaDetailsRepository.uiState
            .mapNotNull { state -> state.meta?.takeIf { it.type == preview.type && it.id == preview.id } }
            .first()
            .background
            ?.takeIf { it.isNotBlank() }
    }
    val poster = (preview.rawPosterUrl ?: preview.poster)?.takeIf { it.isNotBlank() }
    val wideArtwork = rememberArtworkBackdrop(preview.banner?.takeIf { it.isNotBlank() } ?: detailsBackground)

    // The poster is cached already, as the list shows it: it stands in until something better has loaded.
    var shown by remember { mutableStateOf(wideArtwork) }
    val posterArtwork = rememberArtworkBackdrop(
        imageUrl = poster,
        enabled = shown == null,
        imageLoader = rememberPosterImageLoader(),
    )
    LaunchedEffect(wideArtwork, posterArtwork) {
        (wideArtwork ?: posterArtwork.takeIf { shown == null })?.let { shown = it }
    }

    DisposableEffect(reveal) {
        // Artwork that is still cached is there from the first frame.
        reveal.floatValue = if (shown != null) 1f else 0f
        onDispose { reveal.floatValue = 0f }
    }
    LaunchedEffect(reveal, shown != null) {
        if (shown != null && reveal.floatValue < 1f) {
            animate(
                initialValue = reveal.floatValue,
                targetValue = 1f,
                animationSpec = NuvioMotion.emphasized(),
            ) { value, _ -> reveal.floatValue = value }
        }
    }

    val artwork = shown ?: return
    // New artwork dissolves in over the old, which stays whole below it so that nothing darkens.
    var settled by remember { mutableStateOf(artwork) }
    val fade = remember(artwork) { Animatable(if (artwork === settled) 1f else 0f) }
    LaunchedEffect(artwork) {
        fade.animateTo(1f, NuvioMotion.emphasized())
        settled = artwork
    }
    Box(modifier) {
        if (settled !== artwork) BackdropImage(settled, Modifier)
        BackdropImage(artwork, Modifier.graphicsLayer { alpha = fade.value })
    }
}

@Composable
private fun BackdropImage(bitmap: ImageBitmap, modifier: Modifier) {
    Image(
        bitmap = bitmap,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.fillMaxSize(),
    )
}

package com.nuvio.app.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import coil3.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.liquidGlassBlur
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Geometry of the shelf card that was long-pressed, captured in root coordinates
 * right before the long-press callback fires. Used as the start frame of the
 * shared-element zoom in [NuvioPosterZoomActionOverlay].
 */
data class PosterZoomAnchor(
    val boundsInRoot: Rect,
    val imageUrl: String?,
    val cornerRadius: Dp,
    /**
     * Set when the pressed item is not itself the picture to show (a cell of the ratings map): the
     * shape [imageUrl] opens to.
     */
    val previewAspectRatio: Float? = null,
    /** Set when the pressed item is see-through, so it is raised on a surface of its own. */
    val translucent: Boolean = false,
) {
    internal var source: PosterLiftSource? = null
}

/**
 * Hand-off slot between the pressed card and the overlay host. The card stashes
 * its anchor synchronously inside the long-press callback; the host consumes it
 * in the same call stack, so the value can never go stale.
 */
object PosterZoomAnchorHolder {
    private var pending: PosterZoomAnchor? = null

    fun stash(anchor: PosterZoomAnchor) {
        pending = anchor
    }

    fun consume(): PosterZoomAnchor? = pending.also { pending = null }
}

enum class PosterZoomOverlayExitAnimation {
    COLLAPSE,
    DISINTEGRATE,
}

class PosterZoomOverlayAction(
    val icon: ImageVector,
    val label: String,
    val isDestructive: Boolean = false,
    /** Sets this action and those after it apart from the ones above. */
    val startsGroup: Boolean = false,
    val exitAnimation: PosterZoomOverlayExitAnimation = if (isDestructive) {
        PosterZoomOverlayExitAnimation.DISINTEGRATE
    } else {
        PosterZoomOverlayExitAnimation.COLLAPSE
    },
    val onSelected: () -> Unit,
)

private enum class PosterZoomPhase {
    Open,
    Closing,
    Disintegrating,
}

private const val PosterZoomVisibilityThreshold = 0.0005f
private val PosterZoomExpandSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 340f,
    visibilityThreshold = PosterZoomVisibilityThreshold,
)
private val PosterZoomCollapseSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 460f,
    visibilityThreshold = PosterZoomVisibilityThreshold,
)

/**
 * Long-press menu of a card: the pressed card grows where it stands, the app content behind is
 * blurred and dimmed, and the action menu opens on whichever side of the card has room for it.
 * Destructive actions burn the card away with [DisintegratingContainer] instead of shrinking it back.
 *
 * Everything is placed in the overlay's own coordinates, as the page it lies on may be shown scaled.
 * [bottomInset] is the part of the overlay below the screen's edge, which the card and menu stay out of.
 */
@Composable
fun NuvioPosterZoomActionOverlay(
    imageUrl: String?,
    title: String,
    isWatched: Boolean = false,
    blurred: Boolean = false,
    depthSurface: NuvioCardDepthSurface = NuvioCardDepthSurface.Posters,
    anchor: PosterZoomAnchor?,
    actions: List<PosterZoomOverlayAction>,
    backdrop: Backdrop,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    val tokens = MaterialTheme.nuvio
    val previewShape = RoundedCornerShape(PosterZoomFinalCornerRadius)
    val hapticFeedback = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val source = remember(anchor) { anchor?.source }
    val currentOnDismissed by rememberUpdatedState(onDismissed)

    // A context menu shows a snapshot of the moment it was invoked; don't let
    // repository updates mid-animation relabel or reorder the rows.
    val frozenActions = remember { actions }

    val zoom = remember { Animatable(0f) }
    val scrim = remember { Animatable(0f) }
    val menu = remember { MenuGrowth() }
    val shadowFade = remember { Animatable(1f) }
    var phase by remember { mutableStateOf(PosterZoomPhase.Open) }
    var destructiveAction by remember { mutableStateOf<PosterZoomOverlayAction?>(null) }
    var returnBounds by remember { mutableStateOf<Rect?>(null) }
    var lifted by remember { mutableStateOf(false) }
    var showFallback by remember { mutableStateOf(source == null) }

    var overlay by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // The pressed card, the place it returns to and the slot, all on the overlay.
    val card by remember(anchor) {
        derivedStateOf { anchor?.boundsInRoot?.let { overlay.rootToLocal(it) } }
    }
    var slotBounds by remember { mutableStateOf<Rect?>(null) }

    DisposableEffect(source) {
        onDispose { source?.land() }
    }

    LaunchedEffect(slotBounds != null, phase) {
        if (slotBounds == null || phase != PosterZoomPhase.Open) return@LaunchedEffect
        lifted = source?.lift() == true
        showFallback = !lifted
        launch { scrim.animateTo(1f, NuvioMotion.standard()) }
        launch { zoom.animateTo(1f, PosterZoomExpandSpring) }
        launch {
            delay(60)
            menu.open()
        }
    }

    fun close(afterClose: (() -> Unit)? = null) {
        if (phase != PosterZoomPhase.Open) return
        returnBounds = source?.bounds?.let { overlay.rootToLocal(it) }
        phase = PosterZoomPhase.Closing
        scope.launch {
            coroutineScope {
                launch { menu.close() }
                launch {
                    delay(80)
                    scrim.animateTo(0f, NuvioMotion.exit(NuvioMotion.StandardMillis))
                }
                launch { zoom.animateTo(0f, PosterZoomCollapseSpring) }
            }
            currentOnDismissed()
            afterClose?.invoke()
        }
    }

    fun select(action: PosterZoomOverlayAction) {
        if (phase != PosterZoomPhase.Open) return
        if (action.exitAnimation == PosterZoomOverlayExitAnimation.DISINTEGRATE) {
            phase = PosterZoomPhase.Disintegrating
            destructiveAction = action
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                launch { menu.close() }
                launch { shadowFade.animateTo(0f, NuvioMotion.exit(NuvioMotion.StandardMillis)) }
            }
        } else {
            close(afterClose = action.onSelected)
        }
    }

    PlatformBackHandler(enabled = true) {
        close()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onPlaced { coordinates -> overlay = coordinates }
            .pointerInput(Unit) {
                detectTapGestures { close() }
            },
    ) {
        val density = LocalDensity.current
        val fullWidth = card?.let { with(density) { it.width.toDp() } > maxWidth * FullWidthCard } == true
        // A row already as wide as the page can only grow into its margins.
        val sideMargin = if (fullWidth) NuvioTokens.Space.s8 else NuvioTokens.Space.s16
        val topMargin = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + NuvioTokens.Space.s12
        val bottomMargin = nuvioSafeBottomPadding(NuvioTokens.Space.s12)
        val menuWidth = min(PosterMenuWidth, maxWidth - sideMargin * 2)
        val posterSize = with(density) {
            enlargedPosterSize(
                card = card,
                previewAspectRatio = anchor?.previewAspectRatio,
                screenWidth = maxWidth,
                screenHeight = maxHeight - bottomInset,
                availableWidth = maxWidth - sideMargin * 2,
            ).let { Size(it.width.toPx(), it.height.toPx()) }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBlur(
                    backdrop = backdrop,
                    radius = 36.dp,
                    alphaProvider = { scrim.value.coerceIn(0f, 1f) },
                ),
        )
        // Without a blur the page behind would compete with the menu, so it is dimmed further.
        val scrimAlpha = if (isLiquidGlassAvailable()) 0.45f else 0.8f
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Color.Black.copy(alpha = scrimAlpha * scrim.value.coerceIn(0f, 1f)),
                ),
        )

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                // Invisible slot marking where the enlarged card comes to rest.
                Spacer(
                    modifier = Modifier.onGloballyPositioned { coordinates ->
                        slotBounds = overlay?.localBoundingBoxOf(coordinates, clipBounds = false)
                    },
                )

                Column(
                    modifier = Modifier
                        .menuGrowth(
                            growth = menu,
                            shape = PosterMenuShape,
                            surface = Modifier
                                .clip(PosterMenuShape)
                                .then(
                                    if (isLiquidGlassSupported()) {
                                        // Light liquid glass over the page itself, not the dimmed copy around it.
                                        Modifier.liquidGlassSurface(
                                            backdrop = backdrop,
                                            shape = PosterMenuShape,
                                            tint = lerp(
                                                tokens.colors.surfaceElevated,
                                                Color.White,
                                                0.16f,
                                            ).copy(alpha = 0.42f),
                                            fallback = tokens.colors.surfaceElevated,
                                            blurRadius = 24.dp,
                                            refractionHeight = 18.dp,
                                            refractionAmount = 32.dp,
                                        )
                                    } else if (isLiquidGlassAvailable()) {
                                        // The panel blurs the page itself, not the dimmed copy around it, so
                                        // it reads as lighter glass over the same picture.
                                        Modifier
                                            .liquidGlassBlur(backdrop = backdrop, radius = 36.dp)
                                            .background(tokens.colors.surfaceElevated.copy(alpha = 0.42f))
                                    } else {
                                        Modifier.background(tokens.colors.surfaceElevated)
                                    },
                                )
                                .border(
                                    width = NuvioTokens.Space.hairline,
                                    color = tokens.colors.textPrimary.copy(alpha = 0.20f),
                                    shape = PosterMenuShape,
                                ),
                        )
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = NuvioTokens.Space.s8),
                ) {
                    frozenActions.forEachIndexed { index, action ->
                        if (index > 0 && action.startsGroup) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = NuvioTokens.Space.s4)
                                    .height(NuvioTokens.Space.s8)
                                    .background(Color.Black.copy(alpha = 0.16f)),
                            )
                        }
                        PosterZoomMenuRow(
                            action = action,
                            enabled = phase == PosterZoomPhase.Open,
                            onSelected = { select(action) },
                        )
                    }
                }

                // The card itself, on its way between the shelf and the slot.
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val slot = slotBounds
                            if (slot == null || slot.width <= 0f) {
                                alpha = 0f
                                return@graphicsLayer
                            }
                            val progress = zoom.value
                            val clamped = progress.coerceIn(0f, 1f)
                            val start = returnBounds ?: posterStartBounds(card = card, slot = slot)
                            val scale = lerp(start.width / slot.width, 1f, progress)
                            scaleX = scale
                            scaleY = lerp(start.height / slot.height, 1f, progress)
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = lerp(start.left, slot.left, progress)
                            translationY = lerp(start.top, slot.top, progress)
                            alpha = when {
                                lifted -> 1f
                                !showFallback -> 0f
                                anchor == null -> clamped
                                else -> (clamped / 0.08f).coerceIn(0f, 1f)
                            }
                            val pressed = card
                            shape = RoundedCornerShape(
                                if (lifted && anchor != null && pressed != null) {
                                    anchor.cornerRadius.toPx() * slot.width / pressed.width
                                } else {
                                    posterCornerRadiusPx(anchor, clamped, scale)
                                },
                            )
                            clip = false
                            shadowElevation = NuvioTokens.Space.s24.toPx() * clamped * shadowFade.value
                        },
                ) {
                    DisintegratingContainer(
                        disintegrating = phase == PosterZoomPhase.Disintegrating,
                        onDisintegrationStarted = {
                            destructiveAction?.onSelected?.invoke()
                            destructiveAction = null
                        },
                        onDisintegrated = {
                            scope.launch {
                                scrim.animateTo(0f, NuvioMotion.exit(NuvioMotion.StandardMillis))
                                currentOnDismissed()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (!showFallback && source != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawBehind {
                                        val pressed = card
                                        if (anchor != null && anchor.translucent && pressed != null) {
                                            val radius = anchor.cornerRadius.toPx() * size.width / pressed.width
                                            drawRoundRect(
                                                color = tokens.colors.surfaceCard,
                                                cornerRadius = CornerRadius(radius),
                                                alpha = zoom.value.coerceIn(0f, 1f),
                                            )
                                        }
                                        drawLiftedPoster(source)
                                    },
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val clamped = zoom.value.coerceIn(0f, 1f)
                                        val slot = slotBounds
                                        val scale = if (slot != null && slot.width > 0f) {
                                            posterScale(card = card, slot = slot, progress = zoom.value)
                                        } else {
                                            1f
                                        }
                                        shape = RoundedCornerShape(posterCornerRadiusPx(anchor, clamped, scale))
                                        clip = true
                                    }
                                    .background(tokens.colors.surfaceCard)
                                    .nuvioCardDepth(
                                        shape = previewShape,
                                        surface = depthSurface,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (imageUrl != null) {
                                    AsyncImage(
                                        model = imageUrl,
                                        contentDescription = title,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(if (blurred) Modifier.blur(NuvioTokens.Space.s18) else Modifier),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Text(
                                        text = title,
                                        modifier = Modifier.padding(NuvioTokens.Space.s14),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = tokens.colors.textMuted,
                                        textAlign = TextAlign.Center,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                NuvioPosterWatchedOverlay(
                                    isWatched = isWatched,
                                    modifier = Modifier.graphicsLayer {
                                        val slot = slotBounds
                                        if (slot != null && slot.width > 0f) {
                                            val scale = posterScale(
                                                card = card,
                                                slot = slot,
                                                progress = zoom.value,
                                            ).coerceAtLeast(0.001f)
                                            scaleX = 1f / scale
                                            scaleY = 1f / scale
                                            transformOrigin = TransformOrigin(1f, 0f)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            },
        ) { (slotMeasurable, menuMeasurable, posterMeasurable), constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val area = Rect(
                left = sideMargin.toPx(),
                top = topMargin.toPx(),
                right = width - sideMargin.toPx(),
                bottom = height - bottomInset.toPx() - bottomMargin.toPx(),
            )
            val menuPlaceable = menuMeasurable.measure(
                Constraints(
                    minWidth = menuWidth.roundToPx(),
                    maxWidth = menuWidth.roundToPx(),
                    maxHeight = area.height.roundToInt().coerceAtLeast(0),
                ),
            )
            val placement = placePosterMenu(
                area = area,
                anchor = card,
                poster = posterSize,
                menu = Size(menuPlaceable.width.toFloat(), menuPlaceable.height.toFloat()),
                gap = NuvioTokens.Space.s12.toPx(),
            )
            menu.origin = placement.menuOrigin
            val posterConstraints = Constraints.fixed(
                placement.poster.width.roundToInt().coerceAtLeast(1),
                placement.poster.height.roundToInt().coerceAtLeast(1),
            )
            val slotPlaceable = slotMeasurable.measure(posterConstraints)
            val posterPlaceable = posterMeasurable.measure(posterConstraints)
            layout(width, height) {
                slotPlaceable.place(placement.poster.left.roundToInt(), placement.poster.top.roundToInt())
                menuPlaceable.place(placement.menu.x.roundToInt(), placement.menu.y.roundToInt())
                // Moved into place by its own layer, which follows the slot.
                posterPlaceable.place(0, 0)
            }
        }
    }
}

/** The size a pressed card grows to: large, in proportion to the screen, and never smaller than it was. */
private fun Density.enlargedPosterSize(
    card: Rect?,
    previewAspectRatio: Float?,
    screenWidth: Dp,
    screenHeight: Dp,
    availableWidth: Dp,
): DpSize {
    val pressed = card?.takeIf { it.width > 0f && it.height > 0f }
    val aspect = previewAspectRatio ?: pressed?.let { it.width / it.height } ?: 0.675f
    val widthLimit = if (aspect >= 1f) screenWidth * 0.88f else screenWidth * 0.62f
    val heightLimit = if (screenHeight > screenWidth) screenHeight * 0.48f else screenHeight * 0.72f
    var width = min(widthLimit, heightLimit * aspect)
    if (pressed != null && previewAspectRatio == null) {
        val cardWidth = pressed.width.toDp()
        // Text rows and season chips only need a nudge; blown up like a poster they look broken.
        val growth = if (pressed.height.toDp() < 72.dp) 1.25f else 2.6f
        width = if (cardWidth > screenWidth * FullWidthCard) {
            availableWidth
        } else {
            max(cardWidth, min(width, cardWidth * growth))
        }
    }
    width = min(width, availableWidth)
    return DpSize(width, width / aspect)
}

@Composable
private fun PosterZoomMenuRow(
    action: PosterZoomOverlayAction,
    enabled: Boolean,
    onSelected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val contentColor = if (action.isDestructive) tokens.colors.danger else tokens.colors.textPrimary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onSelected)
            .padding(horizontal = NuvioTokens.Space.s20, vertical = NuvioTokens.Space.s14),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = action.label,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = action.icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(NuvioTokens.Icon.md),
        )
    }
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/** [bounds], given in root coordinates, in this layout's own; as they are until it is laid out. */
private fun LayoutCoordinates?.rootToLocal(bounds: Rect): Rect {
    if (this == null || !isAttached) return bounds
    val root = findRootCoordinates()
    return Rect(
        topLeft = localPositionOf(root, bounds.topLeft),
        bottomRight = localPositionOf(root, bounds.bottomRight),
    )
}

private fun posterStartBounds(card: Rect?, slot: Rect): Rect =
    card ?: slot.scaleAboutCenter(0.85f)

private fun posterScale(card: Rect?, slot: Rect, progress: Float): Float =
    lerp(posterStartBounds(card = card, slot = slot).width / slot.width, 1f, progress)

private fun Rect.scaleAboutCenter(factor: Float): Rect {
    val newWidth = width * factor
    val newHeight = height * factor
    return Rect(
        offset = Offset(center.x - newWidth / 2f, center.y - newHeight / 2f),
        size = Size(newWidth, newHeight),
    )
}

private fun Density.posterCornerRadiusPx(
    anchor: PosterZoomAnchor?,
    clampedProgress: Float,
    scale: Float,
): Float {
    val finalRadius = PosterZoomFinalCornerRadius.toPx()
    val startRadius = anchor?.cornerRadius?.toPx() ?: finalRadius
    val apparent = lerp(startRadius, finalRadius, clampedProgress)
    return if (scale > 0f) apparent / scale else apparent
}

private val PosterZoomFinalCornerRadius = NuvioTokens.Space.s18
private val PosterMenuWidth = 280.dp
private const val FullWidthCard = 0.8f
private val PosterMenuShape = RoundedCornerShape(28.dp)

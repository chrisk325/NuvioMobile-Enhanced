package com.nuvio.app.core.ui

import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.min
import com.nuvio.app.core.ui.glass.CapturedLiquidGlassBar
import com.nuvio.app.core.ui.glass.LiquidBarShape
import com.nuvio.app.core.ui.glass.LiquidGlassStyle
import com.nuvio.app.core.ui.glass.SolidGlassBar
import com.nuvio.app.core.ui.glass.isLiquidGlassSupported
import com.nuvio.app.core.ui.glass.isLiquidRefractionSupported
import com.nuvio.app.core.ui.glass.LiquidGlassEffectDefaults
import com.nuvio.app.core.ui.glass.LiquidGlassEffectSettings
import com.nuvio.app.core.ui.glass.effectiveLiquidGlassCornerRadiusPercent
import com.nuvio.app.core.ui.glass.LiquidGlassIconRefractionSurface
import com.nuvio.app.core.ui.glass.KeyedLiquidGlassRadius
import com.nuvio.app.core.ui.glass.LiquidGlassFrostedBar
import com.nuvio.app.core.ui.glass.LiquidGlassSelectionSurface
import com.nuvio.app.core.ui.glass.shouldCaptureFloatingBar
import com.nuvio.app.core.ui.glass.shouldCaptureTabIcons
import com.nuvio.app.core.ui.jelly.JellyDetachedGap
import com.nuvio.app.core.ui.jelly.JellyMotion
import com.nuvio.app.core.ui.jelly.JellySelectionSource
import com.nuvio.app.core.ui.jelly.JellyTabRow
import com.nuvio.app.core.ui.jelly.JellyTabTargets
import com.nuvio.app.core.ui.jelly.JellyTrack
import com.nuvio.app.core.ui.jelly.drawJellyGlow
import com.nuvio.app.core.ui.jelly.drawJellyPill
import com.nuvio.app.core.ui.jelly.jellyDetachedCrossing
import com.nuvio.app.core.ui.jelly.jellyPillPath
import com.nuvio.app.isIos
import kotlin.math.abs
import kotlin.math.max
import org.jetbrains.compose.resources.DrawableResource

/**
 * @property detached gives the destination a glass circle of its own beside the pill. Only the
 * last item can be detached; it shows its icon alone.
 */
internal class FloatingNavigationItem(
    val label: String,
    val selected: Boolean,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
    val drawable: DrawableResource? = null,
    val detached: Boolean = false,
)

/**
 * Whether the pill's accent glow can be switched off. Where it cannot, the glow stays on
 * (see [FloatingNavigationBar]).
 */
internal val LocalNuvioTabletNavLayout = staticCompositionLocalOf { false }

internal expect val floatingNavigationGlowSupported: Boolean

@Composable
internal fun floatingNavigationBarPadding(): PaddingValues = PaddingValues(
    bottom = nuvioBottomNavigationBarInsets().asPaddingValues().calculateBottomPadding() +
        nuvioBottomNavigationExtraVerticalPadding + 8.dp,
)

/**
 * Shared by Android and iOS (the iPad pill and iPhone before iOS 26): the jelly pill with
 * drag-to-select, spring motion and haze glass. Only the glass backdrop is per platform.
 *
 * @param foldsWhenCollapsed what a collapsed [scrollState] does to a bar with a detached item.
 * Folding closes the pill into a circle around its current tab at one end of the bar and leaves the
 * detached circle at the other; otherwise the bar only drops its labels.
 */
@Composable
internal fun FloatingNavigationBar(
    items: List<FloatingNavigationItem>,
    modifier: Modifier = Modifier,
    scrollState: NuvioNavBarScrollState? = null,
    backdrop: Backdrop? = null,
    glassStyle: LiquidGlassStyle = LiquidGlassStyle.Default,
    contentPadding: PaddingValues = floatingNavigationBarPadding(),
    compactSize: Boolean = false,
    glowEnabled: Boolean = true,
    liquidGlassBarEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.floatingBar,
    liquidGlassSelectionEffects: LiquidGlassEffectSettings = LiquidGlassEffectDefaults.selectionLens,
    inlineLabels: Boolean = false,
    defaultIconColorOverride: Color? = null,
    foldsWhenCollapsed: Boolean = false,
    scrollBounceTrigger: Int = 0,
    scrollBounceDirection: Float = 0f,
) {
    if (items.isEmpty()) return
    val showGlow = !floatingNavigationGlowSupported || glowEnabled
    val glowStrength by animateFloatAsState(
        targetValue = if (showGlow) 1f else 0f,
        animationSpec = NuvioMotion.emphasized(),
        label = "nav_glow_strength",
    )
    val tokens = MaterialTheme.nuvio
    val accentColor = tokens.colors.accent
    val selectionHighlightBase = tokens.colors.surface.copy(alpha = NuvioTokens.Opacity.medium)
    val selectionHighlightFill = accentColor.copy(alpha = accentColor.alpha * 0.2f)
    val selectionHighlightRim = remember(accentColor) {
        Brush.verticalGradient(
            listOf(
                accentColor.copy(alpha = accentColor.alpha * 0.6f),
                accentColor.copy(alpha = accentColor.alpha * 0.15f),
            ),
        )
    }
    val labelFractionState = animateFloatAsState(
        targetValue = scrollState?.labelVisibility ?: 1f,
        animationSpec = LabelCollapseSpring,
        label = "jelly_labels",
    )
    val detached = items.size > 1 && items.last().detached
    val folds = foldsWhenCollapsed && detached
    val folded = folds && scrollState != null && scrollState.labelVisibility == 0f
    // Springs carry their speed into the next target, so a scroll that changes direction halfway
    // turns the pill around instead of restarting it.
    val openState = animateFloatAsState(
        targetValue = if (folded) 0f else 1f,
        animationSpec = PillFoldSpring,
        label = "pill_fold",
    )
    // Read only from layout/draw lambdas: the label collapse runs while the user scrolls, and
    // reading it here would recompose the entire glass bar and every tab row each frame.
    val labelFraction: () -> Float = remember(labelFractionState) { { labelFractionState.value } }
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val selectedIndex = items.indexOfFirst { it.selected }
    // The tab the pill folds around. It stays the last one that was selected in the pill while the
    // detached item or a destination outside the bar is.
    val foldedTab = remember(items.size) { mutableIntStateOf(0) }
    if (selectedIndex >= 0 && !items[selectedIndex].detached) foldedTab.intValue = selectedIndex
    val foldedTabState = animateFloatAsState(
        targetValue = foldedTab.intValue.toFloat(),
        animationSpec = PillFoldSpring,
        label = "folded_tab",
    )
    val visualSelectedIndex = visualNavIndex(selectedIndex, items.size, isRtl)
    val motion = remember(items.size, isRtl, detached) {
        JellyMotion(
            initialIndex = visualSelectedIndex,
            count = items.size,
            detached = detached,
            mirrored = isRtl,
            open = { openState.value },
            foldedTab = { foldedTabState.value },
        )
    }
    val lastScrollBounceTrigger = remember(motion) { mutableIntStateOf(scrollBounceTrigger) }
    LaunchedEffect(motion, scrollBounceTrigger) {
        if (scrollBounceTrigger == lastScrollBounceTrigger.intValue) return@LaunchedEffect
        lastScrollBounceTrigger.intValue = scrollBounceTrigger
        motion.bounce(scrollBounceDirection)
    }
    val glassMode = resolveNavigationGlass(
        style = glassStyle,
        hasBackdrop = backdrop != null,
        hasSelection = motion.selectionVisible,
        glassSupported = isLiquidGlassSupported(),
        refractionSupported = isLiquidRefractionSupported(),
    )
    val floatingBarEffects = liquidGlassBarEffects.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    ).forNavigationMaterial(glassStyle, glassMode.barRefraction)
    val selectionLensEffects = liquidGlassSelectionEffects.sanitized(
        LiquidGlassEffectDefaults.selectionLens,
        LiquidGlassEffectDefaults.selectionLensLimits,
    )
    val liquidGlassBarBackdrop = if (glassMode.selectionLens && selectionLensEffects.shouldCaptureFloatingBar()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    val liquidGlassIconsBackdrop = if (glassMode.selectionLens && selectionLensEffects.shouldCaptureTabIcons()) {
        rememberLayerBackdrop()
    } else {
        null
    }
    val floatingBarCornerRadiusPercent = if (glassMode.bar) {
        effectiveLiquidGlassCornerRadiusPercent(floatingBarEffects.cornerRadiusPercent)
    } else {
        50
    }
    val selectionLensCornerRadiusPercent = if (glassMode.selectionLens) {
        effectiveLiquidGlassCornerRadiusPercent(selectionLensEffects.cornerRadiusPercent)
    } else {
        50
    }
    val floatingBarShape = remember(floatingBarCornerRadiusPercent) {
        RoundedCornerShape(floatingBarCornerRadiusPercent)
    }
    // Null when the bar is a single pill. Read from layer and draw lambdas only.
    val liquidBarShape = remember(motion, floatingBarCornerRadiusPercent) {
        derivedStateOf {
            if (!detached) {
                null
            } else {
                val open = openState.value
                LiquidBarShape(
                    open = open,
                    bridge = if (motion.selectionVisible) {
                        jellyDetachedCrossing(motion.frame.position, items.size, isRtl) * open.coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    cornerRadiusPercent = floatingBarCornerRadiusPercent,
                    mirrored = isRtl,
                )
            }
        }
    }
    val selectionLensShape = remember(selectionLensCornerRadiusPercent) {
        RoundedCornerShape(selectionLensCornerRadiusPercent)
    }
    // The primary lens always samples the screen. Only the optional floating-bar source is
    // composited into this pass; tab icons use a separate refraction-only overlay below so the
    // selected-lens blur cannot smear glyphs when icon refraction is enabled.
    val liquidGlassSelectionBackdrop = if (glassMode.selectionLens) {
        val screenBackdrop = backdrop!!
        if (liquidGlassBarBackdrop != null) {
            rememberCombinedBackdrop(screenBackdrop, liquidGlassBarBackdrop)
        } else {
            screenBackdrop
        }
    } else {
        null
    }
    val selectionPillCornerRadiusPercent = selectionLensCornerRadiusPercent.toFloat()
    val currentItems by rememberUpdatedState(items)
    val currentIsRtl by rememberUpdatedState(isRtl)
    val currentFolded by rememberUpdatedState(folded)
    val density = LocalDensity.current
    val expandedTrackHeight = 48.dp + when {
        inlineLabels -> 4.dp
        compactSize -> 8.dp
        else -> 16.dp
    }
    val trackHeight: () -> Dp = { lerp(48.dp, expandedTrackHeight, labelFraction()) }

    SideEffect {
        if (visualSelectedIndex >= 0 && JellySelectionSource.lastDragCommit == visualSelectedIndex) {
            motion.snap(visualSelectedIndex)
        }
    }
    LaunchedEffect(visualSelectedIndex, items.size) {
        if (JellySelectionSource.lastDragCommit == visualSelectedIndex) {
            motion.snap(visualSelectedIndex)
        } else {
            motion.select(visualSelectedIndex)
        }
    }
    LaunchedEffect(motion.running) {
        if (!motion.running) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (motion.running) {
            withFrameNanos { now ->
                motion.advance((now - previous) / 1_000_000_000.0)
                previous = now
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Inline (tablet) pill: expanded fits icon + label per tab, compact shrinks to icon-only
        // slots instead of keeping most of the expanded width. A folded bar has only its two
        // circles left, which move out to the corners.
        val expandedWidth = min(maxWidth - 56.dp, if (inlineLabels) 640.dp else 400.dp).coerceAtLeast(0.dp)
        val compactWidth = min(maxWidth - 116.dp, if (inlineLabels) 64.dp * items.size + 8.dp else 400.dp)
        val collapsedWidth = (if (folds) maxWidth - 40.dp else compactWidth).coerceAtLeast(0.dp)
        val trackWidth: () -> Dp = { lerp(collapsedWidth, expandedWidth, labelFraction()) }
        // The tab contents keep the size they have in the open bar, whatever their slot is doing.
        val tabContentWidth = JellyTrack(
            width = expandedWidth.value,
            height = expandedTrackHeight.value,
            count = items.size,
            detached = detached,
        ).slotWidth(0f).dp
        val selectionTrack: Density.() -> JellyTrack = {
            motion.track(trackWidth().toPx(), trackHeight().toPx(), this.density)
        }
        val moveToSelection: GraphicsLayerScope.() -> Unit = {
            // Apply the moving lens transform inside drawBackdrop so Kyant's backdrop sampler can
            // invert it for source mapping. The parent layer already applies panelOffset.
            val frame = motion.frame
            val track = selectionTrack()
            translationX = liquidGlassSelectionTranslationX(
                track = track,
                position = frame.position,
                lensWidth = size.width,
                trackWidth = trackWidth().toPx(),
                isRtl = isRtl,
            )
            translationY = track.inset
            // A closed pill has no inverse to sample through.
            val visibility = track.visibility(frame.position)
            scaleX = (frame.pillScaleX * visibility).coerceAtLeast(0.01f)
            scaleY = (frame.pillScaleY * visibility).coerceAtLeast(0.01f)
            alpha = if (visibility > 0.01f) 1f else 0f
        }
        val selectionBounds = Modifier
            .deferredWidth { with(density) { selectionTrack().slotWidth(motion.frame.position).toDp() } }
            .deferredHeight { trackHeight() - 8.dp }
        Box(
            modifier = Modifier
                .deferredWidth(trackWidth)
                .deferredHeight(trackHeight)
                .onSizeChanged {
                    motion.resize(it.width / density.density, it.height / density.density, items.size)
                },
            contentAlignment = Alignment.TopStart,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val frame = motion.frame
                        scaleX = frame.trackScale
                        scaleY = frame.trackScale
                    },
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val frame = motion.frame
                            transformOrigin = TransformOrigin(
                                if (size.width > 0) frame.originX * density.density / size.width else 0.5f,
                                0.5f,
                            )
                            scaleX = frame.trackScaleX
                            translationY = frame.trackOffsetY * density.density
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { translationX = motion.frame.panelOffset * density.density },
                    ) {
                        Box(Modifier.matchParentSize()) {
                            KeyedLiquidGlassRadius(
                                cornerRadiusPercent = floatingBarCornerRadiusPercent.toFloat(),
                            ) {
                                // In a layer of its own, as everything around it is drawn anew on each frame of the
                                // selection's motion, which would have the shadow and highlight blurred again.
                                Box(Modifier.matchParentSize().then(if (isIos) Modifier else Modifier.graphicsLayer())) {
                                    if (glassMode.bar && liquidGlassBarBackdrop != null && !isIos) {
                                        CapturedLiquidGlassBar(
                                            backdrop = backdrop!!,
                                            capture = liquidGlassBarBackdrop,
                                            glowStrength = glowStrength,
                                            settings = floatingBarEffects,
                                            style = glassStyle,
                                            liquidShape = { liquidBarShape.value },
                                        )
                                    } else if (glassMode.bar) {
                                        LiquidGlassFrostedBar(
                                            backdrop = backdrop!!,
                                            modifier = Modifier.matchParentSize(),
                                            glowStrength = glowStrength,
                                            settings = floatingBarEffects,
                                            style = glassStyle,
                                            liquidShape = { liquidBarShape.value },
                                        )
                                        if (liquidGlassBarBackdrop != null) {
                                            // Capture the frosted glass surface without its own lens effect.
                                            // The selected lens then refracts this source once, rather than
                                            // sampling an already-refracted copy of the visible bar.
                                            Box(
                                                Modifier.matchParentSize()
                                                    .graphicsLayer { alpha = 0f }
                                                    .layerBackdrop(liquidGlassBarBackdrop),
                                            ) {
                                                LiquidGlassFrostedBar(
                                                    backdrop = backdrop!!,
                                                    modifier = Modifier.matchParentSize(),
                                                    glowStrength = glowStrength,
                                                    settings = floatingBarEffects,
                                                    style = glassStyle.copy(shadow = false),
                                                    includeRefraction = false,
                                                    liquidShape = { liquidBarShape.value },
                                                )
                                            }
                                        }
                                    } else {
                                        SolidGlassBar(
                                            modifier = Modifier.matchParentSize(),
                                            edgeHighlight = glassStyle.edgeHighlight,
                                            liquidShape = { liquidBarShape.value },
                                        )
                                    }
                                }
                                Box(
                                    Modifier.matchParentSize().drawBehind {
                                        if (motion.frame.glowOpacity <= 0f) return@drawBehind
                                        val outline = (liquidBarShape.value ?: floatingBarShape)
                                            .createOutline(size, layoutDirection, this)
                                        clipPath(Path().apply { addOutline(outline) }) {
                                            drawJellyGlow(motion.frame, accentColor.copy(alpha = accentColor.alpha * glowStrength))
                                        }
                                    },
                                )
                            }
                            Box(
                                Modifier.matchParentSize().drawWithContent {
                                    if (motion.selectionVisible) {
                                        clipPath(
                                            jellyPillPath(motion, selectionPillCornerRadiusPercent),
                                            ClipOp.Difference,
                                        ) {
                                            this@drawWithContent.drawContent()
                                        }
                                    } else {
                                        drawContent()
                                    }
                                },
                            ) {
                                JellyTabRow(items, labelFraction, motion, tabContentWidth, active = false, compactSize = compactSize, modifier = Modifier.matchParentSize(), inlineLabels = inlineLabels, inactiveColorOverride = defaultIconColorOverride)
                            }
                            if (liquidGlassIconsBackdrop != null) {
                                // Capture the active tab row only when explicitly requested.
                                // It is a lens source, not a second visible set of icons.
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .clearAndSetSemantics {}
                                        .graphicsLayer { alpha = 0f }
                                        .layerBackdrop(liquidGlassIconsBackdrop),
                                ) {
                                    Box(Modifier.matchParentSize()) {
                                        // Match the visible row: inactive tabs must not remain
                                        // underneath the active icon source inside the selected pill.
                                        Box(
                                            Modifier.matchParentSize().drawWithContent {
                                                if (motion.selectionVisible) {
                                                    clipPath(
                                                        jellyPillPath(motion, selectionPillCornerRadiusPercent),
                                                        ClipOp.Difference,
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                } else {
                                                    drawContent()
                                                }
                                            },
                                        ) {
                                            JellyTabRow(
                                                items,
                                                labelFraction,
                                                motion,
                                                tabContentWidth,
                                                active = false,
                                                compactSize = compactSize,
                                                modifier = Modifier.matchParentSize(),
                                                inlineLabels = inlineLabels,
                                                inactiveColorOverride = defaultIconColorOverride,
                                            )
                                        }
                                        Box(
                                            Modifier.matchParentSize().drawWithContent {
                                                if (motion.selectionVisible) {
                                                    clipPath(
                                                        jellyPillPath(motion, selectionPillCornerRadiusPercent),
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                } else {
                                                    drawContent()
                                                }
                                            },
                                        ) {
                                            JellyTabRow(
                                                items,
                                                labelFraction,
                                                motion,
                                                tabContentWidth,
                                                active = true,
                                                compactSize = compactSize,
                                                modifier = Modifier.matchParentSize(),
                                                inlineLabels = inlineLabels,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (motion.selectionVisible) {
                            if (liquidGlassSelectionBackdrop != null) {
                                KeyedLiquidGlassRadius(
                                    cornerRadiusPercent = selectionLensCornerRadiusPercent.toFloat(),
                                ) {
                                    Box(selectionBounds) {
                                        LiquidGlassSelectionSurface(
                                            backdrop = liquidGlassSelectionBackdrop,
                                            pressProgress = { ((motion.frame.contentScale - 1f) / 0.2f).coerceIn(0f, 1f) },
                                            shape = { selectionLensShape },
                                            modifier = Modifier.matchParentSize(),
                                            settings = selectionLensEffects,
                                            layerBlock = moveToSelection,
                                        )
                                    }
                                }
                                Box(
                                    Modifier
                                        .matchParentSize()
                                        .clearAndSetSemantics {}
                                        .drawBehind {
                                            val frame = motion.frame
                                            val emphasis = 1f - 0.5f * ((frame.contentScale - 1f) / 0.2f).coerceIn(0f, 1f)
                                            val pill = jellyPillPath(motion, selectionPillCornerRadiusPercent)
                                            drawPath(pill, selectionHighlightBase, alpha = emphasis)
                                            drawPath(pill, selectionHighlightFill, alpha = emphasis)
                                            drawPath(
                                                path = pill,
                                                brush = selectionHighlightRim,
                                                style = Stroke(1.dp.toPx()),
                                                alpha = emphasis,
                                            )
                                        },
                                )
                            }

                            // Keep icon refraction separate from the main screen/bar lens: the
                            // configured lens blur must not blur this icon-only source a second time.
                            if (liquidGlassIconsBackdrop != null && motion.tabIconRefractionActive) {
                                Box(selectionBounds) {
                                    LiquidGlassIconRefractionSurface(
                                        backdrop = liquidGlassIconsBackdrop,
                                        shape = { selectionLensShape },
                                        modifier = Modifier.matchParentSize(),
                                        settings = selectionLensEffects,
                                        layerBlock = moveToSelection,
                                    )
                                }
                            }
                            // Keep the selected row crisp at rest and during vertical scrolling.
                            // Hide this duplicate only while a horizontal lens drag is refracting
                            // the captured icon source.
                            if (liquidGlassIconsBackdrop == null || !motion.tabIconRefractionActive) {
                                Box(
                                    Modifier.matchParentSize()
                                        .clearAndSetSemantics {}
                                        .then(
                                            if (liquidGlassSelectionBackdrop != null) {
                                                Modifier.drawWithContent {
                                                    clipPath(
                                                        jellyPillPath(motion, selectionPillCornerRadiusPercent),
                                                    ) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                }
                                            } else {
                                                Modifier.drawWithContent {
                                                    drawJellyPill(
                                                        motion,
                                                        SolidSelectionPillFill,
                                                        accentColor.copy(alpha = accentColor.alpha * glowStrength),
                                                    ) { this@drawWithContent.drawContent() }
                                                    drawPath(
                                                        path = jellyPillPath(motion),
                                                        color = SolidSelectionPillEdge,
                                                        style = Stroke(1.dp.toPx()),
                                                    )
                                                }
                                            },
                                        ),
                                ) {
                                    JellyTabRow(items, labelFraction, motion, tabContentWidth, active = true, compactSize = compactSize, modifier = Modifier.matchParentSize(), inlineLabels = inlineLabels)
                                }
                            }
                        }
                    }
                }
            }
            // Touches go to the glass only: between the circles of a folded bar they belong to the
            // content below. A clipped layer is what keeps them out of the hit test, and it holds
            // nothing that is drawn.
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        shape = liquidBarShape.value?.let(::BarTouchShape) ?: RectangleShape
                    }
                    .pointerInput(motion, density, items.size, isRtl) {
                        detectJellyTabGestures(
                            motion = motion,
                            density = density.density,
                            currentItems = { currentItems },
                            isRtl = { currentIsRtl },
                            isFolded = { currentFolded },
                        )
                    },
            ) {
                JellyTabTargets(
                    items = items,
                    motion = motion,
                    modifier = Modifier.matchParentSize(),
                    foldedTab = if (folded) foldedTab.intValue else null,
                    onUnfold = { scrollState?.expand() },
                )
            }
        }
    }
}

/** A piece of the bar's glass on its own, for controls that float next to it. */
@Composable
internal fun FloatingNavigationGlass(
    backdrop: Backdrop?,
    glassStyle: LiquidGlassStyle,
    effects: LiquidGlassEffectSettings,
    modifier: Modifier,
) {
    val mode = resolveNavigationGlass(
        style = glassStyle,
        hasBackdrop = backdrop != null,
        hasSelection = false,
        glassSupported = isLiquidGlassSupported(),
        refractionSupported = isLiquidRefractionSupported(),
    )
    if (backdrop == null || !mode.bar) {
        SolidGlassBar(modifier, glassStyle.edgeHighlight)
        return
    }
    val settings = effects.sanitized(
        LiquidGlassEffectDefaults.floatingBar,
        LiquidGlassEffectDefaults.floatingBarLimits,
    ).forNavigationMaterial(glassStyle, mode.barRefraction)
    LiquidGlassFrostedBar(
        backdrop = backdrop,
        modifier = modifier,
        glowStrength = 1f,
        settings = settings.copy(refractionHeightDp = settings.refractionHeightDp.coerceAtMost(12f)),
        style = glassStyle,
    )
}

internal data class NavigationGlassMode(
    val bar: Boolean,
    val barRefraction: Boolean,
    val selectionLens: Boolean,
)

/**
 * The material is the only nav bar switch: SOLID (or the app-wide glass toggle being off, or no
 * RenderEffect) draws the solid pill. Lens refraction needs RuntimeShader (Android 13+); below
 * that the bar keeps its blur and the selected tab falls back to the solid jelly pill.
 */
internal fun resolveNavigationGlass(
    style: LiquidGlassStyle,
    hasBackdrop: Boolean,
    hasSelection: Boolean,
    glassSupported: Boolean,
    refractionSupported: Boolean,
): NavigationGlassMode {
    val bar = hasBackdrop && style.usesBackdrop && glassSupported
    return NavigationGlassMode(
        bar = bar,
        barRefraction = bar && style.usesLens && refractionSupported,
        selectionLens = bar && refractionSupported && style.selectionLens && hasSelection,
    )
}

internal fun LiquidGlassEffectSettings.forNavigationMaterial(
    style: LiquidGlassStyle,
    refraction: Boolean,
): LiquidGlassEffectSettings = copy(
    blurRadiusDp = if (style.usesBlur) blurRadiusDp else 0f,
    refractionHeightDp = if (refraction) refractionHeightDp else 0f,
    refractionAmountDp = if (refraction) refractionAmountDp else 0f,
)

internal fun visualNavIndex(logicalIndex: Int, count: Int, isRtl: Boolean): Int =
    if (logicalIndex in 0 until count && isRtl) count - 1 - logicalIndex else logicalIndex

internal fun logicalNavIndex(visualIndex: Int, count: Int, isRtl: Boolean): Int =
    if (visualIndex in 0 until count && isRtl) count - 1 - visualIndex else visualIndex

/**
 * Offset that centres the selection lens on [position]. A Box aligns the lens to its logical
 * start, which is the track's left edge in LTR and its right edge in RTL.
 */
internal fun liquidGlassSelectionTranslationX(
    track: JellyTrack,
    position: Float,
    lensWidth: Float,
    trackWidth: Float,
    isRtl: Boolean,
): Float {
    val left = track.center(position) - lensWidth / 2f
    return if (isRtl) left + lensWidth - trackWidth else left
}

internal suspend fun PointerInputScope.detectJellyTabGestures(
    motion: JellyMotion,
    density: Float,
    currentItems: () -> List<FloatingNavigationItem>,
    isRtl: () -> Boolean,
    isFolded: () -> Boolean = { false },
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // Two circles have nothing to drag across: their own targets handle the tap.
        if (isFolded()) return@awaitEachGesture
        motion.begin(down.position.x / density, down.position.y / density)
        var claimed = false
        var finished = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.count { it.pressed } > 1) break
                val delta = change.position - down.position
                if (max(abs(delta.x), abs(delta.y)) > viewConfiguration.touchSlop) claimed = true
                if (claimed) change.consume()
                awaitPointerEvent(PointerEventPass.Main)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                if (change.isConsumed && !claimed) break
                motion.drag(delta.x / density, delta.y / density)
                if (!change.pressed) {
                    val visualIndex = motion.finish()
                    val items = currentItems()
                    val logicalIndex = logicalNavIndex(visualIndex, items.size, isRtl())
                    finished = true
                    items.getOrNull(logicalIndex)?.onClick?.invoke()
                    change.consume()
                    break
                }
            }
        } finally {
            if (!finished) {
                val items = currentItems()
                val selectedIndex = items.indexOfFirst { it.selected }
                motion.cancel(visualNavIndex(selectedIndex, items.size, isRtl()))
            }
        }
    }
}

private val SolidSelectionPillFill = Color.Black.copy(alpha = 0.34f)
private val SolidSelectionPillEdge = Color.White.copy(alpha = 0.28f)

/** The bounds of the pill and of the circle. The gap between them counts too while it is narrow. */
private class BarTouchShape(private val bar: LiquidBarShape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val silhouette = bar.silhouette(size, density)
        val circleStart = size.width - size.height
        val narrowGap = (JellyDetachedGap + 4f) * density.density
        if (circleStart - silhouette.bodyEnd <= narrowGap) return Outline.Rectangle(size.toRect())
        val pill = Rect(0f, 0f, silhouette.bodyEnd, size.height)
        val circle = Rect(circleStart, 0f, size.width, size.height)
        return Outline.Generic(
            Path().apply {
                for (rect in listOf(pill, circle)) {
                    addRect(
                        if (bar.mirrored) {
                            Rect(size.width - rect.right, rect.top, size.width - rect.left, rect.bottom)
                        } else {
                            rect
                        },
                    )
                }
            },
        )
    }
}

/** The labels and the bar's size settle without a bounce, and slightly ahead of the glass. */
private val LabelCollapseSpring = spring(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 380f,
    visibilityThreshold = 0.001f,
)

/** Slow enough to follow the pill closing over its tabs, and close to no bounce at either end. */
private val PillFoldSpring = spring(
    dampingRatio = 0.9f,
    stiffness = 260f,
    visibilityThreshold = 0.0005f,
)

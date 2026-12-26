package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioReorderableItem
import com.nuvio.app.core.ui.NuvioReorderableLazyColumn
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.glass.liquidGlassBlur
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.details.MetaScreenSectionKey
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_done
import nuvio.composeapp.generated.resources.action_reorder
import nuvio.composeapp.generated.resources.details_reorder_hint
import nuvio.composeapp.generated.resources.details_reorder_title
import org.jetbrains.compose.resources.stringResource

private val ArrangeRowShape = RoundedCornerShape(24.dp)

/** Arranging the page: its blocks as panes of glass to drag into order, over the blurred page. */
@Composable
internal fun DetailArrangeOverlay(
    blocks: List<DetailPageBlock>,
    backdrop: Backdrop,
    /** Called with the blocks as they are now, each time one is dropped in another place. */
    onArranged: (List<DetailPageBlock>) -> Unit,
    /** Called when a section is switched on or off. */
    onSectionEnabled: (MetaScreenSectionKey, Boolean) -> Unit,
    onDismissed: () -> Unit,
    /** The page's, null for the app's own. */
    accent: Color? = null,
    modifier: Modifier = Modifier,
    /** The part of the overlay below the screen's edge. */
    bottomInset: Dp = 0.dp,
) {
    val order = remember { mutableStateListOf<DetailPageBlock>().apply { addAll(blocks) } }
    val enabledSections = remember {
        mutableStateMapOf<MetaScreenSectionKey, Boolean>().apply {
            blocks.forEach { block -> block.sections.forEach { put(it.key, it.enabled) } }
        }
    }
    var reported by remember { mutableStateOf(blocks) }
    val reveal = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var closing by remember { mutableStateOf(false) }

    fun report() {
        val arranged = order.toList()
        if (arranged != reported) {
            reported = arranged
            onArranged(arranged)
        }
    }

    fun move(from: Int, to: Int): Boolean {
        if (from !in order.indices || to !in order.indices || from == to) return false
        order.add(to, order.removeAt(from))
        return true
    }

    fun close() {
        if (closing) return
        closing = true
        report()
        scope.launch {
            reveal.animateTo(0f, NuvioMotion.exit(NuvioMotion.StandardMillis))
            onDismissed()
        }
    }

    LaunchedEffect(Unit) { reveal.animateTo(1f, NuvioMotion.standard()) }
    PlatformBackHandler(enabled = true) { close() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { close() } },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassBlur(backdrop = backdrop, radius = 32.dp, alphaProvider = { reveal.value }),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = reveal.value }
                .background(Color.Black.copy(alpha = 0.34f)),
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .graphicsLayer {
                    alpha = reveal.value
                    val scale = 0.96f + 0.04f * reveal.value
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 24.dp,
                        end = 20.dp,
                        top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 18.dp,
                        bottom = 14.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(Res.string.details_reorder_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = stringResource(Res.string.details_reorder_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .arrangeGlass(backdrop, CircleShape, lifted = 1f)
                        .clickable(role = Role.Button) { close() }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.action_done),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }

            val listState = rememberLazyListState()
            NuvioReorderableLazyColumn(
                state = listState,
                onReorder = { from, to ->
                    move(
                        from = order.indexOfFirst { it.itemKey == from },
                        to = order.indexOfFirst { it.itemKey == to },
                    )
                },
                itemSpacing = 10.dp,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 6.dp,
                    bottom = nuvioSafeBottomPadding(24.dp),
                ),
            ) {
                itemsIndexed(order, key = { _, block -> block.itemKey }) { index, block ->
                    NuvioReorderableItem(key = block.itemKey) { dragScope, isDragging ->
                        val lifted by animateFloatAsState(
                            targetValue = if (isDragging) 1f else 0f,
                            animationSpec = NuvioMotion.quick(),
                            label = "detail_arrange_lift",
                        )
                        val moveLabel = stringResource(Res.string.action_reorder)
                        val drag = dragScope?.let { itemScope ->
                            with(itemScope) {
                                Modifier.draggableHandle(
                                    onDragStarted = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragStopped = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        report()
                                    },
                                )
                            }
                        } ?: Modifier
                        val holdDrag = dragScope?.let { itemScope ->
                            with(itemScope) {
                                Modifier.longPressDraggableHandle(
                                    onDragStarted = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragStopped = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        report()
                                    },
                                )
                            }
                        } ?: Modifier
                        Row(
                            modifier = Modifier
                                .graphicsLayer {
                                    val scale = 1f + 0.03f * lifted
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .clip(ArrangeRowShape)
                                .arrangeGlass(backdrop, ArrangeRowShape, lifted)
                                // A tap on a row isn't one outside of them, which would close this.
                                .pointerInput(Unit) { detectTapGestures { } }
                                .then(holdDrag)
                                .semantics {
                                    // Dragging is out of reach for a screen reader.
                                    customActions = listOfNotNull(
                                        CustomAccessibilityAction("$moveLabel ↑") {
                                            move(index, index - 1).also { if (it) report() }
                                        }.takeIf { index > 0 },
                                        CustomAccessibilityAction("$moveLabel ↓") {
                                            move(index, index + 1).also { if (it) report() }
                                        }.takeIf { index < order.lastIndex },
                                    )
                                }
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.6f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.widthIn(min = 20.dp),
                            )
                            // Sections that share a panel as tabs move together, but each has its own switch.
                            Column(modifier = Modifier.weight(1f)) {
                                block.sections.forEach { section ->
                                    val shown = enabledSections[section.key] ?: section.enabled
                                    ArrangeSectionSwitch(
                                        title = section.title,
                                        shown = shown,
                                        accent = accent ?: MaterialTheme.nuvio.colors.accent,
                                        onShownChange = { enabled ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            enabledSections[section.key] = enabled
                                            onSectionEnabled(section.key, enabled)
                                        },
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier.size(48.dp).then(drag),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = moveLabel,
                                    tint = Color.White.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A section's name with the switch that shows it on the page or leaves it out. */
@Composable
private fun ArrangeSectionSwitch(
    title: String,
    shown: Boolean,
    accent: Color,
    onShownChange: (Boolean) -> Unit,
) {
    val thumb = if (accent.luminance() > 0.32f) Color(0xFF111111) else Color.White
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = NuvioMotion.quick(),
        label = "detail_arrange_switch",
    )
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.55f + 0.45f * progress),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(width = 56.dp, height = 48.dp)
                .toggleable(
                    value = shown,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Switch,
                    onValueChange = onShownChange,
                )
                .semantics { contentDescription = title },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 50.dp, height = 30.dp)
                    .clip(CircleShape)
                    .background(lerp(Color.White.copy(alpha = 0.20f), accent, progress))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
                    .padding(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .offset { IntOffset((20.dp.toPx() * progress).roundToInt(), 0) }
                        .background(lerp(Color.White, thumb, progress), CircleShape),
                )
            }
        }
    }
}

private fun Modifier.arrangeGlass(
    backdrop: Backdrop,
    shape: androidx.compose.foundation.shape.CornerBasedShape,
    lifted: Float,
): Modifier = this
    .liquidGlassSurface(
        backdrop = backdrop,
        shape = shape,
        tint = lerp(DetailGlassTint, Color.White.copy(alpha = 0.24f), lifted),
        fallback = Color.White.copy(alpha = 0.18f + 0.12f * lifted),
        blurRadius = DetailGlassBlur,
        refractionHeight = 14.dp,
        refractionAmount = 26.dp,
        effects = detailGlassEffects(),
    )
    .background(DetailGlassSheen)
    .border(1.dp, DetailGlassEdge, shape)

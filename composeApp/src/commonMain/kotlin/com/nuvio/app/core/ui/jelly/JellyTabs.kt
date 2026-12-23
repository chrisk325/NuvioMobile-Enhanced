package com.nuvio.app.core.ui.jelly

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.FloatingNavigationItem
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.deferredAlpha
import com.nuvio.app.core.ui.deferredHeight
import com.nuvio.app.core.ui.gradientMask
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.core.ui.visualNavIndex
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_expand
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

@Composable
internal fun JellyTabRow(
    items: List<FloatingNavigationItem>,
    labelFraction: () -> Float,
    motion: JellyMotion,
    contentWidth: Dp,
    active: Boolean,
    compactSize: Boolean,
    modifier: Modifier,
    inlineLabels: Boolean = false,
    inactiveColorOverride: Color? = null,
) {
    val tokens = MaterialTheme.nuvio
    val palette = MaterialTheme.themePalette
    // The override applies to both inactive icon glyphs and their labels; selected styling stays themed.
    val color = if (active) tokens.colors.accent else inactiveColorOverride ?: tokens.colors.textMuted
    val iconSize = if (compactSize) 24.dp else 28.dp
    val labelHeight = if (compactSize) 14.dp else 16.dp
    val iconModifier = Modifier.size(iconSize)
        .then(if (active) Modifier.gradientMask(palette.accentBrush()) else Modifier)
    val iconTint = if (active) Color.White else color
    JellySlots(
        motion = motion,
        count = items.size,
        modifier = modifier.clearAndSetSemantics {},
        verticalInset = 4.dp,
        contentWidth = contentWidth,
    ) {
        items.forEach { item ->
            Box(
                Modifier.graphicsLayer {
                    val scale = if (active) motion.frame.contentScale else 1f
                    scaleX = scale
                    scaleY = scale
                },
                contentAlignment = Alignment.Center,
            ) {
                if (inlineLabels) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(iconSize)) {
                            when {
                                item.icon != null -> Icon(item.icon, null, iconModifier, tint = iconTint)
                                item.drawable != null -> Icon(painterResource(item.drawable), null, iconModifier, tint = iconTint)
                            }
                        }
                        // The detached circle only has room for its icon.
                        if (!item.detached) InlineJellyLabel(item.label, labelFraction, color, active)
                    }
                    return@Box
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(iconSize).graphicsLayer {
                            translationY = if (item.detached) 0f else 2.dp.toPx() * labelFraction()
                        },
                    ) {
                        when {
                            item.icon != null -> Icon(item.icon, null, iconModifier, tint = iconTint)
                            item.drawable != null -> Icon(painterResource(item.drawable), null, iconModifier, tint = iconTint)
                        }
                    }
                    if (!item.detached) Box(Modifier.deferredHeight { labelHeight * labelFraction() }.fillMaxWidth().clipToBounds().deferredAlpha(labelFraction)) {
                        Text(
                            text = item.label,
                            color = color,
                            style = TextStyle(
                                fontSize = if (compactSize) 12.sp else 13.sp,
                                lineHeight = if (compactSize) 14.sp else 16.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Lays its children out on the bar's slots. The slots glide while the pill folds and opens, so
 * children are positioned in the layer phase and follow the glass to the sub-pixel. Tabs the pill
 * closes over shrink and fade as its edge reaches them.
 *
 * @param contentWidth measures every child at this width whatever its slot is doing, which spares
 * the labels a new text layout on each frame. Children are centred on their slot either way.
 */
@Composable
private fun JellySlots(
    motion: JellyMotion,
    count: Int,
    modifier: Modifier,
    verticalInset: Dp = 0.dp,
    contentWidth: Dp = Dp.Unspecified,
    content: @Composable () -> Unit,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val unit = density
        val inset = verticalInset.roundToPx()
        val childHeight = (height - 2 * inset).coerceAtLeast(0)
        val placeables = measurables.mapIndexed { index, measurable ->
            val childWidth = if (contentWidth.isSpecified) {
                contentWidth.toPx()
            } else {
                motion.track(width.toFloat(), height.toFloat(), unit)
                    .slotWidth(visualNavIndex(index, count, isRtl).toFloat())
            }
            measurable.measure(Constraints.fixed(childWidth.roundToInt().coerceAtLeast(0), childHeight))
        }
        layout(width, height) {
            placeables.forEachIndexed { index, placeable ->
                val position = visualNavIndex(index, count, isRtl).toFloat()
                placeable.placeWithLayer(0, inset) {
                    val track = motion.track(width.toFloat(), height.toFloat(), unit)
                    val visibility = track.visibility(position)
                    translationX = track.center(position) - placeable.width / 2f
                    alpha = visibility
                    scaleX = 0.6f + 0.4f * visibility
                    scaleY = scaleX
                }
            }
        }
    }
}

/**
 * The touch and accessibility targets of the tabs. While the pill is folded around [foldedTab], only
 * the two circles are there and that tab opens the pill through [onUnfold] instead of selecting.
 */
@Composable
internal fun JellyTabTargets(
    items: List<FloatingNavigationItem>,
    motion: JellyMotion,
    modifier: Modifier,
    foldedTab: Int? = null,
    onUnfold: () -> Unit = {},
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val unfoldLabel = if (foldedTab != null) stringResource(Res.string.action_expand) else null
    JellySlots(motion, items.size, modifier.selectableGroup()) {
        items.forEachIndexed { index, item ->
            if (foldedTab != null && index != foldedTab && !item.detached) {
                Box(Modifier)
                return@forEachIndexed
            }
            val visualIndex = visualNavIndex(index, items.size, isRtl)
            val onClick = {
                if (foldedTab != null && !item.detached) {
                    onUnfold()
                } else {
                    JellySelectionSource.lastDragCommit = null
                    motion.select(visualIndex)
                    item.onClick()
                }
            }
            Box(
                modifier = Modifier
                    .selectable(
                        selected = item.selected,
                        role = Role.Tab,
                        interactionSource = null,
                        indication = null,
                        onClick = onClick,
                    )
                    .clearAndSetSemantics {
                        role = Role.Tab
                        selected = item.selected
                        contentDescription = item.label
                        onClick(label = unfoldLabel.takeUnless { item.detached }) { onClick(); true }
                    },
            )
        }
    }
}

@Composable
private fun InlineJellyLabel(label: String, labelFraction: () -> Float, color: Color, active: Boolean) {
    Text(
        text = label,
        color = color,
        style = TextStyle(
            fontSize = 14.sp,
            lineHeight = 16.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clipToBounds()
            .deferredAlpha(labelFraction)
            .layout { measurable, constraints ->
                val fraction = labelFraction()
                val gap = (6.dp.toPx() * fraction).roundToInt()
                val maxText = (constraints.maxWidth - gap).coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = maxText))
                val width = gap + (placeable.width * fraction).roundToInt()
                layout(width, placeable.height) { placeable.place(gap, 0) }
            },
    )
}

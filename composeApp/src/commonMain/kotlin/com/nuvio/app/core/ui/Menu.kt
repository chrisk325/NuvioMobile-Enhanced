package com.nuvio.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.glass.liquidGlassSurface

private val MenuShape = RoundedCornerShape(NuvioTokens.Space.s20)

private val MenuMinWidth = 180.dp

/** Kept clear above and below a menu. */
private val MenuScreenMargin = 24.dp

/** Dark enough to keep the options readable over bright artwork. */
private const val LiquidMenuTint = 0.42f

@Composable
fun Menu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(NuvioTokens.Space.none, NuvioTokens.Space.s6),
    containerColor: Color = MaterialTheme.nuvio.colors.surfacePopover,
    /** Clearer glass that bends the content behind it more, for menus over artwork. */
    liquid: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val density = LocalDensity.current
    val placement = remember(density, offset) {
        with(density) {
            DropdownPlacement(
                offset = IntOffset(offset.x.roundToPx(), offset.y.roundToPx()),
                margin = MenuScreenMargin.roundToPx(),
            )
        }
    }
    MenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        placement = placement,
        shape = MenuShape,
        surface = {
            // Registered only while the menu is open, so the app content is captured only then.
            val glassBackdrop = rememberOverlayGlassBackdrop()
            val glass = if (liquid) {
                Modifier.liquidGlassSurface(
                    backdrop = glassBackdrop,
                    shape = MenuShape,
                    tint = containerColor.copy(alpha = containerColor.alpha * LiquidMenuTint),
                    fallback = containerColor,
                    blurRadius = 14.dp,
                    refractionHeight = 20.dp,
                    refractionAmount = 48.dp,
                )
            } else {
                Modifier.nuvioOverlayGlass(glassBackdrop, MenuShape, containerColor)
            }
            if (glassBackdrop != null) {
                glass
            } else {
                Modifier
                    .shadow(tokens.elevation.overlay, MenuShape)
                    .then(glass)
                    .border(tokens.borders.thin, SurfaceEdge, MenuShape)
            }
        },
    ) {
        Column(
            modifier = modifier
                .widthIn(min = MenuMinWidth)
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState())
                .padding(vertical = NuvioTokens.Space.s8),
            content = content,
        )
    }
}

@Composable
fun MenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    detail: String? = null,
    maxLines: Int = 1,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTokens.Space.s8)
            .clip(tokens.shapes.compactCard)
            .background(if (selected) tokens.colors.accent.copy(alpha = tokens.opacity.hover) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(NuvioTokens.Space.s12),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else null,
                color = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = tokens.colors.accent,
                modifier = Modifier.size(tokens.icons.md),
            )
        }
    }
}

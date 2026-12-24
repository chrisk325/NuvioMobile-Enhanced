package com.nuvio.app.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class NuvioDropdownOption(
    val key: String,
    val label: String,
    /** A smaller second line. */
    val detail: String? = null,
)

/** A liquid glass pill that picks one of [options] from a glass menu dropping down from it. */
@Composable
fun NuvioDropdownChip(
    title: String,
    label: String,
    selectedKey: String?,
    options: List<NuvioDropdownOption>,
    enabled: Boolean = true,
    onSelected: (NuvioDropdownOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    var isOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier, propagateMinConstraints = true) {
        Row(
            modifier = Modifier
                .artworkGlass(shape = CircleShape, fallback = tokens.colors.surface)
                .clip(CircleShape)
                .then(
                    if (enabled) {
                        Modifier.clickable(onClickLabel = title) { isOpen = true }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = NuvioTokens.Space.s16, vertical = NuvioTokens.Space.s10),
            horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s6),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(NuvioTokens.Icon.sm + NuvioTokens.Space.s2),
                tint = if (enabled) tokens.colors.textMuted else tokens.colors.borderDefault,
            )
        }
        NuvioDropdownPickerMenu(
            expanded = isOpen,
            options = options,
            selectedKey = selectedKey,
            onDismissed = { isOpen = false },
            onSelected = onSelected,
        )
    }
}

@Composable
private fun NuvioDropdownPickerMenu(
    expanded: Boolean,
    options: List<NuvioDropdownOption>,
    selectedKey: String?,
    onDismissed: () -> Unit,
    onSelected: (NuvioDropdownOption) -> Unit,
) {
    Menu(
        expanded = expanded,
        onDismissRequest = onDismissed,
        containerColor = MaterialTheme.nuvio.colors.surfaceSheet,
        liquid = true,
    ) {
        val wide = options.any { it.detail != null || it.label.length > MenuNarrowLabelLength }
        val width = if (wide) MenuWideWidth else MenuNarrowWidth
        val row: @Composable (NuvioDropdownOption) -> Unit = { option ->
            MenuItem(
                text = option.label,
                detail = option.detail,
                maxLines = 2,
                selected = option.key == selectedKey,
                onClick = {
                    onDismissed()
                    onSelected(option)
                },
            )
        }
        if (options.size <= MenuPlainRows) {
            Column(modifier = Modifier.width(width)) {
                options.forEach { option -> row(option) }
            }
        } else {
            // Genre, year and studio lists run long, so they are lazy. The menu measures its
            // content's intrinsic size, which a lazy list has none of: both sides must be fixed.
            LazyColumn(
                state = rememberLazyListState(
                    initialFirstVisibleItemIndex = options.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0),
                ),
                modifier = Modifier.size(width = width, height = MenuLongListHeight),
            ) {
                items(options) { option -> row(option) }
            }
        }
    }
}

/** The most options shown as plain rows; more than these are taller than [MenuLongListHeight]. */
private const val MenuPlainRows = 8
private const val MenuNarrowLabelLength = 16
private val MenuNarrowWidth = 200.dp
private val MenuWideWidth = 280.dp
private val MenuLongListHeight = 360.dp

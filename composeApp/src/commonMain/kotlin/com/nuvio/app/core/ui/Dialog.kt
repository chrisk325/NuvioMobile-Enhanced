package com.nuvio.app.core.ui

import com.nuvio.app.core.ui.background.appGlassBackdrop
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal const val DialogStartScale = 0.92f

enum class DialogButtonStyle {
    Primary,
    Secondary,
    Destructive,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialogSurface(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    message: String? = null,
    properties: DialogProperties = DialogProperties(),
    /** What tints the glass, for a dialog over a page with lighter glass than the app's own. */
    glassColor: Color = MaterialTheme.nuvio.colors.surfaceDialog,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val motion = rememberNuvioDialogMotion(onDismissRequest)
    BasicAlertDialog(onDismissRequest = motion.onDismissRequest, properties = properties) {
        val glassBackdrop = rememberOverlayGlassBackdrop()
        Surface(
            modifier = modifier
                .then(motion.modifier)
                .fillMaxWidth()
                .widthIn(max = tokens.components.dialogMaxWidth)
                .appGlassBackdrop(tokens.shapes.dialog)
                .nuvioOverlayGlass(glassBackdrop, tokens.shapes.dialog, glassColor),
            shape = tokens.shapes.dialog,
            color = if (glassBackdrop != null) Color.Transparent else tokens.colors.surfaceDialog,
            contentColor = tokens.colors.textPrimary,
            border = if (glassBackdrop != null) null else BorderStroke(tokens.borders.thin, SurfaceEdge),
        ) {
            ProvideNuvioDialogMotion(motion) {
                Column(
                    modifier = Modifier.padding(tokens.spacing.dialogPadding),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.listGap),
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.colors.textPrimary,
                        )
                    }
                    if (message != null) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.colors.textSecondary,
                        )
                    }
                    content()
                }
            }
        }
    }
}

/**
 * Enter/exit motion for a dialog: [modifier] fades the content in while it grows from slightly
 * smaller (on [NuvioMotion.standard]), and [onDismissRequest] reverses that before calling the
 * caller's dismiss handler (on [NuvioMotion.exit]). [dismissThen] does the same for a button that
 * closes the dialog as part of its action (Save, Delete, ...): the dialog animates out first, then
 * the action runs.
 *
 * Use it with any dialog that is not built on [DialogSurface] (which already applies it):
 * pass [onDismissRequest] to the dialog, put [modifier] on the dialog's root content, and provide
 * it to the content with [ProvideNuvioDialogMotion] so [DialogButton]s and
 * [rememberDialogDismissAction] can find it.
 */
@Stable
class NuvioDialogMotion internal constructor(
    private val reveal: Animatable<Float, AnimationVector1D>,
    private val scope: CoroutineScope,
    private val currentDismissHandler: State<() -> Unit>,
    startScale: Float,
) {
    private var dismissing = false

    /** The caller's own dismiss handler, as passed to [rememberNuvioDialogMotion]. */
    internal val dismissHandler: () -> Unit get() = currentDismissHandler.value

    /** Animates the dialog out, then calls the caller's dismiss handler. */
    val onDismissRequest: () -> Unit = { dismissThen { currentDismissHandler.value() } }

    /**
     * Animates the dialog out, then runs [action], which is expected to close the dialog. If it
     * does not (validation failed, the caller ignored it, ...), the dialog animates back in.
     */
    fun dismissThen(action: () -> Unit) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            reveal.animateTo(0f, NuvioMotion.exit())
            action()
            // Leaving composition cancels this scope, so still being here a couple of frames
            // later means the dialog stayed open: bring it back.
            withFrameNanos { }
            withFrameNanos { }
            dismissing = false
            reveal.animateTo(1f, NuvioMotion.standard())
        }
    }

    val modifier: Modifier = Modifier.graphicsLayer {
        val progress = reveal.value
        alpha = progress
        val scale = startScale + (1f - startScale) * progress
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun rememberNuvioDialogMotion(
    onDismissRequest: () -> Unit,
    startScale: Float = DialogStartScale,
): NuvioDialogMotion {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(reveal) { reveal.animateTo(1f, NuvioMotion.standard()) }
    val scope = rememberCoroutineScope()
    val currentOnDismissRequest = rememberUpdatedState(onDismissRequest)
    return remember(reveal, scope, startScale) {
        NuvioDialogMotion(reveal, scope, currentOnDismissRequest, startScale)
    }
}

/** The motion of the dialog this content is in, or null outside a Nuvio dialog. */
val LocalNuvioDialogMotion = compositionLocalOf<NuvioDialogMotion?> { null }

/**
 * For a button whose action decides first whether the dialog closes (validation, a save that can
 * fail, ...): call it on the success path only. Animates the dialog out, then runs [action];
 * outside a Nuvio dialog it just runs [action].
 */
fun NuvioDialogMotion?.closeThen(action: () -> Unit) {
    if (this != null) dismissThen(action) else action()
}

/** Makes [motion] available to [DialogButton]s and [rememberDialogDismissAction] in [content]. */
@Composable
fun ProvideNuvioDialogMotion(motion: NuvioDialogMotion, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNuvioDialogMotion provides motion, content = content)
}

/**
 * Wraps [action], which closes the surrounding dialog, so that the dialog animates out before it
 * runs. Outside a Nuvio dialog it returns [action] unchanged. Use it for buttons that are not
 * [DialogButton]s (which take `dismissesDialog`), e.g. a TextButton or a tappable option row.
 */
@Composable
fun rememberDialogDismissAction(action: () -> Unit): () -> Unit {
    val motion = LocalNuvioDialogMotion.current
    val currentAction by rememberUpdatedState(action)
    return remember(motion) {
        if (motion == null) {
            { currentAction() }
        } else {
            { motion.dismissThen { currentAction() } }
        }
    }
}

@Composable
fun DialogButtons(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = NuvioTokens.Space.s8),
    ) { measurables, constraints ->
        val gap = NuvioTokens.Space.s10.roundToPx()
        val width = constraints.maxWidth
        val totalGap = gap * (measurables.size - 1).coerceAtLeast(0)
        val itemWidth = (width - totalGap) / measurables.size.coerceAtLeast(1)
        if (measurables.all { it.maxIntrinsicWidth(constraints.maxHeight) <= itemWidth }) {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(itemWidth)) }
            layout(width, placeables.maxOfOrNull { it.height } ?: 0) {
                placeables.forEachIndexed { index, placeable ->
                    placeable.placeRelative(index * (itemWidth + gap), 0)
                }
            }
        } else {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }.asReversed()
            layout(width, placeables.sumOf { it.height } + totalGap) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + gap
                }
            }
        }
    }
}

@Composable
fun DialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DialogButtonStyle = DialogButtonStyle.Secondary,
    enabled: Boolean = true,
    loading: Boolean = false,
    dismissesDialog: Boolean? = null,
) {
    val tokens = MaterialTheme.nuvio
    // A button that closes its dialog animates the dialog out first. By default that is a button
    // whose onClick is the dialog's own dismiss handler; pass dismissesDialog = true for one that
    // closes the dialog as part of its action, or false to opt out.
    val motion = LocalNuvioDialogMotion.current
    val animatesOut = motion != null &&
        (dismissesDialog ?: (onClick === motion.dismissHandler))
    val currentOnClick by rememberUpdatedState(onClick)
    val handleClick: () -> Unit = if (animatesOut && motion != null) {
        { motion.dismissThen { currentOnClick() } }
    } else {
        onClick
    }
    val containerColor = when (style) {
        DialogButtonStyle.Primary -> tokens.colors.accent
        DialogButtonStyle.Secondary -> tokens.colors.textPrimary.copy(alpha = tokens.opacity.hover)
        DialogButtonStyle.Destructive -> tokens.colors.danger
    }
    val contentColor = if (style == DialogButtonStyle.Secondary) tokens.colors.textPrimary else tokens.colors.onAccent
    Button(
        onClick = handleClick,
        modifier = modifier.heightIn(min = NuvioTokens.Space.s48),
        enabled = enabled && !loading,
        shape = tokens.shapes.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor.copy(alpha = containerColor.alpha * tokens.opacity.disabled),
            disabledContentColor = contentColor.copy(alpha = tokens.opacity.disabled),
        ),
        contentPadding = PaddingValues(horizontal = NuvioTokens.Space.s16),
    ) {
        if (loading) {
            NuvioLoadingIndicator(
                modifier = Modifier.size(tokens.icons.sm),
                color = contentColor,
            )
            Spacer(modifier = Modifier.width(NuvioTokens.Space.s8))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun DialogOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
    leading: (@Composable () -> Unit)? = null,
    /** Pass true when choosing this option closes the dialog, so the dialog animates out first. */
    dismissesDialog: Boolean = false,
) {
    val tokens = MaterialTheme.nuvio
    val motion = LocalNuvioDialogMotion.current
    val currentOnClick by rememberUpdatedState(onClick)
    val handleClick: () -> Unit = if (dismissesDialog && motion != null) {
        { motion.dismissThen { currentOnClick() } }
    } else {
        onClick
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(
                if (selected) {
                    tokens.colors.accent.copy(alpha = tokens.opacity.selected)
                } else {
                    tokens.colors.textPrimary.copy(alpha = tokens.opacity.subtle)
                },
            )
            .selectable(selected = selected, enabled = enabled, role = role, onClick = handleClick)
            .padding(horizontal = NuvioTokens.Space.s14, vertical = NuvioTokens.Space.s12),
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else null,
                color = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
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

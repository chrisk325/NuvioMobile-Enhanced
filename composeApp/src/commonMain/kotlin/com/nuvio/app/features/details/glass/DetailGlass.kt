package com.nuvio.app.features.details.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.NuvioBackdrop
import com.nuvio.app.core.ui.glass.liquidGlassSurface
import com.nuvio.app.core.ui.glass.staticBackdropGlass
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_copied
import nuvio.composeapp.generated.resources.details_copy_text
import org.jetbrains.compose.resources.stringResource

internal val DetailPanelShape = RoundedCornerShape(28.dp)

/** The room between a panel's edge and what is in it; rows in it scroll through this room. */
internal val DetailPanelPadding = 18.dp

/** The room between one panel and the next. */
internal val DetailPanelGap = 14.dp

/** Light caught by the rim of the glass, most of it at the top. */
internal val DetailGlassEdge = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.42f),
    0.12f to Color.White.copy(alpha = 0.22f),
    1f to Color.White.copy(alpha = 0.14f),
)

/** Light lying on the glass, over its tint: what makes it a pane rather than a shade. */
internal val DetailGlassSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.15f),
    0.45f to Color.White.copy(alpha = 0.07f),
    1f to Color.White.copy(alpha = 0.05f),
)

/** Smoked just enough for the colours behind to look deep and for white text to stand out. */
internal val DetailGlassTint = Color(0xFF0E1620).copy(alpha = 0.18f)

/** The tint over the page's frost: its grey brings the darkest and the brightest colours closer. */
private val DetailPanelTint = DetailGlassTint.compositeOver(Color(0.25f, 0.25f, 0.25f, 0.20f))

/** Set inside a panel, so that a section that brings panels of its own doesn't nest them. */
private val LocalInDetailPanel = compositionLocalOf { false }

/** What holding an empty spot of a panel does: arranging the page. Null where that isn't possible. */
internal val LocalDetailPanelHold = compositionLocalOf<(() -> Unit)?> { null }

/** One segment of the details page: frosted glass over the title's blurred artwork. */
@Composable
internal fun DetailGlassPanel(
    modifier: Modifier = Modifier,
    shape: CornerBasedShape = DetailPanelShape,
    contentPadding: PaddingValues = PaddingValues(DetailPanelPadding),
    /** Set where the page scrolls under the panel, which must hide it even without a glass effect. */
    covering: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalInDetailPanel.current) {
        Column(modifier = modifier.fillMaxWidth(), content = content)
        return
    }
    CompositionLocalProvider(LocalInDetailPanel provides true) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .detailGlassSurface(shape = shape, covering = covering)
                .detailPanelHold()
                .padding(contentPadding),
            verticalArrangement = Arrangement.Top,
            content = content,
        )
    }
}

/** The glass of a [DetailGlassPanel], for a surface that lays itself out. */
@Composable
internal fun Modifier.detailGlassSurface(
    shape: CornerBasedShape = DetailPanelShape,
    covering: Boolean = false,
): Modifier {
    val colorScheme = MaterialTheme.colorScheme
    val backdrop = LocalLiquidGlassBackdrop.current as? NuvioBackdrop
    val glass = if (backdrop != null) {
        staticBackdropGlass(backdrop = backdrop, shape = shape, tint = DetailPanelTint)
    } else {
        liquidGlassSurface(
            backdrop = null,
            shape = shape,
            tint = DetailGlassTint,
            fallback = if (covering) {
                DetailGlassTint.compositeOver(colorScheme.background)
            } else {
                colorScheme.onBackground.copy(alpha = 0.04f)
            },
            blurRadius = 0.dp,
        )
    }
    return glass
        // What is on the glass has a layer of its own: only the glass is drawn anew as the page scrolls.
        .graphicsLayer { }
        .background(DetailGlassSheen)
        .border(width = 1.dp, brush = DetailGlassEdge, shape = shape)
}

/** A button, chip or field on a panel: a lighter patch of its glass. */
@Composable
internal fun Modifier.detailGlassControl(
    shape: Shape = CircleShape,
    selected: Boolean = false,
): Modifier = clip(shape)
    .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (selected) 0.32f else 0.15f))

/** Holding an empty spot; anything in the panel that reacts to a touch itself takes precedence. */
@Composable
private fun Modifier.detailPanelHold(): Modifier {
    val onHold = LocalDetailPanelHold.current ?: return this
    val currentOnHold by rememberUpdatedState(onHold)
    val haptics = LocalHapticFeedback.current
    return pointerInput(Unit) {
        detectTapGestures(
            onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                currentOnHold()
            },
        )
    }
}

/** Puts a text on the clipboard and says so. */
@Composable
internal fun rememberDetailCopy(): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val copied = stringResource(Res.string.details_copied)
    return remember(clipboard, haptics, copied) {
        { text ->
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            clipboard.setText(AnnotatedString(text))
            NuvioToastController.show(copied)
        }
    }
}

/** Holding this copies [text]. For text that isn't a button already. */
@Composable
internal fun Modifier.holdToCopy(text: String?, onTap: (() -> Unit)? = null): Modifier {
    if (text.isNullOrBlank()) return this
    val copy = rememberDetailCopy()
    val currentText by rememberUpdatedState(text)
    val currentOnTap by rememberUpdatedState(onTap)
    val label = stringResource(Res.string.details_copy_text)
    return this
        .pointerInput(copy) {
            detectTapGestures(
                onTap = { currentOnTap?.invoke() },
                onLongPress = { copy(currentText) },
            )
        }
        .semantics {
            onLongClick(label) {
                copy(currentText)
                true
            }
        }
}

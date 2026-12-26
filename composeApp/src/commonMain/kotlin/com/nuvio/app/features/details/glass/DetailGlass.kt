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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.glass.GlassFrost
import com.nuvio.app.core.ui.glass.LiquidGlassSettings
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.ambientLiquidGlass
import com.nuvio.app.core.ui.glass.isLiquidGlassAvailable
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_copied
import nuvio.composeapp.generated.resources.details_copy_text
import org.jetbrains.compose.resources.stringResource

internal val DetailPanelShape = RoundedCornerShape(28.dp)

/** The room between a panel's edge and what is in it; rows in it scroll through this room. */
internal val DetailPanelPadding = 18.dp

/** The room between one panel and the next. */
internal val DetailPanelGap = 14.dp

/**
 * A blurred layer has to be rendered whole, on screen or not, and graphics chips limit how tall it
 * can be. Panels taller than this show the artwork behind them as it is, which is soft already.
 */
private val DetailPanelMaxEffectHeight = 1_200.dp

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

private val PanelFrost = GlassFrost(brightness = -0.05f, contrast = 0.80f, saturation = 1.75f)

private val ControlFrost = GlassFrost(brightness = -0.05f, contrast = 0.62f, saturation = 1.9f)

/** Far more than the artwork's own details, so that only its colours come through. */
internal val DetailGlassBlur = 30.dp

/**
 * This page is made of glass, so it has its effects wherever the device can draw them, also beside
 * the app's glass background. Only the user's own switch turns them off.
 */
internal fun detailGlassEffects(): Boolean =
    isLiquidGlassAvailable() && LiquidGlassSettings.userChoice != false

/** Set inside a panel, so that a section that brings panels of its own doesn't nest them. */
private val LocalInDetailPanel = compositionLocalOf { false }

/** What holding an empty spot of a panel does: arranging the page. Null where that isn't possible. */
internal val LocalDetailPanelHold = compositionLocalOf<(() -> Unit)?> { null }

/** One segment of the details page: liquid glass over the title's blurred artwork. */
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
    val maxEffectHeight = with(LocalDensity.current) { DetailPanelMaxEffectHeight.toPx() }
    var tooTall by remember { mutableStateOf(false) }
    val overArtwork = LocalLiquidGlassBackdrop.current != null
    val fallback = when {
        covering -> DetailGlassTint.compositeOver(colorScheme.background)
        overArtwork -> DetailGlassTint
        else -> colorScheme.onBackground.copy(alpha = 0.04f)
    }
    return this
        .onSizeChanged { tooTall = it.height > maxEffectHeight }
        .clip(shape)
        .ambientLiquidGlass(
            shape = shape,
            tint = DetailGlassTint,
            fallback = fallback,
            blurRadius = if (tooTall) 0.dp else DetailGlassBlur,
            refractionHeight = if (tooTall) 0.dp else 18.dp,
            refractionAmount = if (tooTall) 0.dp else 34.dp,
            withVibrancy = !tooTall,
            withHighlight = !tooTall,
            staticFromBackdrop = true,
            effects = detailGlassEffects(),
            frost = PanelFrost.takeUnless { tooTall },
        )
        .background(DetailGlassSheen)
        .border(width = 1.dp, brush = DetailGlassEdge, shape = shape)
}

/** A button, chip or field on a panel: a clear, lighter patch of its glass. */
@Composable
internal fun Modifier.detailGlassControl(
    shape: Shape = CircleShape,
    selected: Boolean = false,
    blurRadius: Dp = 22.dp,
): Modifier {
    val tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (selected) 0.30f else 0.12f)
    return this
        .clip(shape)
        .ambientLiquidGlass(
            shape = shape,
            tint = tint,
            fallback = tint,
            blurRadius = blurRadius,
            refractionHeight = 8.dp,
            withHighlight = false,
            staticFromBackdrop = true,
            effects = detailGlassEffects(),
            frost = ControlFrost,
        )
}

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

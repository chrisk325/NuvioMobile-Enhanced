package com.nuvio.app.core.ui

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.background.appGlassBackdrop
import com.nuvio.app.core.ui.glass.raisedGlassPane

/**
 * The surface of a card: glass raised off a page made for it, or the app's own glass elsewhere. The page
 * behind raised glass is soft already, so a card has nothing to blur and costs nothing as it scrolls.
 * Goes with [panelColor] for the card's fill.
 */
@Composable
internal fun Modifier.glassPanel(shape: Shape): Modifier =
    if (isOnLightGlassPage()) {
        raisedGlassPane(shape as? CornerBasedShape ?: RoundedCornerShape(0.dp))
    } else {
        appGlassBackdrop(shape)
    }

/** The fill of a card with [glassPanel]: none on a page of light glass, or else [default]. */
@Composable
internal fun panelColor(default: Color): Color = if (isOnLightGlassPage()) Color.Transparent else default

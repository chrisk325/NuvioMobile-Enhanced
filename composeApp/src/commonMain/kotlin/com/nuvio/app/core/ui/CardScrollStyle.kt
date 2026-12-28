package com.nuvio.app.core.ui

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_card_scroll_off
import nuvio.composeapp.generated.resources.settings_card_scroll_off_description
import nuvio.composeapp.generated.resources.settings_card_scroll_signature
import nuvio.composeapp.generated.resources.settings_card_scroll_signature_description
import nuvio.composeapp.generated.resources.settings_card_scroll_soft_edge
import nuvio.composeapp.generated.resources.settings_card_scroll_soft_edge_description
import org.jetbrains.compose.resources.StringResource

/** How the cards of a horizontal row move while it scrolls. The motion itself is in [CardRowMotion]. */
enum class CardScrollStyle(
    /** What is stored, backed up and synced. */
    val key: String,
    val labelRes: StringResource,
    val descriptionRes: StringResource,
    /** The scale and opacity of a card that has all but left the row. */
    internal val edgeScale: Float,
    internal val edgeAlpha: Float,
) {
    OFF(
        key = "off",
        labelRes = Res.string.settings_card_scroll_off,
        descriptionRes = Res.string.settings_card_scroll_off_description,
        edgeScale = 1f,
        edgeAlpha = 1f,
    ),

    /** Cards grow and fade in as they come onto the row, and shrink and fade as they leave it. */
    SOFT_EDGE(
        key = "soft_edge",
        labelRes = Res.string.settings_card_scroll_soft_edge,
        descriptionRes = Res.string.settings_card_scroll_soft_edge_description,
        edgeScale = 0.82f,
        edgeAlpha = 0.25f,
    ),

    /** A lighter [SOFT_EDGE], with gaps that stretch, a slight tilt and a sweep of light at speed. */
    SIGNATURE(
        key = "signature",
        labelRes = Res.string.settings_card_scroll_signature,
        descriptionRes = Res.string.settings_card_scroll_signature_description,
        edgeScale = 0.88f,
        edgeAlpha = 0.4f,
    ),
    ;

    companion object {
        val Default: CardScrollStyle = OFF

        fun fromKey(key: String?): CardScrollStyle =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: Default
    }
}

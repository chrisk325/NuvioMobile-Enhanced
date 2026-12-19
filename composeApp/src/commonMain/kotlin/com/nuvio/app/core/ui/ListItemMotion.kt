package com.nuvio.app.core.ui

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset

/**
 * The app's motion for lazy list items that are added, removed or moved: new items fade in with
 * [NuvioMotion.standard], items that stay glide to their new place on [NuvioMotion.listPlacement]
 * (so a reordered or shifted row never jumps), and removed items fade out on [NuvioMotion.exit].
 *
 * Pass [fadeOut] = false where a leaving item would overlap the item taking its place (for example
 * results replaced in bulk); it then leaves at once while the rest still glide.
 *
 * Items need stable keys for this to work: without a key, every item is "new" on each change.
 */
fun LazyItemScope.nuvioAnimateItem(fadeOut: Boolean = true): Modifier =
    Modifier.animateItem(
        fadeInSpec = NuvioMotion.standard(),
        placementSpec = NuvioMotion.listPlacement(IntOffset.VisibilityThreshold),
        fadeOutSpec = if (fadeOut) NuvioMotion.exit() else null,
    )

/** [nuvioAnimateItem] for lazy grids. */
fun LazyGridItemScope.nuvioAnimateItem(fadeOut: Boolean = true): Modifier =
    Modifier.animateItem(
        fadeInSpec = NuvioMotion.standard(),
        placementSpec = NuvioMotion.listPlacement(IntOffset.VisibilityThreshold),
        fadeOutSpec = if (fadeOut) NuvioMotion.exit() else null,
    )

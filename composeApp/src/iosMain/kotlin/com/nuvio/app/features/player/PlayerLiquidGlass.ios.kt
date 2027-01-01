package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import coil3.ImageLoader
import com.nuvio.app.core.ui.glass.BakedGlassBackdrop

@Composable
internal actual fun rememberVideoFrameBackdrop(enabled: Boolean): BakedGlassBackdrop? = null

@Composable
internal actual fun rememberSceneGlassBackdrop(
    still: String?,
    boundsOnScreen: Rect,
    imageLoader: ImageLoader,
): BakedGlassBackdrop? = null

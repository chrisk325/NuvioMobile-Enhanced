package com.nuvio.app.core.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize

@Composable
internal actual fun BakedPageGlass(
    source: NuvioBackdrop,
    size: IntSize,
    current: GlassPainting?,
    previous: GlassPainting?,
    blurRadius: Dp,
    progress: () -> Float,
) = Unit

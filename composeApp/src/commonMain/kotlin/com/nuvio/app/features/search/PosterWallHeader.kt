package com.nuvio.app.features.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.artworkPageCover
import kotlin.math.floor

/** How far the lower edge of a [PosterWallHeaderBackdrop] fades into the posters scrolling beneath it. */
internal val PosterWallHeaderFade = 40.dp

/**
 * The backdrop of a pinned header: the page's own background with the poster wall over it.
 *
 * The wall drifts, so this is drawn again all the time. It takes a single layer: the wall is drawn and faded
 * first, and the background is then put behind it rather than the faded wall over the background.
 */
@Composable
internal fun PosterWallHeaderBackdrop(
    posters: List<PosterWallPoster>,
    showWall: Boolean,
    pageScrolling: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val screenActive = LocalScreenActive.current
    Box(
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val solid = 1f - (PosterWallHeaderFade.toPx() / size.height).coerceIn(0f, 1f)
                val fade = posterWallFade(start = solid, end = 1f)
                val fadeTop = floor(size.height * solid)
                onDrawWithContent {
                    drawContent()
                    clipRect(top = fadeTop) { drawRect(fade, blendMode = BlendMode.DstIn) }
                }
            },
    ) {
        AnimatedVisibility(visible = showWall, enter = fadeIn(), exit = fadeOut()) {
            PosterWall(
                posters = posters,
                moving = screenActive && showWall,
                pageScrolling = pageScrolling,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val fade = posterWallFade(start = 0.2f, end = 0.85f, strength = 0.8f)
                        onDrawWithContent {
                            drawContent()
                            drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                    },
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { blendMode = BlendMode.DstOver }
                .artworkPageCover(MaterialTheme.colorScheme.background),
        )
    }
}

package com.nuvio.app.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.NavDisplay
import com.nuvio.app.core.ui.PosterOpenMotion
import com.nuvio.app.core.ui.glass.Softness
import com.nuvio.app.core.ui.glass.softened

internal fun posterNavigationEntry(
    key: NavKey,
    entry: NavEntry<NavKey>,
    state: PosterNavigationState,
): NavEntry<NavKey> {
    val metadata = if (key == state.active?.to) {
        entry.metadata + NavDisplay.transitionSpec {
            EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished
        }
    } else {
        entry.metadata
    }
    return NavEntry(key = key, contentKey = entry.contentKey, metadata = metadata) {
        PosterNavigationEntry(key, state) { entry.Content() }
    }
}

@Composable
private fun PosterNavigationEntry(
    route: NavKey,
    state: PosterNavigationState,
    content: @Composable () -> Unit,
) {
    val request = state.active
    val incoming = request != null && route == request.to
    val outgoing = request != null && route == request.from
    PosterNavigationMotion(request, incoming, outgoing, state)
    val openingRequest = remember { request?.takeIf { incoming } }

    Box(
        modifier = Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
            state.updateViewport(
                route,
                Rect(coordinates.positionInRoot(), Size(coordinates.size.width.toFloat(), coordinates.size.height.toFloat())),
            )
        },
    ) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                if (outgoing) {
                    val scale = PosterOpenMotion.backgroundScale(request.elapsedMillis)
                    scaleX = scale
                    scaleY = scale
                } else if (incoming && size.width > 0f && size.height > 0f) {
                    val end = request.viewportBounds
                    val bounds = PosterOpenMotion.bounds(request.anchor.boundsInRoot, end, request.elapsedMillis)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = bounds.width / size.width
                    scaleY = bounds.height / size.height
                    translationX = bounds.left - end.left
                    translationY = bounds.top - end.top
                    val radius = request.anchor.cornerRadius.toPx()
                    shape = PosterNavigationShape(radius / scaleX, radius / scaleY)
                    clip = true
                }
            }
                .softened(remember(request, outgoing) { LeavingPageSoftness(request.takeIf { outgoing }) })
                // The page itself is not drawn again as it goes out of focus.
                .graphicsLayer()
                .background(MaterialTheme.colorScheme.background),
        ) {
            if (openingRequest == null || openingRequest.contentReady) {
                content()
            }
            if (incoming) {
                PosterNavigationArtwork(request)
            }
        }
    }
}

/** A page that another one opens over goes out of focus and fades. */
private class LeavingPageSoftness(private val request: PosterNavigationRequest?) : Softness {
    override fun DrawScope.radius(): Size {
        if (request == null) return Size.Zero
        val sigma = PosterOpenMotion.backgroundBlurSigmaDp(request.elapsedMillis).dp.toPx()
        val radius = PosterOpenMotion.blurRadiusForSigma(sigma)
        return Size(radius, radius)
    }

    override fun DrawScope.alpha(): Float =
        if (request == null) 1f else PosterOpenMotion.backgroundAlpha(request.elapsedMillis)
}

private class PosterNavigationShape(private val radiusX: Float, private val radiusY: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(Rect(0f, 0f, size.width, size.height), CornerRadius(radiusX, radiusY)))
}

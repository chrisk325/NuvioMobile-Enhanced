package com.nuvio.app.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nuvio.app.core.ui.PlayAnchor
import com.nuvio.app.core.ui.PlayAnchorHolder
import com.nuvio.app.core.ui.PlayButtonKey
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.drawLiftedPoster
import com.nuvio.app.features.cinema.CardCloseMillis
import com.nuvio.app.features.cinema.CardFlightEasing
import com.nuvio.app.features.cinema.CardGestureEasing
import com.nuvio.app.features.cinema.CardOpenMillis
import com.nuvio.app.features.cinema.CinemaClip
import com.nuvio.app.features.cinema.PosterLiftRegistry
import com.nuvio.app.features.cinema.PosterSearchEnd
import com.nuvio.app.features.cinema.backdropAlpha
import com.nuvio.app.features.cinema.flightBounds
import com.nuvio.app.features.cinema.flyingPosterAlpha
import com.nuvio.app.features.cinema.playCardOpening
import com.nuvio.app.features.cinema.posterOutgrown
import com.nuvio.app.features.cinema.relativeTo
import kotlinx.coroutines.flow.first
import kotlin.math.max

/** What a streams page was opened from: where it was on screen, and its picture while that is there. */
internal class StreamOpening(anchor: PlayAnchor?, val viewport: Rect?) {
    var source: PosterLiftSource? = anchor?.source
    val key: String? = anchor?.source?.posterKey
    val bounds: Rect? = anchor?.bounds
    private val cornerRadius: Dp? = anchor?.cornerRadius
    var hasOpened = false

    fun corner(density: Density): Float = when {
        bounds == null -> with(density) { LooseCorner.toPx() }
        // A button is as round as it can be.
        cornerRadius == null -> minOf(bounds.width, bounds.height) / 2f
        else -> with(density) { cornerRadius.toPx() }
    }
}

/** The streams pages on the back stack and what each was opened from. */
internal class StreamFlights {
    private val openings = HashMap<StreamRoute, StreamOpening>()

    /** Where the pages are in the root. */
    var viewport: Rect? = null

    fun navigate(from: AppRoute?, to: AppRoute) {
        val offered = PlayAnchorHolder.take()
        if (to !is StreamRoute || from == to) return
        val anchor = when (from) {
            is PlayerRoute, is StreamRoute -> null
            // Played from a menu, or after a question: that is about the title, whose Play button it is then.
            is DetailRoute -> offered ?: viewport
                ?.let { PosterLiftRegistry.find(PlayButtonKey, it, near = it, closing = null) }
                ?.let { button -> button.bounds?.let { PlayAnchor(button, it, cornerRadius = null) } }
            else -> offered
        }
        openings[to] = StreamOpening(anchor, viewport)
    }

    /** Null for a page that was not opened just now but found on the back stack: it is simply there. */
    fun opening(route: StreamRoute): StreamOpening? = openings[route]

    fun dispose(route: StreamRoute) {
        openings.remove(route)
    }
}

/**
 * The streams page on its way out of the Play button, the episode or the card that was pressed, and
 * back into it, following the finger during a back gesture. It is the flight of a details card
 * between its poster and its place (see CinemaDetailsHost), with the same curves and timing.
 *
 * Only layers move: nothing is composed or laid out for it. [content] is told when the page has
 * arrived, as its results are too heavy to be built on the way.
 */
@Composable
internal fun StreamFlightHost(
    route: StreamRoute,
    flights: StreamFlights,
    navController: NuvioNavigator,
    content: @Composable (settled: () -> Boolean) -> Unit,
) {
    val transition = LocalNavAnimatedContentScope.current.transition
    val density = LocalDensity.current
    val opening = remember(route) { flights.opening(route) }
    val role = remember(route) {
        StreamFlightRole(
            arrives = opening?.hasOpened == false && transition.currentState != EnterExitState.Visible,
        )
    }
    val leaving = transition.targetState == EnterExitState.PostExit
    role.update(leaving, route, navController)
    val transitionOpen = transition.animateFloat(
        transitionSpec = {
            when {
                targetState != EnterExitState.PostExit -> tween(CardOpenMillis, easing = CardFlightEasing)
                // The finger moves the page itself.
                role.byGesture -> tween(CardCloseMillis, easing = CardGestureEasing)
                else -> tween(CardCloseMillis, easing = CardFlightEasing)
            }
        },
        label = "streamPageOpen",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> if (role.arrives) 0f else 1f
            EnterExitState.Visible -> 1f
            EnterExitState.PostExit -> if (role.closes) 0f else 1f
        }
    }
    val flight = remember(route, density) {
        StreamFlight(opening, density, role.arrives).also { it.transitionOpen = transitionOpen }
    }
    SideEffect { flight.transitionOpen = transitionOpen }
    val closing = leaving && role.closes

    LaunchedEffect(flight) {
        if (!role.arrives) return@LaunchedEffect
        opening?.hasOpened = true
        playCardOpening { flight.arrived = it }
    }
    // What was pressed disappears from its page while its picture is in the air.
    val source = flight.source
    LaunchedEffect(source) {
        if (source == null) return@LaunchedEffect
        withFrameNanos { }
        if (!source.lift()) flight.source = null
    }
    DisposableEffect(source) {
        onDispose { source?.land() }
    }
    LaunchedEffect(flight, closing) {
        if (closing) {
            flight.findSource(flights.viewport)
        } else {
            snapshotFlow { flight.open }.first { it >= 1f }
            flight.source = null
            opening?.source = null
        }
    }
    val settled = remember(flight, transition) {
        { flight.open >= 1f && transition.targetState == EnterExitState.Visible }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                flight.origin = it.positionInRoot()
                flight.page = it.size.toSize()
                // Turned since, so what was pressed is somewhere else now.
                flight.isMoved = opening?.viewport?.let { then -> then.width > then.height } != (it.size.width > it.size.height)
            }
            .drawBehind {
                val open = flight.open
                if (open < 1f) drawRect(Color.Black, alpha = BehindDim * backdropAlpha(open))
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val open = flight.open
                    if (open >= 1f || size.width <= 0f || size.height <= 0f) return@graphicsLayer
                    val bounds = flight.bounds(size)
                    val scale = max(bounds.width / size.width, bounds.height / size.height)
                    if (scale <= 0f) return@graphicsLayer
                    val cropLeft = (size.width - bounds.width / scale) / 2f
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = bounds.left - cropLeft * scale
                    translationY = bounds.top
                    shape = CinemaClip(
                        Rect(cropLeft, 0f, size.width - cropLeft, bounds.height / scale),
                        flight.cornerRadius() / scale,
                    )
                    clip = true
                    alpha = when {
                        // Uncovers the button or card itself as it lands on it.
                        flight.source == null -> (open / PosterSearchEnd).coerceIn(0f, 1f)
                        flight.pictureAlpha() >= 1f -> flight.outgrown(bounds)
                        else -> 1f
                    }
                }
                // Kept as one picture while it moves, instead of drawing it all at every new scale.
                .graphicsLayer {
                    if (flight.open < 1f || transition.targetState == EnterExitState.PostExit) {
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                },
        ) {
            content(settled)
        }
        source?.let { FlyingPicture(it, flight) }
    }
}

/** What a transition of the page means for its flight. Settled as the transition starts, and kept. */
private class StreamFlightRole(val arrives: Boolean) {
    private var wasLeaving = false
    var closes = false
        private set
    var byGesture = false
        private set

    fun update(leaving: Boolean, route: StreamRoute, navController: NuvioNavigator) {
        if (leaving && !wasLeaving) {
            val top = navController.currentRoute
            // Leaving from the top of the stack, it is held by a back gesture.
            byGesture = top == route
            // Under the player, or replaced by it, the page stays as it is.
            closes = byGesture || (top !is PlayerRoute && route !in navController.routes)
        }
        wasLeaving = leaving
    }
}

private class StreamFlight(
    private val opening: StreamOpening?,
    private val density: Density,
    arrives: Boolean,
) {
    lateinit var transitionOpen: State<Float>

    /** How far the page has opened by its own clock, which no slow frame makes it jump over. */
    var arrived by mutableFloatStateOf(if (arrives) 0f else 1f)

    /** 0 at what was pressed, 1 once the page fills the screen. */
    val open: Float get() = minOf(arrived, transitionOpen.value)

    var origin by mutableStateOf(Offset.Zero)
    var page by mutableStateOf(Size.Zero)
    var isMoved by mutableStateOf(false)
    var source by mutableStateOf(opening?.source?.takeIf { arrives && it.canLift })

    /** Eases in a picture that is found while the page already closes. */
    private var approach by mutableFloatStateOf(1f)

    fun bounds(page: Size): Rect {
        val settled = Rect(Offset.Zero, page)
        val start = source?.bounds ?: opening?.bounds?.takeIf { !isMoved }
        return flightBounds(start?.relativeTo(origin) ?: sink(page), settled, open)
    }

    /** Where the page comes from, or goes to, with nothing on screen it belongs to: as a card without a poster. */
    private fun sink(page: Size): Rect {
        val width = page.width * 0.86f
        val left = (page.width - width) / 2f
        val top = page.height * 0.10f
        return Rect(left, top, left + width, top + page.height * 0.86f)
    }

    fun cornerRadius(): Float = lerp(opening?.corner(density) ?: with(density) { LooseCorner.toPx() }, 0f, open)

    fun pictureAlpha(): Float = flyingPosterAlpha(open) * approach

    fun outgrown(bounds: Rect): Float {
        val size = source?.layer?.size ?: return 1f
        return posterOutgrown(bounds, size.width.toFloat(), size.height.toFloat())
    }

    /** Looks for what was pressed on the page that is just being shown again, which takes it some frames. */
    suspend fun findSource(viewport: Rect?) {
        // Still on its way out of what it now goes back into.
        if (source?.canLift == true) return
        source = null
        val key = opening?.key ?: return
        val near = opening.bounds ?: return
        if (viewport == null) return
        while (open > PosterSearchEnd) {
            withFrameNanos { }
            val found = PosterLiftRegistry.find(key, viewport, near, closing = null) ?: continue
            approach = 0f
            source = found
            animate(0f, 1f, animationSpec = tween(ApproachMillis, easing = LinearEasing)) { value, _ -> approach = value }
            return
        }
    }
}

/** What was pressed, as wide as the page is at all times and at its top, until the page has come through. */
@Composable
private fun FlyingPicture(source: PosterLiftSource, flight: StreamFlight) {
    val density = LocalDensity.current
    val width = with(density) { source.layer.size.width.toDp() }
    val height = with(density) { source.layer.size.height.toDp() }
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
            .requiredSize(width, height)
            .graphicsLayer {
                alpha = flight.pictureAlpha()
                if (alpha <= 0f || size.width <= 0f || size.height <= 0f) return@graphicsLayer
                val bounds = flight.bounds(flight.page)
                val scale = bounds.width / size.width
                if (scale <= 0f) return@graphicsLayer
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = bounds.left
                translationY = bounds.top
                shape = CinemaClip(Rect(0f, 0f, size.width, bounds.height / scale), flight.cornerRadius() / scale)
                clip = true
                // For the fade below to cut into the picture alone.
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val fade = Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black)
                onDrawBehind {
                    drawLiftedPoster(source)
                    val outgrown = flight.outgrown(flight.bounds(flight.page))
                    if (outgrown > 0f) drawRect(fade, alpha = outgrown, blendMode = BlendMode.DstOut)
                }
            },
    )
}

/** How dark the page below gets. */
private const val BehindDim = 0.6f

private const val ApproachMillis = 120

private val LooseCorner = 28.dp

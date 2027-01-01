package com.nuvio.app.features.cinema

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import com.nuvio.app.core.ui.PosterLiftSource
import com.nuvio.app.core.ui.drawLiftedPoster
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.NuvioNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sign

internal const val CardOpenMillis = 540
internal const val CardCloseMillis = 460

/** For the list to be built and the poster to be found in it, before a card let go of flies back. */
private const val LetGoGraceMillis = 500
internal val CardFlightEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/** Goes on from the speed the card is let go of with. */
private val LetGoEasing = CubicBezierEasing(0.2f, 0.2f, 0f, 1f)

/** The card follows the finger a little less at first, so that a short pull keeps it whole. */
internal val CardGestureEasing = Easing { it.pow(1.5f) }

/**
 * A details page as a card (Cinema Layout). The card grows out of the poster it was opened from,
 * floats over a blurred backdrop of its title with the neighbouring titles peeking in at both
 * sides, turns into the full screen page as it scrolls, and shrinks back into the poster of the
 * title it shows when it closes, following the finger during a back gesture.
 *
 * All of that motion only moves, scales and clips layers: nothing is recomposed or laid out again
 * for it. The real page is heavy, so it is built once the card has landed, over a light stand-in
 * that looks the same; swiping only ever moves stand-ins and the page just left.
 */
@Composable
internal fun CinemaDetailsHost(
    route: DetailRoute,
    session: CinemaSession,
    navController: NuvioNavigator,
    onBack: () -> Unit,
    page: @Composable (DetailRoute) -> Unit,
) {
    val flight = rememberCinemaFlight(route, session, navController)
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { flight.origin = it.positionInRoot() },
    ) {
        if (constraints.maxWidth <= 0 || constraints.maxHeight <= 0) return@BoxWithConstraints
        // Back in its poster: nothing is left to show, or to keep touches from the list.
        if (flight.hasLanded) return@BoxWithConstraints
        val density = LocalDensity.current
        val statusBar = session.statusBar(constraints.maxWidth, WindowInsets.statusBars.getTop(density))
        val metrics = remember(constraints.maxWidth, constraints.maxHeight, statusBar, density) {
            cinemaMetrics(constraints.maxWidth, constraints.maxHeight, statusBar, density.density)
        }
        CinemaCards(session, flight, metrics, onBack, page)
    }
}

@Composable
private fun CinemaCards(
    session: CinemaSession,
    flight: CinemaFlight,
    metrics: CinemaMetrics,
    onBack: () -> Unit,
    page: @Composable (DetailRoute) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val currentOnBack by rememberUpdatedState(onBack)
    val items = session.items
    // The session outlives the page and knows its place; a saved one could be of another deck.
    val pager = remember(session) { PagerState(currentPage = session.page) { session.items.size } }
    val overscan = with(density) { metrics.overscan.toDp() }
    val card = remember(session, density) {
        CinemaCardState(
            scope = scope,
            density = density.density,
            metrics = metrics,
            overscanBottom = overscan,
            startsFullScreen = session.isFullScreen,
            onDismiss = {
                session.isLetGo = true
                currentOnBack()
            },
        )
    }
    SideEffect {
        card.metrics = metrics
        card.overscanBottom = overscan
        flight.metrics = metrics
        flight.card = card
    }
    LaunchedEffect(card) {
        launch { card.follow() }
        launch { card.settle() }
        snapshotFlow { card.isFullScreen }.collect { session.isFullScreen = it }
    }

    // The neighbours and the real page are built one after the other as the card lands, never while
    // something moves that they could hold up.
    var landed by remember { mutableStateOf(session.hasOpened) }
    var neighboursBuilt by remember { mutableIntStateOf(if (session.hasOpened) 2 else 0) }
    val neighboursIn = remember { Animatable(if (session.hasOpened) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (landed) return@LaunchedEffect
        MetaDetailsRepository.load(session.route.type, session.route.id)
        snapshotFlow { flight.open.value }.first { it >= 0.9f }
        if (session.items.size > 1) {
            repeat(2) {
                neighboursBuilt++
                withFrameNanos { }
            }
            neighboursIn.animateTo(1f, tween(NeighboursInMillis, easing = LinearOutSlowInEasing))
        } else {
            neighboursBuilt = 2
            neighboursIn.snapTo(1f)
        }
        snapshotFlow { flight.open.value }.first { it >= 1f }
        withFrameNanos { }
        session.hasOpened = true
        landed = true
    }

    val settledPage = pager.settledPage.coerceIn(items.indices)
    // The real page follows once the swiping has come to rest, so that flicking on is never held up.
    var livePage by remember(session) { mutableIntStateOf(session.page) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage to pager.isScrollInProgress }.collectLatest { (page, isScrolling) ->
            if (isScrolling || page == livePage) return@collectLatest
            delay(PageRestMillis)
            livePage = page
        }
    }
    LaunchedEffect(settledPage) {
        val swiped = session.page != settledPage
        session.page = settledPage
        if (swiped) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        delay(NeighbourPrefetchDelayMillis)
        for (index in intArrayOf(settledPage + 1, settledPage - 1)) {
            if (index !in session.items.indices) continue
            val neighbour = session.resolveRoute(index)
            MetaDetailsRepository.prefetch(session.items[index].preview.copy(id = neighbour.id))
        }
    }
    LaunchedEffect(session, flight.isLeaving) {
        if (flight.isLeaving) return@LaunchedEffect
        // A card returned to waits for its own lists, which may still be looking for the title of
        // the card closing on top of it.
        repeat(2) { withFrameNanos { } }
        snapshotFlow { pager.currentPage }.collect { page ->
            session.items.getOrNull(page)?.let { CinemaReturnTarget.set(session, session.deck.source, it.posterKey) }
        }
    }
    DisposableEffect(session) {
        onDispose { CinemaReturnTarget.clear(session) }
    }
    val newcomer = remember { CinemaNewcomer() }
    LaunchedEffect(session, pager) { session.followFeed(pager, newcomer) }
    LaunchedEffect(session, pager, card) {
        snapshotFlow { session.reopenings }.drop(1).collect {
            try {
                card.collapse()
                pager.animateScrollToPage(session.deck.initialIndex)
            } catch (_: CancellationException) {
                // Only a finger that took over, unless the cards are gone.
                currentCoroutineContext().ensureActive()
            }
        }
    }
    LaunchedEffect(flight.isClosing) {
        if (!flight.isClosing) return@LaunchedEffect
        val posterKey = items[pager.currentPage.coerceIn(items.indices)].posterKey
        if (flight.isLetGo) flight.flyBack(posterKey) else flight.findPoster(posterKey)
    }

    // Only a card can be swiped; the full screen page keeps its horizontal gestures to itself.
    val swipeable by remember(card) { derivedStateOf { card.expansion < 0.01f && card.pull < 1f && !card.overlayOpen } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(card) {
                detectTapGestures { tap ->
                    if (card.expansion == 0f && !card.overlayOpen && tap.y < card.metrics.top) currentOnBack()
                }
            },
    ) {
        CinemaBackdrop(
            items = items,
            position = { pager.currentPage + pager.currentPageOffsetFraction },
            alpha = {
                val open = flight.open.value
                // Nothing of it shows around a full screen page.
                if (open >= 1f && card.expansion >= 1f) 0f else backdropAlpha(open)
            },
            modifier = Modifier.fillMaxSize(),
        )
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = with(density) { ((metrics.width - metrics.step) / 2).toDp() },
            ),
            pageSize = with(density) { PageSize.Fixed(metrics.step.toDp()) },
            verticalAlignment = Alignment.Top,
            userScrollEnabled = swipeable && landed && !flight.isLeaving,
            flingBehavior = PagerDefaults.flingBehavior(
                state = pager,
                snapAnimationSpec = spring(Spring.DampingRatioNoBouncy, stiffness = 320f, visibilityThreshold = 0.5f),
                snapPositionalThreshold = 0.35f,
            ),
            // The current list, as the page count is: the pager may ask before this is composed again.
            key = { session.items[it].posterKey },
        ) { index ->
            // Laid out as wide as the screen in a slot as wide as a card, and scaled down to it.
            Box(
                Modifier
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(metrics.width, metrics.pageHeight))
                        layout(metrics.step, metrics.height) {
                            placeable.place((metrics.step - metrics.width) / 2, 0)
                        }
                    }
                    .cinemaCard(index, pager, flight, card, neighboursIn, newcomer, rtl),
            ) {
                if (index == settledPage || neighboursBuilt >= (if (index > settledPage) 1 else 2)) {
                    CompositionLocalProvider(LocalCinemaCard provides card) {
                        CinemaPage(
                            item = session.items[index],
                            index = index,
                            session = session,
                            card = card,
                            flight = flight,
                            live = landed && index == livePage,
                            isOpen = index == settledPage,
                            onSelect = { if (!card.overlayOpen) scope.launch { pager.animateScrollToPage(index) } },
                            page = page,
                        )
                    }
                    CinemaCardEdge(card, flight, metrics)
                }
            }
        }
        flight.poster?.let { CinemaFlyingPoster(it, flight) }
    }
}

/** The card that joined the deck right beside the open one, which comes in rather than popping up. */
private class CinemaNewcomer {
    private var index by mutableIntStateOf(-1)
    private val reveal = Animatable(1f)

    fun revealOf(index: Int): Float = if (index == this.index) reveal.value else 1f

    suspend fun expect(index: Int) {
        reveal.snapTo(0f)
        this.index = index
    }

    suspend fun comeIn() {
        reveal.animateTo(1f, spring(Spring.DampingRatioNoBouncy, stiffness = 260f))
    }
}

/**
 * Adds the titles the list loads to the deck, and has it load its next page while the end is still
 * some swipes away, as scrolling the list itself does.
 */
private suspend fun CinemaSession.followFeed(pager: PagerState, newcomer: CinemaNewcomer) {
    val feed = deck.feed ?: return
    coroutineScope {
        combine(
            feed.state.distinctUntilChanged(),
            snapshotFlow { items.lastIndex - pager.settledPage },
        ) { state, cardsAhead -> state to cardsAhead }
            .collect { (state, cardsAhead) ->
                val grown = items.grownTo(state.titles) ?: return@collect
                if (grown.size > items.size) {
                    val first = items.size
                    if (pager.currentPage == first - 1) newcomer.expect(first)
                    items = grown
                    launch { newcomer.comeIn() }
                }
                if (state.nextPage != null && cardsAhead < LoadMoreCardsAhead) feed.loadMore()
            }
    }
}

/** Puts a page where its card is right now. */
private fun Modifier.cinemaCard(
    index: Int,
    pager: PagerState,
    flight: CinemaFlight,
    card: CinemaCardState,
    neighboursIn: Animatable<Float, *>,
    newcomer: CinemaNewcomer,
    rtl: Boolean,
): Modifier = graphicsLayer {
    val metrics = card.metrics
    val open = flight.open.value
    val distance = ((index - pager.currentPage) - pager.currentPageOffsetFraction) * (if (rtl) -1f else 1f)
    var bounds: Rect
    val radius: Float
    if (index == pager.currentPage) {
        bounds = metrics.neighbourBounds(flight.bounds(), distance)
        radius = flight.cornerRadius()
        alpha = when {
            flight.poster == null -> (open / PosterSearchEnd).coerceIn(0f, 1f)
            flight.poster?.isHero == true -> cardUnderHeroAlpha(open)
            // Hidden while the poster covers all of it, as its corners would show a dark rim.
            flight.posterAlpha() >= 1f -> flight.posterOutgrown(bounds)
            else -> 1f
        }
    } else {
        // Out of the way of a card that opens, fills the screen or is pulled down.
        val reveal = neighboursIn.value * newcomer.revealOf(index) * neighbourReveal(open) * (1f - card.expansion * 1.7f).coerceAtLeast(0f) *
            (1f - card.pull / (metrics.height * 0.3f)).coerceIn(0f, 1f)
        bounds = metrics.neighbourBounds(metrics.cardBounds(expansion = 0f), distance)
        bounds = bounds.translate(sign(distance) * (1f - reveal) * metrics.inset * 1.3f, 0f)
        radius = metrics.corner
        alpha = reveal
    }
    // By its width at rest; only on its way to a poster can a card be too tall for that.
    val scale = max(bounds.width / metrics.width, bounds.height / metrics.pageHeight)
    val cropLeft = if (scale > 0f) (metrics.width - bounds.width / scale) / 2f else 0f
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = bounds.left - cropLeft * scale
    translationY = bounds.top
    if (scale > 0f && (radius > 0f || scale < 1f)) {
        shape = CinemaClip(Rect(cropLeft, 0f, metrics.width - cropLeft, bounds.height / scale), radius / scale)
        clip = true
    } else {
        shape = RectangleShape
        clip = false
    }
}

/** One card: a stand-in made of what the list knows about the title, and over it the real page once it is [live]. */
@Composable
private fun CinemaPage(
    item: CinemaItem,
    index: Int,
    session: CinemaSession,
    card: CinemaCardState,
    flight: CinemaFlight,
    live: Boolean,
    isOpen: Boolean,
    onSelect: () -> Unit,
    page: @Composable (DetailRoute) -> Unit,
) {
    val route by produceState(session.knownRoute(index), session, index, live) {
        if (live && value == null) value = session.resolveRoute(index)
    }
    val pageRoute = route.takeIf { live }
    // Before the page is built, which looks the title up there.
    remember(pageRoute) {
        if (pageRoute != null) MetaDetailsRepository.rememberListed(item.preview.copy(id = pageRoute.id))
        pageRoute
    }
    LaunchedEffect(pageRoute) {
        // Not left to the page, which would wait for the title before it to finish loading.
        if (pageRoute != null) MetaDetailsRepository.load(pageRoute.type, pageRoute.id)
    }
    CinemaCardPreview(
        preview = item.preview,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // The page fades in over it by itself.
                alpha = if (live && card.isPageShown) 0f else 1f
                // Kept as one picture while the card moves, instead of drawing it all at every new scale.
                compositingStrategy = if (!live || flight.open.value < 1f) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
            },
    )
    if (pageRoute != null) {
        Box(Modifier.fillMaxSize().nestedScroll(card.pullConnection)) {
            page(pageRoute)
        }
    }
    if (!isOpen) {
        // A neighbour is one button.
        Box(
            Modifier.fillMaxSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSelect,
            ),
        )
    }
}

/** A hairline that sets the card off from its backdrop. In a layer of its own, so fading it redraws nothing else. */
@Composable
private fun CinemaCardEdge(card: CinemaCardState, flight: CinemaFlight, metrics: CinemaMetrics) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = ((1f - card.expansion * 4f) * neighbourReveal(flight.open.value)).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .drawBehind {
                val stroke = 1.dp.toPx() / metrics.cardScale
                val radius = metrics.corner / metrics.cardScale
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.14f),
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    // Past the bottom of the screen, where the card has no edge.
                    size = Size(size.width - stroke, size.height + radius * 2f),
                    cornerRadius = CornerRadius(radius - stroke / 2f),
                    style = Stroke(stroke),
                )
            },
    )
}

/**
 * The poster itself on its way between the list and the card. It is as wide as the card at all
 * times and stays at its top, which is where the page shows the artwork it dissolves into.
 */
@Composable
private fun CinemaFlyingPoster(poster: PosterLiftSource, flight: CinemaFlight) {
    val density = LocalDensity.current
    val width = with(density) { poster.layer.size.width.toDp() }
    val height = with(density) { poster.layer.size.height.toDp() }
    val surface = MaterialTheme.colorScheme.surface
    Box(
        Modifier
            .fillMaxSize()
            .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
            .requiredSize(width, height)
            .graphicsLayer {
                alpha = flight.posterAlpha()
                if (alpha <= 0f || size.width <= 0f || size.height <= 0f) return@graphicsLayer
                val bounds = flight.bounds()
                val scale = bounds.width / size.width
                if (scale <= 0f) return@graphicsLayer
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = bounds.left
                translationY = bounds.top
                shape = CinemaClip(Rect(0f, 0f, size.width, bounds.height / scale), flight.cornerRadius() / scale)
                clip = true
                // For the fade below to cut into the poster alone.
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val fade = Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1f to Color.Black,
                )
                onDrawBehind {
                    val outgrown = flight.posterOutgrown(flight.bounds())
                    // A poster without artwork is drawn on nothing. A hero has the page behind it.
                    if (outgrown < 1f && !poster.isHero) drawRect(surface, alpha = 1f - outgrown)
                    drawLiftedPoster(poster)
                    if (outgrown > 0f) drawRect(fade, alpha = outgrown, blendMode = BlendMode.DstOut)
                }
            },
    )
}

/** The way of a card between its poster and its place on screen. */
private class CinemaFlight(
    private val session: CinemaSession,
    private val density: Density,
    poster: PosterLiftSource?,
    arrives: Boolean,
) {
    /** What the page's transition makes of [open]. */
    lateinit var transitionOpen: State<Float>

    /** 0 at the poster, 1 once the card is open. */
    val open: State<Float> = object : State<Float> {
        override val value: Float get() = if (isLetGo) letGoOpen else minOf(arrived, transitionOpen.value)
    }

    /** How far the card has opened by the clock of [arrive]. The transition takes over from there. */
    private var arrived by mutableFloatStateOf(if (arrives) 0f else 1f)

    /** Closing after a pull, which [flyBack] moves the card for. */
    var isLetGo by mutableStateOf(false)
    private var letGoOpen by mutableFloatStateOf(1f)

    /** True once a card that was let go of is all the way back. */
    var hasLanded by mutableStateOf(false)
        private set

    /** On its way out, to the poster or under another page. */
    var isLeaving by mutableStateOf(false)
    var isClosing by mutableStateOf(false)

    /** Position of the host in the root, which posters are measured in. */
    var origin by mutableStateOf(Offset.Zero)
    var poster by mutableStateOf(poster)
    var metrics by mutableStateOf<CinemaMetrics?>(null)
    var card by mutableStateOf<CinemaCardState?>(null)

    /** Eases the card over to a poster that is found while it already closes. */
    private var approach by mutableFloatStateOf(1f)

    /** Where the open title's card is right now, in the host. */
    fun bounds(): Rect {
        val card = card ?: return Rect.Zero
        val metrics = card.metrics
        val settled = metrics.cardBounds(card.expansion, card.pull)
        val progress = open.value
        if (progress >= 1f) return settled
        val sink = metrics.sinkBounds(settled)
        val end = poster?.bounds?.relativeTo(origin) ?: return flightBounds(sink, settled, progress)
        return flightBounds(if (approach < 1f) lerp(sink, end, approach) else end, settled, progress)
    }

    /** A poster found late comes in instead of popping up. */
    fun posterAlpha(): Float = flyingPosterAlpha(open.value) * approach

    /** See [com.nuvio.app.features.cinema.posterOutgrown]. */
    fun posterOutgrown(bounds: Rect): Float {
        val size = poster?.layer?.size ?: return 1f
        return posterOutgrown(bounds, size.width.toFloat(), size.height.toFloat())
    }

    fun cornerRadius(): Float {
        val card = card ?: return 0f
        val settled = card.metrics.corner * (1f - card.expansion)
        val progress = open.value
        val posterCorner = session.anchorCorner
        if (progress >= 1f || poster == null || posterCorner == null) return settled
        return lerp(settled, lerp(with(density) { posterCorner.toPx() }, settled, progress), approach)
    }

    /** Opens the card. */
    suspend fun arrive() {
        if (arrived < 1f) playCardOpening { arrived = it }
    }

    /**
     * Takes a card that was let go of back to its poster. The list takes a moment to be built when
     * the finger lifts, and a transition's clock runs on meanwhile: the card would be gone before
     * its poster is there. So it stays where it is until then, and no slow frame cuts its way short.
     */
    suspend fun flyBack(posterKey: String) = coroutineScope {
        val search = launch { findPoster(posterKey) }
        var frames = 0
        do withFrameNanos { } while (poster == null && search.isActive && ++frames < LetGoSearchFrames)
        var last = withFrameNanos { it }
        var played = 0f
        while (played < CardCloseMillis) {
            withFrameNanos { now ->
                played += ((now - last) / 1e6f).coerceIn(0f, LongestFrameMillis)
                last = now
                letGoOpen = 1f - LetGoEasing.transform((played / CardCloseMillis).coerceAtMost(1f))
            }
        }
        // The poster in the list shows again before its picture goes.
        poster?.land()
        withFrameNanos { }
        poster = null
        hasLanded = true
    }

    /**
     * Looks for the poster of [posterKey] in the list that is just being shown again. It takes the
     * list a few frames to be there, or more if it has to load first; the search goes on for as
     * long as the card is still whole.
     */
    suspend fun findPoster(posterKey: String) {
        // Still on its way out of the poster it now goes back into.
        if (poster?.canLift == true) return
        poster = null
        // Not opened from a poster, so there is no list to go back to.
        val near = session.anchorBounds ?: return
        val isOpenedTitle = posterKey == session.deck.items[session.deck.initialIndex].posterKey
        while (open.value > PosterSearchEnd) {
            withFrameNanos { }
            val metrics = metrics ?: return
            val viewport = Rect(origin, Size(metrics.width.toFloat(), metrics.height.toFloat()))
            val found = if (isOpenedTitle) {
                // Its poster was on screen when it was clicked, however little of it.
                PosterLiftRegistry.find(posterKey, viewport, near, closing = card, minVisible = 0.02f)
            } else {
                PosterLiftRegistry.find(posterKey, viewport, near, closing = card)
            }
            if (found != null) {
                if (open.value >= 1f) {
                    // The card has not left yet, so it can go straight there.
                    poster = found
                    return
                }
                approach = 0f
                poster = found
                animate(0f, 1f, animationSpec = tween(PosterApproachMillis, easing = LinearEasing)) { value, _ ->
                    approach = value
                }
                return
            }
        }
    }

    private companion object {
        const val PosterApproachMillis = 120

        /** How long a card that was let go of waits for its poster before it leaves without one. */
        const val LetGoSearchFrames = 20
    }
}

/** A frame that took longer than this only moves the card as far as this. */
private const val LongestFrameMillis = 34f

/**
 * Plays the opening of a card, [onOpen] from 0 to 1. Building a page can hold up the first frames,
 * over which the transition's clock runs on and the card would jump; here a slow frame only moves
 * it a little.
 */
internal suspend fun playCardOpening(onOpen: (Float) -> Unit) {
    val durationScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    if (durationScale <= 0f) {
        onOpen(1f)
        return
    }
    var last = withFrameNanos { it }
    var played = 0f
    while (played < CardOpenMillis) {
        withFrameNanos { now ->
            played += ((now - last) / 1e6f).coerceIn(0f, LongestFrameMillis) / durationScale
            last = now
            onOpen(CardFlightEasing.transform((played / CardOpenMillis).coerceAtMost(1f)))
        }
    }
}

/** What a transition of the page means for its card. Settled as the transition starts, and kept. */
private class CinemaFlightRole(val arrives: Boolean) {
    private var wasLeaving = false
    var closes = false
        private set
    var byGesture = false
        private set

    fun update(leaving: Boolean, onTop: Boolean, onStack: Boolean) {
        if (leaving && !wasLeaving) {
            // Under another page the card stays open. A page leaving from the top of the stack is
            // held by a back gesture, which only takes it off once it is let go.
            closes = onTop || !onStack
            byGesture = onTop
        }
        wasLeaving = leaving
    }
}

@Composable
private fun rememberCinemaFlight(
    route: DetailRoute,
    session: CinemaSession,
    navController: NuvioNavigator,
): CinemaFlight {
    val transition = LocalNavAnimatedContentScope.current.transition
    val density = LocalDensity.current
    val role = remember(session) { CinemaFlightRole(arrives = !session.hasOpened) }
    // The same title can be on the stack a second time, further down.
    val copies = remember(session) { navController.routes.count { it == route } }
    val leaving = transition.targetState == EnterExitState.PostExit
    role.update(
        leaving = leaving,
        onTop = navController.currentRoute == route,
        onStack = navController.routes.count { it == route } >= copies,
    )
    val open = transition.animateFloat(
        transitionSpec = {
            when {
                targetState != EnterExitState.PostExit -> tween(CardOpenMillis, easing = CardFlightEasing)
                // The finger moves the card itself.
                role.byGesture -> tween(CardCloseMillis, easing = CardGestureEasing)
                // The card moves by its own clock; this only keeps the page until it is back.
                session.isLetGo -> tween(CardCloseMillis + LetGoGraceMillis, easing = LinearEasing)
                else -> tween(CardCloseMillis, easing = CardFlightEasing)
            }
        },
        label = "cinemaCardOpen",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> if (role.arrives) 0f else 1f
            EnterExitState.Visible -> 1f
            EnterExitState.PostExit -> if (role.closes) 0f else 1f
        }
    }
    val flight = remember(session, density) {
        CinemaFlight(
            session = session,
            density = density,
            poster = session.openingSource?.takeIf { role.arrives && it.canLift },
            arrives = role.arrives && transition.currentState != EnterExitState.Visible,
        ).also { it.transitionOpen = open }
    }
    SideEffect {
        flight.transitionOpen = open
        flight.isLeaving = leaving
        flight.isClosing = leaving && role.closes
        flight.isLetGo = flight.isClosing && session.isLetGo && !role.byGesture
    }

    LaunchedEffect(flight) { flight.arrive() }

    // The poster in the list disappears while its picture is in the air.
    val poster = flight.poster
    LaunchedEffect(poster) {
        if (poster == null) return@LaunchedEffect
        withFrameNanos { }
        // Gone in the meantime, with its picture.
        if (!poster.lift()) flight.poster = null
    }
    DisposableEffect(poster) {
        val isHero = poster?.isHero == true
        if (isHero) PosterLiftRegistry.isHeroInFlight = true
        onDispose {
            poster?.land()
            if (isHero) PosterLiftRegistry.isHeroInFlight = false
        }
    }
    LaunchedEffect(transition.targetState) {
        if (transition.targetState != EnterExitState.Visible) return@LaunchedEffect
        // By the card itself: a cancelled back gesture never makes Visible the current state again.
        snapshotFlow { flight.open.value }.first { it >= 1f }
        flight.poster = null
        session.releaseOpeningSource()
    }
    return flight
}

internal class CinemaClip(private val bounds: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(bounds, CornerRadius(radius)))
}

private const val NeighboursInMillis = 260

/** How long a card has to be at rest before its real page is built. */
private const val PageRestMillis = 120L

/** Below this a closing card without a poster fades out, and stops looking for one. */
internal const val PosterSearchEnd = 0.45f

private const val NeighbourPrefetchDelayMillis = 350L

/** Load the list's next page while fewer cards than this are left ahead. */
private const val LoadMoreCardsAhead = 8

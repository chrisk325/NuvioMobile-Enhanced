package com.nuvio.app.features.player

import com.nuvio.app.core.ui.NuvioMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.features.player.seekpreview.SeekPreviewController
import com.nuvio.app.features.player.seekpreview.SeekPreviewOverlay
import com.nuvio.app.features.streams.StreamBadge
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** What the Cinematic controls can do. Every action is the one the other layouts call. */
internal class CinematicPlayerActions(
    val togglePlayback: () -> Unit,
    val seekBack: () -> Unit,
    val seekForward: () -> Unit,
    val scrubChange: (Long) -> Unit,
    val scrubFinished: (Long) -> Unit,
    val back: () -> Unit,
    val lock: () -> Unit,
    val subtitles: (() -> Unit)?,
    val audio: (() -> Unit)?,
    val sources: (() -> Unit)?,
    val episodes: (() -> Unit)?,
    val chapters: (() -> Unit)?,
    val nextEpisode: (() -> Unit)?,
    val setSpeed: ((Float) -> Unit)?,
    val resize: () -> Unit,
    val streamInfo: () -> Unit,
    val party: (() -> Unit)?,
    val switchEngine: (() -> Unit)?,
    val external: (() -> Unit)?,
    val discTitles: (() -> Unit)?,
    val liveChannels: (() -> Unit)?,
    val quality: (() -> Unit)?,
    val nightMode: (() -> Unit)?,
    val videoSettings: (() -> Unit)?,
    val submitIntro: (() -> Unit)?,
    val info: (() -> Unit)?,
    val rate: (() -> Unit)?,
    val cast: (() -> Unit)?,
    val pictureInPicture: (() -> Unit)?,
    val orientation: (() -> Unit)?,
    val interaction: () -> Unit,
)

/**
 * Where playback is, read only by what shows it. Passing the times down as values would recompose
 * every button, glass included, four times a second.
 */
@Stable
internal class CinematicClock(
    private val snapshot: () -> PlayerPlaybackSnapshot,
    private val scrubbedMs: () -> Long?,
) {
    /** The time shown: the finger's while scrubbing, else the video's. */
    val positionMs: Long get() = scrubbedMs() ?: snapshot().positionMs

    fun progress(durationMs: Long): Float =
        if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    fun played(durationMs: Long): Float =
        if (durationMs > 0) snapshot().positionMs.coerceIn(0L, durationMs).toFloat() / durationMs else 0f

    fun buffered(durationMs: Long): Float {
        if (durationMs <= 0) return 0f
        val now = snapshot()
        return now.bufferedPositionMs.coerceIn(now.positionMs.coerceIn(0L, durationMs), durationMs).toFloat() / durationMs
    }
}

/** Which Cinematic menu is open; its round button is drawn lit. */
internal enum class CinematicMenu { Subtitles, Audio, More }

/**
 * The Nuvio TV Cinema player, for touch: the title and round buttons sit above a thick, quiet time
 * line whose white head carries the elapsed time; menus open above their button in frosted glass.
 * Touch adds what a remote does not need: back and lock at the top, and a play/pause button.
 */
@Composable
internal fun CinematicPlayerControls(
    title: String,
    titleLogo: String?,
    showTitleLogo: Boolean,
    providerName: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    releaseInfo: String?,
    badges: List<StreamBadge>,
    playbackSnapshot: PlayerPlaybackSnapshot,
    clock: CinematicClock,
    chapters: List<PlayerChapter>,
    resizeMode: PlayerResizeMode,
    metrics: PlayerLayoutMetrics,
    sideMargin: Dp,
    showPlaybackControls: Boolean,
    showSkipButtons: Boolean,
    skipBackwardSeconds: Int,
    skipForwardSeconds: Int,
    isCasting: Boolean,
    isPortraitPlayback: Boolean,
    partyActive: Boolean,
    nightModeEnabled: Boolean,
    qualityLabel: String?,
    userRating: Int?,
    openMenu: CinematicMenu?,
    onMoreMenuOpenChange: (Boolean) -> Unit,
    onMenuAnchorChange: (CinematicMenuAnchor) -> Unit,
    parentalWarnings: List<ParentalWarning>,
    showParentalGuide: Boolean,
    onParentalGuideAnimationComplete: () -> Unit,
    actions: CinematicPlayerActions,
    seekPreview: SeekPreviewController?,
    onTimelineTouchChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var scrubbing by remember { mutableStateOf(false) }
    val paused = !playbackSnapshot.isPlaying && !playbackSnapshot.isLoading
    val isLive = playbackSnapshot.durationMs <= 0L && !playbackSnapshot.isLoading

    // The menus close with the controls.
    LaunchedEffect(showPlaybackControls) {
        if (!showPlaybackControls && openMenu == CinematicMenu.More) onMoreMenuOpenChange(false)
    }

    // Info, InSight and Continue Watching open under the time line; they hold the controls on screen.
    val trays = LocalCinematicTrays.current
    var openTray by remember { mutableStateOf<CinematicTray?>(null) }
    LaunchedEffect(showPlaybackControls, openMenu) {
        if (!showPlaybackControls || openMenu != null) openTray = null
    }
    val latestTrays by rememberUpdatedState(trays)
    LaunchedEffect(openTray) { latestTrays?.onTrayOpenChange(openTray != null) }
    DisposableEffect(Unit) { onDispose { latestTrays?.onTrayOpenChange(false) } }
    val trayOpen = openTray != null && !isLive

    // Who is in the scene, from the moment the video is paused; the pause screen shows the same cards.
    val sceneCast = LocalCinematicSceneCast.current
    val sceneCastVisible = sceneCast != null && !sceneCast.state.isEmpty && showPlaybackControls &&
        paused && !isLive && !playbackSnapshot.isEnded && !scrubbing && openMenu == null && !trayOpen
    val sceneCastMargin = maxOf(sideMargin, cinematicSceneCastCutoutPadding())
    val topBarHeight = playerToolbarTopInsets(metrics).asPaddingValues().calculateTopPadding() + CinematicTokens.TopButtonSize

    var boxBottomPx by remember { mutableStateOf(0f) }
    var anchor by remember { mutableStateOf(CinematicMenuAnchor()) }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { boxBottomPx = it.positionInRoot().y + it.size.height },
    ) {
        val rowWidth = maxWidth - sideMargin * 2
        val sceneCastPlace = cinematicSceneCastPlace(
            screenWidth = maxWidth,
            screenHeight = maxHeight,
            margin = sceneCastMargin,
            topBarHeight = topBarHeight,
            bottomLift = anchor.lift,
            skipReach = if (showSkipButtons && !isLive) metrics.centerGap + CinematicSkipButtonSize else 0.dp,
        )
        // The opened card needs the room of the button to skip forward.
        val sceneCastCoversSkip = sceneCastVisible && sceneCastPlace?.compact == true && sceneCastPlace.beside &&
            sceneCast?.selection?.cardOpen == true
        val sceneCastWidth = if (sceneCastCoversSkip) sceneCastPlace?.openWidth else sceneCastPlace?.width
        // Only a shade at the bottom, deeper than the other layouts, as on TV; a faint one at the top
        // keeps the touch-only buttons there readable.
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(243.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))),
        )

        ParentalGuideOverlay(
            warnings = parentalWarnings,
            isVisible = showParentalGuide,
            onAnimationComplete = onParentalGuideAnimationComplete,
            contentPadding = PaddingValues(horizontal = sideMargin, vertical = metrics.verticalPadding),
            modifier = Modifier.align(Alignment.TopStart),
        )

        if (!showPlaybackControls) return@BoxWithConstraints

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            // Touch only: back on the left, lock and the device buttons on the right.
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .windowInsetsPadding(playerToolbarTopInsets(metrics))
                    .padding(horizontal = sideMargin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CinematicRoundButton(
                    icon = CinematicGlyphs.Back,
                    label = stringResource(Res.string.compose_player_close),
                    onClick = actions.back,
                    size = CinematicTokens.TopButtonSize,
                )
                Spacer(Modifier.weight(1f))
                actions.cast?.let {
                    CinematicRoundButton(
                        icon = if (isCasting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                        label = stringResource(Res.string.player_cast),
                        onClick = it,
                        size = CinematicTokens.TopButtonSize,
                        open = isCasting,
                    )
                }
                actions.pictureInPicture?.let {
                    CinematicRoundButton(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        label = stringResource(Res.string.compose_player_picture_in_picture),
                        onClick = it,
                        size = CinematicTokens.TopButtonSize,
                    )
                }
                actions.orientation?.let {
                    CinematicRoundButton(
                        icon = Icons.Rounded.Tv,
                        label = stringResource(
                            if (isPortraitPlayback) Res.string.player_action_rotate_landscape else Res.string.player_action_rotate_portrait,
                        ),
                        onClick = it,
                        size = CinematicTokens.TopButtonSize,
                    )
                }
                CinematicRoundButton(
                    icon = CinematicGlyphs.Lock,
                    label = stringResource(Res.string.compose_player_lock_controls),
                    onClick = actions.lock,
                    size = CinematicTokens.TopButtonSize,
                )
            }

            // The play and pause button, with the skips either side.
            AnimatedVisibility(
                visible = !trayOpen,
                enter = fadeIn(NuvioMotion.quick()),
                exit = fadeOut(NuvioMotion.exit()),
                modifier = Modifier.align(Alignment.Center).padding(bottom = 24.dp),
            ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(metrics.centerGap),
            ) {
                if (showSkipButtons && !isLive) {
                    CinematicSkipButton(seconds = skipBackwardSeconds, forward = false) {
                        actions.interaction()
                        actions.seekBack()
                    }
                }
                CinematicPlayPauseButton(
                    isPlaying = playbackSnapshot.isPlaying,
                    isBuffering = playbackSnapshot.isLoading,
                    onClick = {
                        actions.interaction()
                        actions.togglePlayback()
                    },
                )
                if (showSkipButtons && !isLive) {
                    val skipAlpha by animateFloatAsState(
                        if (sceneCastCoversSkip) 0f else 1f,
                        NuvioMotion.standard(),
                        label = "cinematicSkipForward",
                    )
                    Box(Modifier.graphicsLayer { alpha = skipAlpha }) {
                        CinematicSkipButton(seconds = skipForwardSeconds, forward = true) {
                            if (!sceneCastCoversSkip) {
                                actions.interaction()
                                actions.seekForward()
                            }
                        }
                    }
                }
            }
            }

            if (sceneCast != null && sceneCastPlace != null) {
                CinematicSceneCast(
                    content = sceneCast,
                    visible = sceneCastVisible,
                    place = sceneCastPlace,
                    onInteraction = actions.interaction,
                    modifier = if (sceneCastPlace.beside) {
                        Modifier.align(Alignment.BottomEnd).padding(end = sceneCastMargin, bottom = anchor.lift)
                    } else {
                        Modifier.align(Alignment.TopCenter).padding(top = topBarHeight + CinematicSceneCastGap)
                    },
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(playerTimelineBottomInsets(metrics))
                    .padding(horizontal = sideMargin),
            ) {
                val titleAlpha by animateFloatAsState(
                    targetValue = if (scrubbing) 0f else 1f,
                    animationSpec = NuvioMotion.standard(),
                    label = "cinematicTitle",
                )
                AnimatedVisibility(
                    visible = !trayOpen,
                    enter = expandVertically(NuvioMotion.standard(), expandFrom = Alignment.Bottom) + fadeIn(NuvioMotion.standard()),
                    exit = shrinkVertically(NuvioMotion.exit(NuvioMotion.StandardMillis), shrinkTowards = Alignment.Bottom) + fadeOut(NuvioMotion.exit()),
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CinematicTitle(
                        title = title,
                        titleLogo = titleLogo,
                        showTitleLogo = showTitleLogo,
                        providerName = providerName,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        episodeTitle = episodeTitle,
                        releaseInfo = releaseInfo,
                        badges = badges,
                        playbackSpeed = playbackSnapshot.playbackSpeed,
                        isHdr = playbackSnapshot.isHdrVideo,
                        modifier = Modifier
                            .padding(start = 3.dp)
                            .weight(1f)
                            .then(
                                // A long line of details ends before the cards.
                                if (sceneCastVisible && sceneCastPlace?.beside == true && sceneCastWidth != null) {
                                    val room = (rowWidth - sceneCastWidth - (sceneCastMargin - sideMargin) - 16.dp).coerceAtLeast(120.dp)
                                    Modifier.wrapContentWidth(Alignment.Start).widthIn(max = room)
                                } else {
                                    Modifier
                                },
                            )
                            .graphicsLayer { alpha = titleAlpha },
                    )
                    RoundButtons(
                        actions = actions,
                        open = openMenu,
                        onMore = { onMoreMenuOpenChange(openMenu != CinematicMenu.More) },
                        modifier = Modifier
                            .graphicsLayer { alpha = if (scrubbing) titleAlpha else 1f }
                            .onGloballyPositioned { coordinates ->
                                val lift = with(density) { (boxBottomPx - coordinates.positionInRoot().y).toDp() }
                                val next = CinematicMenuAnchor(
                                    lift = (lift + CinematicTokens.MenuGap).coerceAtLeast(64.dp),
                                    sideMargin = sideMargin,
                                )
                                if (next != anchor) {
                                    anchor = next
                                    onMenuAnchorChange(next)
                                }
                            }
                            .padding(bottom = 1.5.dp),
                    )
                }
                }
                if (isLive) {
                    ElapsedTime(clock, Modifier.padding(top = 10.5.dp), maxLines = Int.MAX_VALUE)
                } else {
                    val chapterIndex by remember(chapters, clock) {
                        derivedStateOf { PlayerChapters.indexAt(chapters, clock.positionMs) }
                    }
                    CinematicTimeline(
                        clock = clock,
                        durationMs = playbackSnapshot.durationMs,
                        chapters = chapters,
                        paused = paused,
                        dimmed = openMenu != null,
                        scrubbing = scrubbing,
                        onScrubbing = { active ->
                            scrubbing = active
                            onTimelineTouchChange(active)
                        },
                        onScrubChange = actions.scrubChange,
                        onScrubFinished = {
                            actions.interaction()
                            actions.scrubFinished(it)
                        },
                        seekPreview = seekPreview,
                    )
                    // The tray pills on the left and the chapter in the middle, as on TV.
                    Row(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .height(28.dp)
                            .graphicsLayer { alpha = if (scrubbing) 0f else 1f },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (trays != null) {
                            CinematicTrayTabs(
                                content = trays,
                                open = openTray,
                                onSelect = { tray ->
                                    actions.interaction()
                                    openTray = if (openTray == tray) null else tray
                                },
                                // The pills' icons line up with the title; long names scroll.
                                modifier = Modifier
                                    .offset(x = (-7).dp)
                                    .horizontalScroll(rememberScrollState()),
                            )
                        }
                        PlayerChapterTitle(
                            chapters = chapters,
                            // Any time in the chapter names it; its start only changes with the chapter.
                            positionMs = chapters.getOrNull(chapterIndex)?.startMs ?: -1L,
                            modifier = Modifier.weight(1f).centeredInRow(rowWidth),
                            onClick = actions.chapters?.let { openChapters ->
                                {
                                    actions.interaction()
                                    openChapters()
                                }
                            },
                        )
                    }
                    if (trays != null) {
                        CinematicTrayPanel(
                            content = trays,
                            open = openTray,
                            chapterTitle = chapters.getOrNull(chapterIndex)?.title,
                        )
                    }
                }
            }
        }

        CinematicMoreMenu(
            open = openMenu == CinematicMenu.More,
            anchor = anchor,
            actions = actions,
            isLive = isLive,
            playbackSnapshot = playbackSnapshot,
            chapters = chapters,
            resizeMode = resizeMode,
            partyActive = partyActive,
            nightModeEnabled = nightModeEnabled,
            qualityLabel = qualityLabel,
            userRating = userRating,
            onDismiss = { onMoreMenuOpenChange(false) },
        )
    }
}

/**
 * Takes the rest of a row [rowWidth] wide and centres the content on the whole row, or as near to it
 * as what comes before leaves room for.
 */
private fun Modifier.centeredInRow(rowWidth: Dp): Modifier = layout { measurable, constraints ->
    val free = constraints.maxWidth
    val row = rowWidth.roundToPx()
    // A long name is cut short to stay in the middle, unless that leaves too little of it.
    val centred = 2 * free - row
    val content = measurable.measure(
        constraints.copy(minWidth = 0, maxWidth = if (centred >= 120.dp.roundToPx()) minOf(centred, free) else free),
    )
    val x = ((row - content.width) / 2 - (row - free)).coerceIn(0, (free - content.width).coerceAtLeast(0))
    layout(free, content.height) { content.place(x, 0) }
}

@Composable
private fun CinematicTitle(
    title: String,
    titleLogo: String?,
    showTitleLogo: Boolean,
    providerName: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    releaseInfo: String?,
    badges: List<StreamBadge>,
    playbackSpeed: Float,
    isHdr: Boolean,
    modifier: Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val line = if (seasonNumber != null && episodeNumber != null) {
            listOfNotNull(
                stringResource(Res.string.compose_player_episode_code_full, seasonNumber, episodeNumber),
                episodeTitle?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
        } else {
            ""
        }
        val metadata = listOfNotNull(
            line.takeIf { it.isNotBlank() } ?: releaseInfo?.takeIf { it.isNotBlank() },
            providerName.takeIf { it.isNotBlank() },
            "HDR".takeIf { isHdr && badges.isEmpty() },
            "${formatPlaybackSpeedLabel(playbackSpeed).removeSuffix("x")}×".takeIf { playbackSpeed != 1f },
        ).joinToString("  ·  ")
        // The details sit right over the title, as on TV.
        if (metadata.isNotEmpty()) {
            Text(
                text = metadata,
                style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The movie or show logo stands in for its name whenever there is one; the name is the fallback.
        PlayerTitleArtwork(
            title = title,
            logoUrl = titleLogo,
            showLogo = !titleLogo.isNullOrBlank(),
            textStyle = TextStyle(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
            textColor = Color.White,
            maxLines = 1,
            maxLogoHeight = 40.dp,
            maxLogoWidth = 200.dp,
        )
        // The stream's badges sit under the title, just above the time line.
        if (badges.isNotEmpty()) {
            PlayerBadges(badges = badges, modifier = Modifier.padding(top = 2.dp).widthIn(max = 320.dp))
        }
    }
}

@Composable
private fun RoundButtons(
    actions: CinematicPlayerActions,
    open: CinematicMenu?,
    onMore: () -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(CinematicTokens.RoundButtonSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.liveChannels?.let {
            CinematicRoundButton(CinematicGlyphs.Layers, stringResource(Res.string.compose_player_channels), it, expandOnTap = true)
        }
        actions.sources?.let {
            CinematicRoundButton(CinematicGlyphs.Layers, stringResource(Res.string.compose_player_sources), it, expandOnTap = true)
        }
        actions.episodes?.let {
            CinematicRoundButton(CinematicGlyphs.Episodes, stringResource(Res.string.compose_player_episodes), it, expandOnTap = true)
        }
        actions.subtitles?.let {
            CinematicRoundButton(
                CinematicGlyphs.Captions,
                stringResource(Res.string.compose_player_subtitles),
                it,
                open = open == CinematicMenu.Subtitles,
                expandOnTap = true,
            )
        }
        actions.audio?.let {
            CinematicRoundButton(
                CinematicGlyphs.AudioRing,
                stringResource(Res.string.compose_player_audio),
                it,
                open = open == CinematicMenu.Audio,
                expandOnTap = true,
            )
        }
        CinematicRoundButton(
            CinematicGlyphs.More,
            stringResource(Res.string.compose_player_more_actions),
            onMore,
            open = open == CinematicMenu.More,
            expandOnTap = true,
        )
    }
}

/** How far from the end the menu's button sits, for lining the menu up with it. */
internal fun cinematicMenuButtonFromEnd(menu: CinematicMenu, hasAudio: Boolean): Int = when (menu) {
    CinematicMenu.More -> 0
    CinematicMenu.Audio -> 1
    CinematicMenu.Subtitles -> if (hasAudio) 2 else 1
}

/**
 * A round Kyant liquid glass button: lit while its menu is open, brighter while pressed. As the TV
 * buttons are while focused. [showLabel] always spells out its name; with [expandOnTap] the button
 * stays a round icon and only grows into a pill with its name once tapped (and while its menu is
 * open), as the TV buttons show their name on focus.
 */
@Composable
internal fun CinematicRoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    showLabel: Boolean = false,
    expandOnTap: Boolean = false,
    size: Dp = CinematicTokens.RoundButtonSize,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    var tapTick by remember { mutableStateOf(0) }
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(tapTick) {
        if (tapTick > 0) {
            tapped = true
            delay(2_500)
            tapped = false
        }
    }
    val labelShown = showLabel || (expandOnTap && (open || tapped))
    val scale by animateFloatAsState(
        if (pressed) CinematicTokens.PRESSED_SCALE else 1f,
        CinematicTokens.press(pressed),
        label = "cinematicButton",
    )
    Box(
        modifier = modifier
            .height(size)
            .widthIn(min = size, max = 180.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .cinematicButtonGlass(open = open, pressed = pressed, refraction = 6.dp)
            .clickable(interactionSource = interactions, indication = null) {
                if (expandOnTap) tapTick++
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val ink = Color.White
        Row(
            Modifier
                .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 150f))
                .padding(horizontal = if (labelShown) 11.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size * 0.485f))
            AnimatedVisibility(
                visible = labelShown,
                enter = fadeIn(NuvioMotion.quick()),
                exit = fadeOut(NuvioMotion.exit()),
            ) {
                Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Kyant liquid glass for the Cinematic buttons, the same lens, highlight and vibrancy as the other
 * player layouts. Lit while its menu is open, brighter while pressed. With "Glass Backgrounds on
 * Controls" off the buttons keep a quiet solid fill so their icons stay readable.
 */
@Composable
private fun Modifier.cinematicButtonGlass(open: Boolean, pressed: Boolean, refraction: Dp): Modifier {
    val glass = if (LocalPlayerControlGlassEnabled.current) {
        playerLiquidGlass(
            shape = CircleShape,
            refractionHeight = refraction,
            refractionAmount = refraction * 1.5f,
            tint = if (open) Color.White.copy(alpha = 0.28f) else PlayerGlassSurfaceTint,
        )
    } else {
        clip(CircleShape).background(if (open) CinematicTokens.ControlOpen else CinematicTokens.ControlFill, CircleShape)
    }
    return if (pressed) glass.background(Color.White.copy(alpha = 0.22f), CircleShape) else glass
}

@Composable
private fun CinematicPlayPauseButton(isPlaying: Boolean, isBuffering: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) CinematicTokens.PRESSED_SCALE else 1f,
        CinematicTokens.press(pressed),
        label = "cinematicPlay",
    )
    val description = stringResource(if (isPlaying) Res.string.compose_action_pause else Res.string.detail_btn_play)
    Box(
        modifier = Modifier
            .size(CinematicPlayButtonSize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .cinematicButtonGlass(open = false, pressed = pressed, refraction = 12.dp)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering) {
            NuvioLoadingIndicator(modifier = Modifier.size(34.dp))
        } else {
            Icon(
                imageVector = if (isPlaying) CinematicGlyphs.Pause else CinematicGlyphs.Play,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(32.dp).offset(x = if (isPlaying) 0.dp else 1.5.dp),
            )
        }
    }
}

@Composable
private fun CinematicSkipButton(seconds: Int, forward: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val description = stringResource(
        if (forward) Res.string.compose_player_seek_forward_seconds else Res.string.compose_player_seek_back_seconds,
        seconds,
    )
    val ink = Color.White
    val scale by animateFloatAsState(
        if (pressed) CinematicTokens.PRESSED_SCALE else 1f,
        CinematicTokens.press(pressed),
        label = "cinematicSkip",
    )
    Box(
        modifier = Modifier
            .size(CinematicSkipButtonSize)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .cinematicButtonGlass(open = false, pressed = pressed, refraction = 8.dp)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            // Back turns counter-clockwise, forward clockwise.
            imageVector = if (forward) CinematicGlyphs.Replay else CinematicGlyphs.Forward,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(34.dp),
        )
        Text(
            text = seconds.toString(),
            color = ink,
            style = TextStyle(fontSize = 10.5.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            modifier = Modifier.offset(y = 0.5.dp),
        )
    }
}

/**
 * A thick quiet bar with a thin white head; the elapsed time travels under the head and the time
 * left sits at the end. Drag anywhere on it to scrub, tap to jump.
 */
@Composable
private fun CinematicTimeline(
    clock: CinematicClock,
    durationMs: Long,
    chapters: List<PlayerChapter>,
    paused: Boolean,
    dimmed: Boolean,
    scrubbing: Boolean,
    onScrubbing: (Boolean) -> Unit,
    onScrubChange: (Long) -> Unit,
    onScrubFinished: (Long) -> Unit,
    seekPreview: SeekPreviewController?,
) {
    val description = stringResource(Res.string.player_seek_position)
    // A hold to speed up or a skip turns the head into a pill for a moment.
    val badge = LocalCinematicSeekBadge.current.takeIf { !scrubbing }
    val headHeight by animateDpAsState(
        if (scrubbing) 19.dp else if (dimmed) 7.dp else 8.dp,
        NuvioMotion.quick(),
        label = "cinematicPlayhead",
    )
    val timesAlpha by animateFloatAsState(if (dimmed) 0.5f else 1f, NuvioMotion.quick(), label = "cinematicTimes")
    val latestDuration by rememberUpdatedState(durationMs)
    val latestChange by rememberUpdatedState(onScrubChange)
    val latestFinish by rememberUpdatedState(onScrubFinished)
    val latestScrubbing by rememberUpdatedState(onScrubbing)
    var dragMs by remember { mutableStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    // A tap leaves the head raised for a moment, as a step on the remote does.
    var tapTick by remember { mutableStateOf(0) }
    LaunchedEffect(tapTick) {
        if (tapTick > 0) {
            delay(700)
            latestScrubbing(false)
        }
    }
    // The controls can go away under the finger, or before the head is down again: without this the
    // player would take the time line for touched from then on.
    DisposableEffect(Unit) {
        onDispose {
            if (dragging && latestDuration > 0L) latestFinish(dragMs)
            latestScrubbing(false)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val duration = latestDuration
                        if (duration <= 0L) return@detectTapGestures
                        val target = (duration * (offset.x / size.width)).toLong().coerceIn(0L, duration)
                        latestScrubbing(true)
                        latestChange(target)
                        latestFinish(target)
                        tapTick++
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val duration = latestDuration
                            if (duration <= 0L) return@detectHorizontalDragGestures
                            latestScrubbing(true)
                            dragging = true
                            dragMs = (duration * (offset.x / size.width)).toLong().coerceIn(0L, duration)
                            latestChange(dragMs)
                        },
                        onDragEnd = {
                            dragging = false
                            if (latestDuration > 0L) latestFinish(dragMs)
                            latestScrubbing(false)
                        },
                        onDragCancel = {
                            dragging = false
                            if (latestDuration > 0L) latestFinish(dragMs)
                            latestScrubbing(false)
                        },
                        onHorizontalDrag = { change, _ ->
                            val duration = latestDuration
                            if (duration <= 0L) return@detectHorizontalDragGestures
                            change.consume()
                            dragMs = (duration * (change.position.x / size.width)).toLong().coerceIn(0L, duration)
                            latestChange(dragMs)
                        },
                    )
                },
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .fillMaxWidth()
                    .height(7.dp)
                    .drawWithCache {
                        val bar = Path().apply {
                            addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(size.height / 2f)))
                        }
                        val mark = (if (dimmed) 0.5.dp else 1.dp).toPx().coerceAtLeast(1f)
                        val headPx = headHeight.toPx()
                        onDrawBehind {
                            clipPath(bar) {
                                val playedX = size.width * clock.played(durationMs)
                                val bufferedX = size.width * clock.buffered(durationMs)
                                drawRect(if (dimmed) CinematicTokens.Buffered else CinematicTokens.Played, size = Size(playedX, size.height))
                                drawRect(CinematicTokens.Buffered, Offset(playedX, 0f), Size(bufferedX - playedX, size.height))
                                drawRect(CinematicTokens.Remaining, Offset(bufferedX, 0f), Size(size.width - bufferedX, size.height))
                                if (durationMs > 0) {
                                    for (chapter in chapters) {
                                        val x = size.width * (chapter.startMs.toFloat() / durationMs)
                                        if (x > mark && x < size.width - mark) {
                                            drawRect(Color.Black.copy(alpha = 0.45f), Offset(x - mark / 2f, 0f), Size(mark, size.height))
                                        }
                                    }
                                }
                            }
                            if (badge != null) return@onDrawBehind
                            val at = size.width * clock.progress(durationMs)
                            drawRect(
                                Color.White,
                                Offset(
                                    (at - mark / 2f).coerceIn(0f, (size.width - mark).coerceAtLeast(0f)),
                                    if (scrubbing) size.height - headPx else (size.height - headPx) / 2f,
                                ),
                                Size(mark, headPx),
                            )
                        }
                    },
            )
            if (badge != null) {
                CinematicSeekBadgePill(
                    badge = badge,
                    modifier = Modifier.matchParentSize().cinematicBadgeAt(clock.progress(durationMs), CinematicBadgeCenterY),
                )
            }
            TimelinePreview(
                controller = seekPreview,
                active = scrubbing,
                clock = clock,
                durationMs = durationMs,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(
            Modifier
                .padding(top = 2.dp)
                .fillMaxWidth()
                .height(17.dp)
                .graphicsLayer { alpha = timesAlpha },
        ) {
            Row(
                // Centred under the head, and never over the ends.
                modifier = Modifier.layout { measurable, constraints ->
                    val text = measurable.measure(constraints.copy(minWidth = 0))
                    val x = (constraints.maxWidth * clock.progress(durationMs) - text.width / 2f)
                        .coerceIn(3.dp.toPx(), (constraints.maxWidth - text.width - 76.dp.toPx()).coerceAtLeast(3.dp.toPx()))
                    layout(constraints.maxWidth, text.height) { text.place(x.toInt(), 0) }
                },
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ElapsedTime(clock)
                if (paused) Icon(CinematicGlyphs.PauseRing, null, Modifier.size(15.dp), tint = Color.White)
            }
            RemainingTime(clock, durationMs, Modifier.align(Alignment.CenterEnd).padding(end = 3.dp))
        }
    }
}

/** The time shown under the head; it recomposes once a second, when its text does change. */
@Composable
private fun ElapsedTime(clock: CinematicClock, modifier: Modifier = Modifier, maxLines: Int = 1) {
    val text by remember(clock) { derivedStateOf { formatPlaybackTime(clock.positionMs) } }
    Text(text, style = CinematicTokens.TimeText, color = Color.White, maxLines = maxLines, modifier = modifier)
}

@Composable
private fun RemainingTime(clock: CinematicClock, durationMs: Long, modifier: Modifier) {
    val text by remember(clock, durationMs) {
        derivedStateOf { "-" + formatPlaybackTime((durationMs - clock.positionMs).coerceAtLeast(0L)) }
    }
    Text(text, style = CinematicTokens.TimeText, color = Color.White, maxLines = 1, modifier = modifier)
}

/** The preview over the head, apart from the time line so that only it follows the time. */
@Composable
private fun TimelinePreview(
    controller: SeekPreviewController?,
    active: Boolean,
    clock: CinematicClock,
    durationMs: Long,
    modifier: Modifier,
) {
    SeekPreviewOverlay(
        controller = controller,
        active = active,
        positionMs = clock.positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L)),
        durationMs = durationMs,
        modifier = modifier,
    )
}

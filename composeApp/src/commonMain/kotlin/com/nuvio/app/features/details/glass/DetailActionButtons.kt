package com.nuvio.app.features.details.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.AppIconResource
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PlayAnchorHolder
import com.nuvio.app.core.ui.accentBrush
import com.nuvio.app.core.ui.appIconPainter
import com.nuvio.app.core.ui.heldCard
import com.nuvio.app.core.ui.horizontalGlideScroll
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.rememberPlayButtonSource
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.DetailIconAction
import com.nuvio.app.features.details.components.DetailSecondaryAction
import com.nuvio.app.features.ratings.UserRatingStars
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_action_start_from_beginning
import nuvio.composeapp.generated.resources.details_actions_collapse
import nuvio.composeapp.generated.resources.details_actions_menu_label
import nuvio.composeapp.generated.resources.details_download_action
import nuvio.composeapp.generated.resources.hero_add_to_library
import nuvio.composeapp.generated.resources.hero_mark_unwatched
import nuvio.composeapp.generated.resources.hero_mark_watched
import nuvio.composeapp.generated.resources.hero_remove_from_library
import nuvio.composeapp.generated.resources.playback_unavailable
import nuvio.composeapp.generated.resources.random_episode_title
import nuvio.composeapp.generated.resources.shuffle_stop
import nuvio.composeapp.generated.resources.sidebar_library
import nuvio.composeapp.generated.resources.streams_open_external_player
import nuvio.composeapp.generated.resources.user_rating_action_rate
import nuvio.composeapp.generated.resources.user_rating_action_rated
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What the play button is about to play, below its label. */
data class DetailPlayInfo(
    /** The episode it plays. */
    val title: String? = null,
    val remaining: String? = null,
    /** How much of it has been watched, null when none has. */
    val progress: Float? = null,
)

/**
 * The play panel, which a phone's page always starts with, and below it the ratings of a page without an overview.
 * What else can be done with the title slides in over the play panel's label.
 */
@Composable
internal fun DetailPlayBar(
    playLabel: String,
    playEnabled: Boolean,
    playInfo: DetailPlayInfo,
    titleId: String,
    artwork: PlayArtSource,
    /** Whether the artwork may be prepared now, or only shown if it is there already. */
    artworkEnabled: Boolean,
    ratings: List<MetaExternalRating>,
    onPlayClick: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    /** False leaves the other actions out, for a page they are switched off on. */
    actionsShown: Boolean,
    isSaved: Boolean,
    isWatched: Boolean,
    shuffleEnabled: Boolean,
    onShuffleClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onDownloadClick: (() -> Unit)?,
    onPlayFromStartClick: (() -> Unit)?,
    onPlayExternallyClick: (() -> Unit)?,
    userRating: Int?,
    onRateClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val actions = if (actionsShown) {
        val set = detailActionSet(
            isSaved = isSaved,
            isWatched = isWatched,
            shuffleEnabled = shuffleEnabled,
            onShuffleClick = onShuffleClick,
            onWatchedClick = onWatchedClick,
            onSaveClick = onSaveClick,
            onSaveLongClick = onSaveLongClick,
            onDownloadClick = onDownloadClick,
            onPlayFromStartClick = onPlayFromStartClick,
            onPlayExternallyClick = onPlayExternallyClick,
        )
        val rate = onRateClick?.let { onRate ->
            DetailSecondaryAction(
                label = userRating?.let { stringResource(Res.string.user_rating_action_rated, it) }
                    ?: stringResource(Res.string.user_rating_action_rate),
                icon = if (userRating != null) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                isActive = userRating != null,
                onClick = onRate,
            )
        }
        // The ones used most come first, as not all of them may fit.
        listOfNotNull(rate, set.watched, set.save) + set.icons.filter { it !== set.watched && it !== set.save }
    } else {
        emptyList()
    }
    Column(modifier = modifier.fillMaxWidth()) {
        PlayPanel(
            playLabel = if (playEnabled) playLabel else stringResource(Res.string.playback_unavailable),
            playEnabled = playEnabled,
            info = playInfo,
            titleId = titleId,
            artwork = artwork,
            artworkEnabled = artworkEnabled,
            actions = actions,
            // An active shuffle can be told while its button is put away.
            actionsMarked = shuffleEnabled,
            onPlayClick = onPlayClick,
            onPlayLongClick = onPlayLongClick,
        )
        DetailRatingsPill(ratings = ratings, topSpacing = DetailActionsGap)
    }
}

/** The room between the play panel and the ratings. */
internal val DetailActionsGap = 10.dp

/**
 * The artwork of what plays, and on it a pill of liquid glass that says what that is. As the actions come in, the
 * pill is drawn together to its play mark to make room for them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayPanel(
    playLabel: String,
    playEnabled: Boolean,
    info: DetailPlayInfo,
    titleId: String,
    artwork: PlayArtSource,
    artworkEnabled: Boolean,
    actions: List<DetailSecondaryAction>,
    actionsMarked: Boolean,
    onPlayClick: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
) {
    var actionsOpen by rememberSaveable { mutableStateOf(false) }
    // Read only where it is drawn: the panel is neither composed nor laid out anew as the actions slide.
    val actionsProgress = animateFloatAsState(
        targetValue = if (actionsOpen) 1f else 0f,
        animationSpec = NuvioMotion.emphasized(),
        label = "detail_play_actions",
    )
    val actionsPresent by remember { derivedStateOf { actionsOpen || actionsProgress.value > 0f } }
    val hasToggle = actions.isNotEmpty()
    val endTaken = if (hasToggle) PlayToggleInset + PlayToggleSize + 10.dp else PlayPillInset
    val source = rememberPlayButtonSource()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .heldCard(source)
            .height(PlayPanelHeight * playPanelScale())
            .detailGlassSurface(shape = CircleShape)
            .background(PlayPanelSmoke)
            .combinedClickable(
                enabled = playEnabled,
                role = Role.Button,
                onLongClick = onPlayLongClick,
                onClick = {
                    PlayAnchorHolder.offer(source, cornerRadius = null)
                    onPlayClick()
                },
            ),
    ) {
        // Only as long as what it says, for the artwork to be seen beside it.
        val pillWidth = (PlayPillTextStart + playPillTextWidth(playLabel, playEnabled, info) + PlayPillTextEnd)
            .coerceIn(PlayPillMinWidth, maxOf(PlayPillMinWidth, maxWidth - PlayPillInset - endTaken))
        val shownPillWidth = animateDpAsState(
            targetValue = pillWidth,
            animationSpec = NuvioMotion.emphasized(),
            label = "detail_play_pill",
        )
        val art = rememberPlayArt(
            titleId = titleId,
            source = artwork,
            width = maxWidth,
            pillWidth = pillWidth,
            hasToggle = hasToggle,
            enabled = artworkEnabled,
        )
        PlayArtwork(
            state = art,
            shown = {
                val besideActions = 1f - 0.78f * actionsProgress.value
                if (playEnabled) besideActions else besideActions * 0.5f
            },
            modifier = Modifier.matchParentSize(),
        )
        PlayPill(
            playLabel = playLabel,
            playEnabled = playEnabled,
            info = info,
            art = art,
            closed = { actionsProgress.value },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = PlayPillInset)
                .layout { measurable, constraints ->
                    val width = shownPillWidth.value.roundToPx()
                    val height = (PlayPillHeight * playPanelScale(fontScale)).roundToPx()
                    val pill = measurable.measure(Constraints.fixed(width, height))
                    layout(width, height) { pill.place(0, 0) }
                },
        )
        if (actionsPresent) {
            SlidingActions(
                actions = actions,
                progress = { actionsProgress.value },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = PlayPillInset + PlayPillHeight + 14.dp, end = endTaken)
                    // A tap between two of them is not one on the panel, which would play.
                    .pointerInput(Unit) { detectTapGestures { } },
            )
        }
        if (hasToggle) {
            ActionsToggle(
                open = actionsOpen,
                marked = actionsMarked,
                art = art,
                progress = { actionsProgress.value },
                onToggle = { actionsOpen = !actionsOpen },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = PlayToggleInset),
            )
        }
    }
}

/** The panel grows only with text so large that its two lines would not fit. */
private fun playPanelScale(fontScale: Float): Float = (fontScale / 1.2f).coerceAtLeast(1f)

@Composable
internal fun playPanelScale(): Float = playPanelScale(LocalDensity.current.fontScale)

private val PlayPillTextStart = 48.dp

private val PlayPillTextEnd = 20.dp

/** How much of the line below the label is worth a longer pill. */
private val PlayPillDetailWidth = 130.dp

@Composable
private fun playPillLabelStyle(): TextStyle = MaterialTheme.typography.titleMedium.copy(
    fontSize = 18.sp,
    lineHeight = 22.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = 0.sp,
)

@Composable
private fun playPillDetailStyle(): TextStyle = MaterialTheme.typography.bodySmall.copy(
    fontSize = 13.sp,
    lineHeight = 17.sp,
    letterSpacing = 0.sp,
)

/** The line below the label: how much is left, and the episode's title. */
private fun DetailPlayInfo.detail(): String? =
    listOfNotNull(remaining, title).takeIf { it.isNotEmpty() }?.joinToString(" • ")

/** The width the pill's text wants: all of its label, and some of a long line below. */
@Composable
private fun playPillTextWidth(playLabel: String, playEnabled: Boolean, info: DetailPlayInfo): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = playPillLabelStyle()
    val detailStyle = playPillDetailStyle()
    return remember(measurer, density, labelStyle, detailStyle, playLabel, playEnabled, info) {
        fun widthOf(text: String, style: TextStyle): Dp = with(density) {
            measurer.measure(text = text, style = style, softWrap = false, maxLines = 1).size.width.toDp()
        }
        val detail = info.detail()?.takeIf { playEnabled }?.let { widthOf(it, detailStyle) } ?: 0.dp
        // Rounded up, as the label would lose its end for want of a pixel.
        maxOf(widthOf(playLabel, labelStyle), minOf(detail, PlayPillDetailWidth)) + 2.dp
    }
}

/** The play mark and what it plays, with how much of that was watched along the lower edge. */
@Composable
private fun PlayPill(
    playLabel: String,
    playEnabled: Boolean,
    info: DetailPlayInfo,
    art: PlayArtState,
    /** How far the pill is drawn together to its mark, read only where it is drawn. */
    closed: () -> Float,
    modifier: Modifier = Modifier,
) {
    val progress = info.progress?.takeIf { playEnabled }
    val detail = info.detail()?.takeIf { playEnabled }
    val contentAlpha = if (playEnabled) 1f else 0.5f
    val leaving = Modifier.graphicsLayer { alpha = (1f - closed() * 2f).coerceAtLeast(0f) }
    Box(modifier = modifier.playGlass(state = art, closed = closed) { it.pill }) {
        Icon(
            painter = appIconPainter(AppIconResource.PlayerPlay),
            contentDescription = null,
            // In the middle of the circle that is left when the pill is drawn together.
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 15.dp).size(24.dp),
            tint = Color.White.copy(alpha = contentAlpha),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(
                    start = PlayPillTextStart,
                    end = PlayPillTextEnd,
                    bottom = if (progress != null) 5.dp else 0.dp,
                )
                .then(leaving),
        ) {
            Text(
                text = playLabel,
                style = playPillLabelStyle(),
                color = Color.White.copy(alpha = contentAlpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = playPillDetailStyle(),
                    color = Color.White.copy(alpha = 0.86f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (progress != null) {
            NuvioProgressBar(
                progress = progress,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // Clear of the pill's round ends.
                    .padding(start = 24.dp, end = 24.dp, bottom = 4.dp)
                    .then(leaving),
                height = 3.dp,
                trackColor = Color.White.copy(alpha = 0.32f),
            )
        }
    }
}

/** Brings the actions in and puts them away: its dots turn into a cross. */
@Composable
private fun ActionsToggle(
    open: Boolean,
    marked: Boolean,
    art: PlayArtState,
    progress: () -> Float,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val description = stringResource(
        if (open) Res.string.details_actions_collapse else Res.string.details_actions_menu_label,
    )
    Box(
        modifier = modifier
            .size(PlayToggleSize)
            .playGlass(state = art) { it.toggle }
            .then(if (marked) Modifier.background(Color.White.copy(alpha = 0.22f)) else Modifier)
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MoreHoriz,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    alpha = 1f - progress()
                    rotationZ = 90f * progress()
                },
        )
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    alpha = progress()
                    rotationZ = -90f * (1f - progress())
                },
        )
    }
}

/** The actions in a row that ends at their toggle, out of which they slide one after the other. */
@Composable
private fun SlidingActions(
    actions: List<DetailSecondaryAction>,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val towardsToggle = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.CenterEnd) {
        val layout = fitIconActionRow(
            count = actions.size,
            availableWidth = maxWidth,
            preferredSize = 46.dp,
            preferredSpacing = 10.dp,
        )
        val scrollState = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (layout.fits) {
                        Modifier
                    } else {
                        Modifier.ratingsEdgeFade(scrollState).horizontalGlideScroll(scrollState)
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(space = layout.spacing, alignment = Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions.forEachIndexed { index, action ->
                DetailIconAction(
                    action = action,
                    size = layout.size,
                    modifier = Modifier.graphicsLayer {
                        // The one farthest from the toggle leads.
                        val delay = ActionsStagger * index / actions.lastIndex.coerceAtLeast(1)
                        val shown = ((progress() - delay) / (1f - ActionsStagger)).coerceIn(0f, 1f)
                        translationX = towardsToggle * (1f - shown) * ActionsSlide.toPx()
                        alpha = shown
                        scaleX = 0.8f + 0.2f * shown
                        scaleY = scaleX
                    },
                )
            }
        }
    }
}

/** The part of the animation by which the last action starts after the first. */
private const val ActionsStagger = 0.35f

private val ActionsSlide = 84.dp

private class DetailActionSet(
    val watched: DetailSecondaryAction,
    val save: DetailSecondaryAction,
    val icons: List<DetailSecondaryAction>,
)

@Composable
private fun detailActionSet(
    isSaved: Boolean,
    isWatched: Boolean,
    shuffleEnabled: Boolean,
    onShuffleClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onDownloadClick: (() -> Unit)?,
    onPlayFromStartClick: (() -> Unit)?,
    onPlayExternallyClick: (() -> Unit)?,
): DetailActionSet {
    val shuffleAction = onShuffleClick?.let { onClick ->
        DetailSecondaryAction(
            label = stringResource(if (shuffleEnabled) Res.string.shuffle_stop else Res.string.random_episode_title),
            icon = Icons.Default.Shuffle,
            isActive = shuffleEnabled,
            onClick = onClick,
        )
    }
    val watchedAction = DetailSecondaryAction(
        label = stringResource(if (isWatched) Res.string.hero_mark_unwatched else Res.string.hero_mark_watched),
        icon = if (isWatched) Icons.Default.Visibility else Icons.Default.VisibilityOff,
        isActive = isWatched,
        onClick = onWatchedClick,
    )
    val saveAction = DetailSecondaryAction(
        label = stringResource(if (isSaved) Res.string.hero_remove_from_library else Res.string.hero_add_to_library),
        icon = Icons.Default.Add,
        drawable = Res.drawable.sidebar_library.takeIf { isSaved },
        isActive = isSaved,
        onClick = onSaveClick,
        onLongClick = onSaveLongClick,
    )
    val downloadLabel = stringResource(Res.string.details_download_action)
    val playFromStartLabel = stringResource(Res.string.details_action_start_from_beginning)
    val externalLabel = stringResource(Res.string.streams_open_external_player)
    val iconActions = buildList {
        onDownloadClick?.let { download ->
            add(DetailSecondaryAction(label = downloadLabel, icon = Icons.Rounded.Download, onClick = download))
        }
        onPlayFromStartClick?.let { playFromStart ->
            add(DetailSecondaryAction(label = playFromStartLabel, icon = Icons.Rounded.Replay, onClick = playFromStart))
        }
        shuffleAction?.let(::add)
        onPlayExternallyClick?.let { playExternally ->
            add(
                DetailSecondaryAction(
                    label = externalLabel,
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = playExternally,
                ),
            )
        }
        add(watchedAction)
        add(saveAction)
    }
    return DetailActionSet(watchedAction, saveAction, iconActions)
}

@Composable
fun TabletDetailHeroActions(
    playLabel: String,
    playEnabled: Boolean,
    isSaved: Boolean,
    isWatched: Boolean,
    shuffleEnabled: Boolean,
    landscape: Boolean,
    onPlayClick: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    onShuffleClick: (() -> Unit)?,
    onWatchedClick: () -> Unit,
    onSaveClick: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    ratings: List<MetaExternalRating> = emptyList(),
    onDownloadClick: (() -> Unit)? = null,
    onPlayFromStartClick: (() -> Unit)? = null,
    onPlayExternallyClick: (() -> Unit)? = null,
    userRating: Int? = null,
    onRateClick: (() -> Unit)? = null,
) {
    val actionSet = detailActionSet(
        isSaved = isSaved,
        isWatched = isWatched,
        shuffleEnabled = shuffleEnabled,
        onShuffleClick = onShuffleClick,
        onWatchedClick = onWatchedClick,
        onSaveClick = onSaveClick,
        onSaveLongClick = onSaveLongClick,
        onDownloadClick = onDownloadClick,
        onPlayFromStartClick = onPlayFromStartClick,
        onPlayExternallyClick = onPlayExternallyClick,
    )
    val playPainter = appIconPainter(AppIconResource.PlayerPlay)
    val buttonHeight = 56.dp
    val playShape = RoundedCornerShape(40.dp)
    val resolvedPlayLabel = if (playEnabled) playLabel else stringResource(Res.string.playback_unavailable)

    if (landscape) {
        Column(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TabletHeroActionGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayButton(
                    playLabel = resolvedPlayLabel,
                    playEnabled = playEnabled,
                    playPainter = playPainter,
                    playShape = playShape,
                    buttonHeight = buttonHeight,
                    isTablet = true,
                    onPlayClick = onPlayClick,
                    onPlayLongClick = onPlayLongClick,
                    modifier = Modifier.weight(1f),
                )
                if (onRateClick != null) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        UserRatingStars(rating = userRating, onClick = onRateClick, starSize = TabletRatingStarSize)
                    }
                    DetailIconActionRow(
                        actions = actionSet.icons,
                        preferredSize = buttonHeight,
                        preferredSpacing = 16.dp,
                        onGlass = false,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    DetailIconActionRow(
                        actions = actionSet.icons,
                        preferredSize = buttonHeight,
                        preferredSpacing = 16.dp,
                        onGlass = false,
                        horizontalAlignment = Alignment.Start,
                        modifier = Modifier.weight(2f),
                    )
                }
            }
            DetailRatingsPill(
                ratings = ratings,
                modifier = Modifier.widthIn(max = TabletRatingsMaxWidth),
                topSpacing = 16.dp,
            )
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PlayButton(
                playLabel = resolvedPlayLabel,
                playEnabled = playEnabled,
                playPainter = playPainter,
                playShape = playShape,
                buttonHeight = buttonHeight,
                isTablet = true,
                onPlayClick = onPlayClick,
                onPlayLongClick = onPlayLongClick,
                modifier = Modifier
                    .widthIn(max = TabletPortraitActionsMaxWidth)
                    .fillMaxWidth(),
            )
            if (ratings.isNotEmpty()) {
                DetailRatingsPill(
                    ratings = ratings,
                    modifier = Modifier.widthIn(max = TabletPortraitActionsMaxWidth),
                )
            }
            DetailIconActionRow(
                actions = actionSet.icons,
                preferredSize = buttonHeight,
                preferredSpacing = 20.dp,
                onGlass = false,
                modifier = Modifier
                    .widthIn(max = TabletPortraitActionsMaxWidth)
                    .fillMaxWidth(),
            )
            onRateClick?.let { rate ->
                UserRatingStars(rating = userRating, onClick = rate, starSize = TabletRatingStarSize)
            }
        }
    }
}

private val TabletHeroActionGap = 24.dp

private val TabletPortraitActionsMaxWidth = 520.dp

private val TabletRatingsMaxWidth = 640.dp

private val TabletRatingStarSize = 34.dp

@Composable
private fun DetailIconActionRow(
    actions: List<DetailSecondaryAction>,
    preferredSize: Dp,
    preferredSpacing: Dp,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    /** Whether the icons lie on a pane of glass already, or each needs a piece of its own. */
    onGlass: Boolean = true,
) {
    if (actions.isEmpty()) {
        Spacer(modifier = modifier)
        return
    }
    BoxWithConstraints(modifier = modifier) {
        val layout = fitIconActionRow(
            count = actions.size,
            availableWidth = maxWidth,
            preferredSize = preferredSize,
            preferredSpacing = preferredSpacing,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (layout.fits) Modifier else Modifier.horizontalGlideScroll(rememberScrollState())),
            horizontalArrangement = Arrangement.spacedBy(
                space = layout.spacing,
                alignment = horizontalAlignment,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions.forEach { action ->
                DetailIconAction(action = action, size = layout.size, onGlass = onGlass)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailIconAction(
    action: DetailSecondaryAction,
    size: Dp,
    modifier: Modifier = Modifier,
    onGlass: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val colorScheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(
        targetValue = colorScheme.onBackground.copy(alpha = if (action.isActive) 1f else 0f),
        animationSpec = NuvioMotion.quick(),
        label = "detail_action_fill",
    )
    val content by animateColorAsState(
        targetValue = if (action.isActive) colorScheme.background else colorScheme.onBackground,
        animationSpec = NuvioMotion.quick(),
        label = "detail_action_content",
    )
    Box(
        modifier = modifier
            .size(size)
            .then(if (onGlass) Modifier.clip(CircleShape) else Modifier.detailGlassControl())
            .background(fill)
            .combinedClickable(
                role = Role.Button,
                // An icon that has nothing more to offer tells its name when held.
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    action.onLongClick?.invoke() ?: NuvioToastController.show(action.label)
                },
                onClick = action.onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val iconModifier = Modifier.size(23.dp)
        if (action.drawable != null) {
            Icon(
                painter = painterResource(action.drawable),
                contentDescription = action.label,
                modifier = iconModifier,
                tint = content,
            )
        } else {
            Icon(
                imageVector = action.icon,
                contentDescription = action.label,
                modifier = iconModifier,
                tint = content,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayButton(
    playLabel: String,
    playEnabled: Boolean,
    playPainter: Painter,
    playShape: Shape,
    buttonHeight: Dp,
    isTablet: Boolean,
    onPlayClick: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
        val source = rememberPlayButtonSource()
        Surface(
            modifier = modifier
                .heldCard(source)
                .height(buttonHeight)
                .then(
                    if (playEnabled) {
                        Modifier
                            .clip(playShape)
                            .background(MaterialTheme.themePalette.accentBrush())
                    } else {
                        Modifier
                    },
                ),
            shape = playShape,
            color = if (playEnabled) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (playEnabled) {
                MaterialTheme.nuvio.colors.onAccent
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        enabled = playEnabled,
                        onClick = {
                            PlayAnchorHolder.offer(source, cornerRadius = null)
                            onPlayClick()
                        },
                        onLongClick = onPlayLongClick,
                        role = Role.Button,
                    )
                    .height(buttonHeight),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = playPainter,
                    contentDescription = null,
                    modifier = Modifier.size(if (isTablet) 20.dp else 18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = playLabel,
                    style = if (isTablet) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
}

private data class IconActionRowLayout(val size: Dp, val spacing: Dp, val fits: Boolean)

private fun fitIconActionRow(
    count: Int,
    availableWidth: Dp,
    preferredSize: Dp,
    preferredSpacing: Dp,
): IconActionRowLayout {
    if (count <= 1) return IconActionRowLayout(preferredSize, preferredSpacing, true)
    val gaps = count - 1
    val minSpacing = 8.dp
    val minSize = 44.dp
    if (preferredSize * count + preferredSpacing * gaps <= availableWidth) {
        return IconActionRowLayout(preferredSize, preferredSpacing, true)
    }
    val spacingAtPreferredSize = (availableWidth - preferredSize * count) / gaps
    if (spacingAtPreferredSize >= minSpacing) {
        return IconActionRowLayout(preferredSize, spacingAtPreferredSize, true)
    }
    val shrunkSize = (availableWidth - minSpacing * gaps) / count
    return if (shrunkSize >= minSize) {
        IconActionRowLayout(shrunkSize, minSpacing, true)
    } else {
        IconActionRowLayout(minSize, minSpacing, false)
    }
}

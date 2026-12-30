package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.features.aiometadata.AioPeople
import com.nuvio.app.features.aiometadata.AioPersonDetails
import com.nuvio.app.features.aiometadata.aioToday
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.xray.SceneButton
import com.nuvio.app.features.xray.SceneCastState
import com.nuvio.app.features.xray.SceneDoubt
import com.nuvio.app.features.xray.ScenePerson
import com.nuvio.app.features.xray.wrongKey
import kotlinx.coroutines.flow.drop
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_back
import nuvio.composeapp.generated.resources.scene_cast_born
import nuvio.composeapp.generated.resources.scene_cast_born_age
import nuvio.composeapp.generated.resources.scene_cast_born_died
import nuvio.composeapp.generated.resources.scene_cast_cast
import nuvio.composeapp.generated.resources.scene_cast_could_be
import nuvio.composeapp.generated.resources.scene_cast_in_this_scene
import nuvio.composeapp.generated.resources.scene_cast_not_sure
import nuvio.composeapp.generated.resources.scene_cast_people_count
import nuvio.composeapp.generated.resources.scene_cast_searching
import nuvio.composeapp.generated.resources.scene_cast_whole_cast
import nuvio.composeapp.generated.resources.scene_cast_whos_that
import org.jetbrains.compose.resources.stringResource

private val PersonCardShape = RoundedCornerShape(24.dp)
private val TileShape = RoundedCornerShape(20.dp)
private val SceneGlassTint = Color(0xFF111317).copy(alpha = 0.42f)
private val SceneGlassFallback = Color(0xFF14161A).copy(alpha = 0.78f)
private val SceneGlassRim = Color.White.copy(alpha = 0.16f)
private val SceneGlassRimSelected = Color.White.copy(alpha = 0.75f)

/** How wide the cards are where they stand beside the title's details. */
internal fun pauseSceneCastWidth(screenWidth: Dp): Dp = (screenWidth * 0.42f).coerceIn(270.dp, 460.dp)

/** Whether the pause screen has room for the cards: beside the details, or over them when it is narrow. */
internal fun fitsPauseSceneCast(screenWidth: Dp, screenHeight: Dp): Boolean =
    if (screenWidth >= PauseScenesWideMinWidth) screenHeight >= 300.dp else screenHeight >= 640.dp

/**
 * What the viewer opened on the cards. Kept with the player and not with the cards, so that the pause
 * screen goes on where the cards over the controls were left.
 */
@Stable
internal class SceneCastSelection {
    var selectedKey by mutableStateOf<String?>(null)
        private set
    var wholeCast by mutableStateOf(false)
        private set

    /** Over the controls somebody is only introduced once their card is tapped. */
    var cardOpen by mutableStateOf(false)
        private set

    // Of the people a face could be: the one with the white edge, and whether that one is introduced.
    private var optionFor by mutableStateOf<String?>(null)
    private var option by mutableIntStateOf(0)
    private var optionOpen by mutableStateOf(false)

    fun select(key: String?) {
        selectedKey = key
        optionOpen = false
        cardOpen = true
    }

    fun closeCard() {
        cardOpen = false
    }

    fun toggleWholeCast() {
        wholeCast = !wholeCast
        selectedKey = null
        cardOpen = false
    }

    fun option(card: ScenePerson): Int = if (optionFor == card.key) option else 0

    fun isOptionOpen(card: ScenePerson): Boolean = optionFor == card.key && optionOpen

    fun openOption(card: ScenePerson, index: Int) {
        optionFor = card.key
        option = index
        optionOpen = true
    }

    /** Another scene, other people. */
    fun reset() {
        selectedKey = null
        wholeCast = false
        cardOpen = false
        optionFor = null
        option = 0
        optionOpen = false
    }
}

/**
 * Who is in the paused scene, on glass cards in the part of the pause screen its details leave free:
 * the end side of a wide screen, the top of a narrow one. One person is introduced at length, a tap
 * on another card introduces that one, and the last card brings up the whole cast. A face the server is
 * not sure about is shown beside the people it could be.
 *
 * Taps beside the cards fall through to the player.
 */
@Composable
internal fun PauseSceneCast(
    state: SceneCastState,
    visible: Boolean,
    sidePadding: Dp,
    modifier: Modifier = Modifier,
    /** What the screen shows along its top when it is narrow. */
    topSpace: Dp = 0.dp,
    selection: SceneCastSelection = remember { SceneCastSelection() },
    /** A button of a card, such as "That's not them". */
    onButton: (SceneButton) -> Unit = {},
    /** Somebody picked among those a face could be. */
    onPick: (ScenePerson, MetaPerson) -> Unit = { _, _ -> },
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(500)),
        exit = fadeOut(tween(250)),
        modifier = modifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= PauseScenesWideMinWidth
            val scale = (minOf(maxWidth, maxHeight) / 360.dp).coerceIn(1f, 1.4f)
            SceneCastShade(wide)
            SceneCastCards(
                state = state,
                selection = selection,
                scale = scale,
                roomy = maxHeight >= 420.dp,
                showKnownFor = maxHeight >= 340.dp,
                onButton = onButton,
                onPick = onPick,
                modifier = if (wide) {
                    Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(end = sidePadding, bottom = if (maxHeight < 420.dp) 20.dp else 40.dp)
                        .width(pauseSceneCastWidth(maxWidth))
                } else {
                    Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        .padding(start = sidePadding, end = sidePadding, top = topSpace + 28.dp)
                        .fillMaxWidth()
                },
            )
        }
    }
}

/** A soft shade under the cards, so that the heading reads over a bright picture. */
@Composable
private fun BoxScope.SceneCastShade(wide: Boolean) {
    val brush = if (wide) {
        Brush.horizontalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f))
    } else {
        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.5f to Color.Transparent)
    }
    Box(Modifier.matchParentSize().background(brush))
}

/** The heading, the large card and the row of small ones. */
@Composable
internal fun SceneCastCards(
    state: SceneCastState,
    selection: SceneCastSelection,
    scale: Float,
    roomy: Boolean,
    showKnownFor: Boolean,
    onButton: (SceneButton) -> Unit,
    onPick: (ScenePerson, MetaPerson) -> Unit,
    modifier: Modifier,
    /** With little room there is either the row, or the large card of whoever was tapped in it. */
    compact: Boolean = false,
    /** The cards were touched. */
    onInteraction: () -> Unit = {},
) {
    val selectedKey = selection.selectedKey
    val wholeCast = selection.wholeCast
    val found = state.inScene.isNotEmpty()
    val showsScene = found && !wholeCast
    val people = if (showsScene) state.inScene else state.cast.ifEmpty { state.inScene }
    val selected = (state.inScene + state.cast).firstOrNull { it.key == selectedKey }
        // Just pressed, and about to turn into who else it could be.
        ?: state.inScene.firstOrNull { it.box != null && it.wrongKey == selectedKey }
        ?: people.firstOrNull()
        ?: return
    val option = selection.option(selected)
    val optionOpen = selection.isOptionOpen(selected)
    val showsCard = !compact || selection.cardOpen
    val showsRow = !compact || !selection.cardOpen
    // In the scene the person introduced above has no second card; the whole cast stays in place, and
    // so does the face nobody is sure about.
    val tiles = if (showsScene && !compact) people.filter { it.key != selected.key || it.doubt != null } else people

    val rowState = rememberLazyListState()
    val latestInteraction by rememberUpdatedState(onInteraction)
    LaunchedEffect(rowState) {
        snapshotFlow { rowState.isScrollInProgress }.drop(1).collect { latestInteraction() }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp * scale)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!showsRow) {
                    BackToRow(scale) {
                        onInteraction()
                        selection.closeCard()
                    }
                }
                CardText(
                    text = when {
                        // The small card has no room for a line of its own.
                        !showsRow && selected.doubt != null && !optionOpen ->
                            selected.doubt.heading ?: stringResource(Res.string.scene_cast_could_be)
                        showsScene -> state.heading ?: stringResource(Res.string.scene_cast_in_this_scene)
                        wholeCast -> stringResource(Res.string.scene_cast_whole_cast)
                        state.searching -> stringResource(Res.string.scene_cast_searching)
                        else -> stringResource(Res.string.scene_cast_cast)
                    },
                    size = 16f * scale,
                    weight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (showsCard) {
                    selected.buttons.forEach { button ->
                        CardButton(button.name, scale) {
                            onInteraction()
                            // The same face stays up, now with who else it could be.
                            selection.select(selected.wrongKey)
                            onButton(button)
                        }
                    }
                }
            }
            // Why there is only the cast to show.
            state.heading?.takeIf { !found && !state.searching }?.let { CardText(it, size = 12f * scale, alpha = 0.7f) }
        }
        if (showsCard) SceneCastCard(
            doubt = selected.doubt.takeUnless { optionOpen },
            person = selected.doubt?.options?.getOrNull(option) ?: selected.person,
            option = option,
            onOption = {
                onInteraction()
                selection.openOption(selected, it)
                selected.doubt?.options?.getOrNull(it)?.let { person -> onPick(selected, person) }
            },
            titleTmdbId = state.titleTmdbId,
            scale = scale,
            roomy = roomy,
            showKnownFor = showKnownFor,
            compact = compact,
        )
        if (showsRow) LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp * scale),
        ) {
            items(tiles, key = { it.key }) { tile ->
                val isDoubt = tile.doubt != null
                CastTile(
                    title = if (isDoubt) stringResource(Res.string.scene_cast_whos_that) else tile.person.name,
                    subtitle = if (isDoubt) stringResource(Res.string.scene_cast_not_sure) else tile.person.role,
                    scale = scale,
                    selected = !compact && tile.key == selected.key,
                    compact = compact,
                    onClick = {
                        onInteraction()
                        selection.select(tile.key)
                    },
                ) {
                    if (tile.doubt != null && tile.person.photo == null) {
                        UnknownFace(tile.doubt, scale)
                    } else {
                        PersonPhoto(tile.person.photo, tile.person.name, Modifier.fillMaxSize())
                    }
                }
            }
            if (found && state.cast.isNotEmpty()) {
                item(key = "whole-cast") {
                    CastTile(
                        title = stringResource(
                            if (wholeCast) Res.string.scene_cast_in_this_scene else Res.string.scene_cast_whole_cast,
                        ),
                        subtitle = stringResource(
                            Res.string.scene_cast_people_count,
                            if (wholeCast) state.inScene.size else state.cast.size,
                        ),
                        scale = scale,
                        selected = false,
                        compact = compact,
                        onClick = {
                            onInteraction()
                            selection.toggleWholeCast()
                        },
                    ) {
                        TileIcon(Icons.Rounded.GridView, scale)
                    }
                }
            }
        }
        state.credit?.takeIf { showsScene }?.let { CardText(it, size = 9.5f * scale, alpha = 0.55f) }
    }
}

/** The large card: [person] at length, or the face of a [doubt] beside everybody it could be. */
@Composable
private fun SceneCastCard(
    doubt: SceneDoubt?,
    person: MetaPerson,
    option: Int,
    onOption: (Int) -> Unit,
    titleTmdbId: Int?,
    scale: Float,
    roomy: Boolean,
    showKnownFor: Boolean,
    compact: Boolean,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .sceneGlass(PersonCardShape, SceneGlassRimSelected)
            // Reading about somebody is not a tap on the player.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(12.dp * scale),
    ) {
        val shown: Any = doubt ?: person
        Crossfade(shown, animationSpec = tween(260), label = "sceneCastPerson") { target ->
            when (target) {
                is SceneDoubt -> DoubtCard(target, option, onOption, scale, roomy, compact)
                is MetaPerson -> PersonCard(target, titleTmdbId, scale, roomy, showKnownFor, compact)
            }
        }
    }
}

/** A face from the scene, large, beside the people it could be: faces are compared, not names. */
@Composable
private fun DoubtCard(
    doubt: SceneDoubt,
    option: Int,
    onOption: (Int) -> Unit,
    scale: Float,
    roomy: Boolean,
    compact: Boolean,
) {
    val options = doubt.options
    // With the whole cast to choose from the names scroll beside the face.
    val scrolls = compact || options.size > DoubtOptionsShown
    // Three names need the room that two leave to the photos.
    val photoSize = (if (compact) 28.dp else if (roomy) 38.dp else if (options.size == DoubtOptionsShown) 24.dp else 32.dp) * scale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val faceSize = (maxWidth * 0.4f).coerceAtMost((if (compact) CompactPhotoHeight else if (roomy) 150.dp else 112.dp) * scale)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PersonPhoto(
                url = doubt.face ?: doubt.cutOut,
                name = null,
                alignment = Alignment.Center,
                modifier = Modifier.size(faceSize).clip(RoundedCornerShape(16.dp * scale)),
            )
            Spacer(Modifier.width(10.dp * scale))
            Column(
                modifier = Modifier.weight(1f).then(if (scrolls) Modifier.height(faceSize) else Modifier),
                verticalArrangement = Arrangement.spacedBy(3.dp * scale),
            ) {
                if (!compact) CardText(
                    text = doubt.heading ?: stringResource(Res.string.scene_cast_could_be),
                    size = 13f * scale,
                    weight = FontWeight.SemiBold,
                    alpha = 0.8f,
                    modifier = Modifier.padding(start = 5.dp * scale),
                )
                val picked = option.coerceAtMost(options.lastIndex)
                if (scrolls) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp * scale),
                    ) {
                        itemsIndexed(options) { index, person ->
                            DoubtOption(person, index == picked, photoSize, scale) { onOption(index) }
                        }
                    }
                } else {
                    options.forEachIndexed { index, person ->
                        DoubtOption(person, index == picked, photoSize, scale) { onOption(index) }
                    }
                }
            }
        }
    }
}

/** Somebody a doubtful face could be; the one with the white edge is [picked]. */
@Composable
private fun DoubtOption(person: MetaPerson, picked: Boolean, photoSize: Dp, scale: Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp * scale)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (picked) {
                    Modifier.background(Color.White.copy(alpha = 0.12f)).border(2.dp, Color.White, shape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(5.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonPhoto(
            url = person.photo,
            name = null,
            modifier = Modifier.size(photoSize).clip(RoundedCornerShape(9.dp * scale)),
        )
        Spacer(Modifier.width(8.dp * scale))
        Column {
            CardText(person.name, size = 13f * scale, weight = FontWeight.Bold)
            person.role?.takeIf { it.isNotBlank() }?.let { CardText(it, size = 11f * scale, alpha = 0.7f) }
        }
    }
}

/** A face the app cut out itself: darkened, with a "?" over it, as the server draws its own. */
@Composable
private fun UnknownFace(doubt: SceneDoubt, scale: Float) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PersonPhoto(doubt.face ?: doubt.cutOut, null, Modifier.fillMaxSize(), Alignment.Center)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
        CardText("?", size = 26f * scale, weight = FontWeight.Bold)
    }
}

/** As tall as a photo is on the large card where there is little room. */
private val CompactPhotoHeight = 84.dp

/** How many names fit beside the face without scrolling. */
private const val DoubtOptionsShown = 3

/** One person at length: photo, role, birthday and what else they are known for. */
@Composable
private fun PersonCard(
    shown: MetaPerson,
    titleTmdbId: Int?,
    scale: Float,
    roomy: Boolean,
    showKnownFor: Boolean,
    compact: Boolean,
) {
    val posterHeight = (if (roomy) 66.dp else 50.dp) * scale
    val details by produceState<AioPersonDetails?>(null, shown.tmdbId, titleTmdbId) {
        value = shown.tmdbId?.let { AioPeople.details(it, titleTmdbId) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (showKnownFor) posterHeight + 58.dp * scale else 84.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonPhoto(
            url = shown.photo ?: details?.photo,
            name = shown.name,
            modifier = Modifier
                .size(width = 84.dp * scale, height = (if (compact) CompactPhotoHeight else if (roomy) 112.dp else 100.dp) * scale)
                .clip(RoundedCornerShape(16.dp * scale)),
        )
        Spacer(Modifier.width(12.dp * scale))
        Column(Modifier.weight(1f)) {
            CardText(shown.name, size = 17f * scale, weight = FontWeight.Bold)
            shown.role?.takeIf { it.isNotBlank() }?.let {
                CardText(it, size = 13f * scale, alpha = 0.88f)
            }
            details?.let { lifeLine(it) }?.let {
                CardText(it, size = 11f * scale, alpha = 0.66f)
            }
            if (showKnownFor) KnownForPosters(details, posterHeight, scale)
        }
    }
}

/** From the large card back to the row, where there is only room for one of them. */
@Composable
private fun BackToRow(scale: Float, onClick: () -> Unit) {
    val label = stringResource(Res.string.action_back)
    Box(
        Modifier
            .padding(end = 8.dp * scale)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 9.dp * scale, vertical = 3.dp * scale),
    ) {
        Icon(CinematicGlyphs.Back, contentDescription = label, tint = Color.White, modifier = Modifier.size(14.dp * scale))
    }
}

/** A small pill beside the heading, about the person on the large card. */
@Composable
private fun CardButton(text: String, scale: Float, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(start = 8.dp * scale)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.16f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp * scale, vertical = 4.dp * scale),
    ) {
        CardText(text, size = 11f * scale, weight = FontWeight.SemiBold, alpha = 0.9f)
    }
}

/** As many posters as fit in the row. */
@Composable
private fun KnownForPosters(details: AioPersonDetails?, posterHeight: Dp, scale: Float) {
    val titles = details?.knownFor.orEmpty()
    if (titles.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp * scale)) {
        val posterWidth = posterHeight * (2f / 3f)
        val gap = 6.dp * scale
        val room = ((maxWidth + gap) / (posterWidth + gap)).toInt().coerceAtLeast(1)
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            titles.take(room).forEach { title ->
                Box(
                    Modifier
                        .size(width = posterWidth, height = posterHeight)
                        .clip(RoundedCornerShape(7.dp * scale))
                        .background(Color.White.copy(alpha = 0.10f)),
                ) {
                    AsyncImage(
                        model = title.poster,
                        contentDescription = title.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CastTile(
    title: String,
    subtitle: String?,
    scale: Float,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    picture: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .width((if (compact) 76.dp else 88.dp) * scale)
            .sceneGlass(TileShape, if (selected) SceneGlassRimSelected else SceneGlassRim)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp * scale, vertical = 8.dp * scale),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(46.dp * scale).clip(RoundedCornerShape(13.dp * scale))) { picture() }
        Spacer(Modifier.height(4.dp * scale))
        CardText(title, size = 11f * scale, weight = FontWeight.SemiBold, centered = true)
        CardText(subtitle.orEmpty(), size = 10f * scale, alpha = 0.7f, centered = true)
    }
}

@Composable
private fun TileIcon(icon: ImageVector, scale: Float) {
    Box(
        Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp * scale))
    }
}

@Composable
private fun PersonPhoto(
    /** An address, or a picture itself. */
    url: Any?,
    name: String?,
    modifier: Modifier,
    // Faces are in the upper part of a portrait.
    alignment: Alignment = Alignment.TopCenter,
) {
    Box(modifier.background(Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(
            CinematicGlyphs.Person,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.size(24.dp),
        )
        if (url != null && url != "") {
            AsyncImage(
                model = url,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                alignment = alignment,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CardText(
    text: String,
    size: Float,
    weight: FontWeight = FontWeight.Medium,
    alpha: Float = 1f,
    centered: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        color = Color.White.copy(alpha = alpha),
        fontSize = size.sp,
        lineHeight = (size * 1.25f).sp,
        fontWeight = weight,
        textAlign = if (centered) TextAlign.Center else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The player's own glass, clearer than its menus: there is little text on it. */
@Composable
private fun Modifier.sceneGlass(shape: RoundedCornerShape, rim: Color): Modifier =
    playerLiquidGlass(
        shape = shape,
        blurRadius = 18.dp,
        refractionHeight = 10.dp,
        refractionAmount = 16.dp,
        tint = SceneGlassTint,
        fallback = SceneGlassFallback,
        backdropOpacity = 1f,
        rim = false,
        isControl = false,
    ).border(1.dp, rim, shape)

/** "Born 22 September 1988 (age 38)", or both dates of somebody who has died. */
@Composable
private fun lifeLine(details: AioPersonDetails): String? {
    val birthday = details.birthday ?: return null
    val born = formatReleaseDateForDisplay(birthday)
    details.deathday?.let { return stringResource(Res.string.scene_cast_born_died, born, formatReleaseDateForDisplay(it)) }
    val age = ageOn(aioToday(), birthday) ?: return stringResource(Res.string.scene_cast_born, born)
    return stringResource(Res.string.scene_cast_born_age, born, age)
}

/** Full years from [birthday] to [today], both ISO dates. */
internal fun ageOn(today: String, birthday: String): Int? {
    val (year, month, day) = birthday.isoDateParts() ?: return null
    val (thisYear, thisMonth, thisDay) = today.isoDateParts() ?: return null
    val hadBirthday = thisMonth > month || thisMonth == month && thisDay >= day
    return (thisYear - year - if (hadBirthday) 0 else 1).takeIf { it >= 0 }
}

private fun String.isoDateParts(): Triple<Int, Int, Int>? {
    val parts = take(10).split('-').mapNotNull { it.toIntOrNull() }
    return if (parts.size == 3) Triple(parts[0], parts[1], parts[2]) else null
}

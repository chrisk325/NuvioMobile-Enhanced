package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.nuvio.app.core.cache.rememberBackgroundImageLoader
import com.nuvio.app.core.ui.glass.LocalLiquidGlassBackdrop
import com.nuvio.app.core.ui.glass.nuvioBackdropSource
import com.nuvio.app.core.ui.glass.rememberNuvioBackdrop
import com.nuvio.app.core.ui.nuvioTypeScale
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.xray.SceneButton
import com.nuvio.app.features.xray.SceneCastState
import com.nuvio.app.features.xray.ScenePerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_pause_scenes_paused
import nuvio.composeapp.generated.resources.compose_player_pause_scenes_resume
import org.jetbrains.compose.resources.stringResource

/** How long playback stays paused before the pause screen comes up. */
internal const val PauseOverlayDelayMs = 10_000L

/** How long one scene holds before the next fades in. */
private const val SceneHoldMs = 7_000

/** The crossfade from one scene to the next. */
private const val SceneFadeMs = 2_200

/** From this width the resume button sits beside the details, below it under them. */
internal val PauseScenesWideMinWidth = 600.dp

/** How long the resume button stays before it fades away. */
private const val ResumeHintMs = 4_000L

/** What the player is doing; a change of any of these restarts the pause timer. */
internal data class PauseActivity(
    val controlsVisible: Boolean,
    val interactions: Int,
    /** The video is not paused, a panel is open, or the time line is being dragged. */
    val busy: Boolean,
)

/**
 * Runs the pause timer for as long as the player is there: [onShow] on every pause, once the paused player has been left alone for
 * [PauseOverlayDelayMs], controls up or not, and [onHide] as soon as it is touched again.
 * [onShow] is expected to hide the controls.
 */
internal suspend fun runPauseScenesTimer(
    activity: () -> PauseActivity,
    isShown: () -> Boolean,
    onShow: () -> Unit,
    onHide: () -> Unit,
) {
    snapshotFlow(activity).collectLatest { current ->
        // The controls going away because the pause screen came up is not the viewer's doing.
        if (isShown() && !current.controlsVisible && !current.busy) return@collectLatest
        onHide()
        if (current.busy) return@collectLatest
        delay(PauseOverlayDelayMs)
        onShow()
    }
}

/**
 * The Cinematic pause screen, carried over from the Nuvio TV "Cinema" player: stills from the
 * title drift slowly and crossfade into one another, with a "Paused" label top start and the
 * title's [details] over them. Everything is drawn larger than on TV, and grows with the screen,
 * so it reads on a phone.
 *
 * Taps fall through to the player, which brings the controls back; the resume button plays.
 */
@Composable
internal fun PauseScenesOverlay(
    scenes: List<String>,
    fallbackBackdrop: String?,
    sidePadding: Dp,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
    sceneCast: SceneCastState = SceneCastState(),
    sceneCastSelection: SceneCastSelection = remember { SceneCastSelection() },
    onSceneCastButton: (SceneButton) -> Unit = {},
    onSceneCastPick: (ScenePerson, MetaPerson) -> Unit = { _, _ -> },
    /** Told whether the cards of who is in the scene are up as well. */
    details: @Composable (besideSceneCast: Boolean) -> Unit,
) {
    val sceneBackdrop = rememberNuvioBackdrop()
    val stills = remember(scenes, fallbackBackdrop) {
        scenes.ifEmpty { listOfNotNull(fallbackBackdrop?.takeIf { it.isNotBlank() }) }
    }
    val imageLoader = if (stills.isEmpty()) null else rememberBackgroundImageLoader()
    var stillOnScreen by remember(stills) { mutableStateOf(stills.firstOrNull()) }
    var boundsOnScreen by remember { mutableStateOf(Rect.Zero) }
    BoxWithConstraints(
        modifier = modifier.onGloballyPositioned {
            boundsOnScreen = Rect(it.positionOnScreen(), it.size.toSize())
        },
    ) {
        // 1 on a phone, up to 1.5 on a tablet.
        val scale = (minOf(maxWidth, maxHeight) / 360.dp).coerceIn(1f, 1.5f)
        val isWide = maxWidth >= PauseScenesWideMinWidth
        val showSceneCast = !sceneCast.isEmpty && fitsPauseSceneCast(maxWidth, maxHeight)
        // Beside the cards the resume button moves up, out of their way.
        val resumeOnTop = showSceneCast && isWide
        val resumeScale = if (resumeOnTop) scale * 0.8f else scale
        val sceneGlass = if (showSceneCast && imageLoader != null) {
            rememberSceneGlassBackdrop(stillOnScreen, boundsOnScreen, imageLoader)
        } else {
            null
        }
        if (imageLoader == null) {
            // Nothing to show: dim the paused frame so the details still read.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        } else {
            // The cards' glass shows the scenes moving behind them.
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (showSceneCast && sceneGlass == null) Modifier.nuvioBackdropSource(sceneBackdrop) else Modifier)
                    .background(Color.Black),
            ) {
                SceneReel(stills = stills, imageLoader = imageLoader, onScene = { stillOnScreen = it })
            }
        }
        PauseScenesScrims()
        details(showSceneCast)
        CompositionLocalProvider(
            LocalLiquidGlassBackdrop provides
                if (stills.isEmpty()) LocalLiquidGlassBackdrop.current else sceneGlass ?: sceneBackdrop,
        ) {
            PauseSceneCast(
                state = sceneCast,
                visible = showSceneCast,
                sidePadding = sidePadding,
                topSpace = 46.dp * scale,
                selection = sceneCastSelection,
                onButton = onSceneCastButton,
                onPick = onSceneCastPick,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PausedLabel(
            scale = scale,
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(start = sidePadding, end = sidePadding, top = 28.dp * scale),
        )
        ResumeButton(
            scale = resumeScale,
            onClick = onResume,
            modifier = Modifier
                .align(
                    when {
                        resumeOnTop -> Alignment.TopEnd
                        isWide -> Alignment.BottomEnd
                        else -> Alignment.BottomCenter
                    },
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                .padding(
                    start = sidePadding,
                    end = sidePadding,
                    top = 14.dp * scale,
                    bottom = 32.dp * scale,
                ),
        )
    }
}

/**
 * Plays [stills] one after another. The next still is fetched before it fades in, so a slow
 * network never fades a scene into black. [onScene] is told of each scene halfway through its fade.
 */
@Composable
private fun SceneReel(stills: List<String>, imageLoader: ImageLoader, onScene: (String) -> Unit) {
    val context = LocalPlatformContext.current
    val currentOnScene by rememberUpdatedState(onScene)
    // The scene on screen and the one it fades in over, each keyed by its place in the reel.
    var front by remember(stills) { mutableIntStateOf(0) }
    var back by remember(stills) { mutableStateOf<Int?>(null) }
    val frontAlpha = remember(stills) { Animatable(1f) }

    LaunchedEffect(stills, imageLoader) {
        if (stills.size < 2) return@LaunchedEffect
        var index = front
        while (true) {
            delay(SceneHoldMs.toLong())
            index += 1
            val request = ImageRequest.Builder(context).data(stills[index % stills.size]).build()
            val loaded = try {
                imageLoader.execute(request) is SuccessResult
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            // Skip a still that will not load; the current scene stays.
            if (!loaded) continue
            frontAlpha.snapTo(0f)
            back = front
            front = index
            frontAlpha.animateTo(1f, tween(SceneFadeMs, easing = LinearEasing))
            back = null
        }
    }

    LaunchedEffect(stills, front) {
        if (front > 0) {
            delay(SceneFadeMs / 2L)
            currentOnScene(stills[front % stills.size])
        }
    }

    // One keyed loop, so the front scene keeps its place in its drift when it becomes the back one.
    listOfNotNull(back, front).forEach { place ->
        key(place) {
            DriftingScene(
                url = stills[place % stills.size],
                place = place,
                alpha = { if (place == front) frontAlpha.value else 1f },
                imageLoader = imageLoader,
                // A single still has nothing to cut to: it keeps drifting to and fro.
                loop = stills.size == 1,
            )
        }
    }
}

/**
 * One still, slowly pushing in and panning across its whole time on screen. Even and odd
 * scenes drift in opposite directions so the cut between them reads as a new shot.
 */
@Composable
private fun DriftingScene(
    url: String,
    place: Int,
    alpha: () -> Float,
    imageLoader: ImageLoader,
    loop: Boolean,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(loop) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = if (loop) {
                infiniteRepeatable(tween(SceneHoldMs * 3, easing = LinearEasing), RepeatMode.Reverse)
            } else {
                tween(SceneHoldMs + SceneFadeMs * 2, easing = LinearEasing)
            },
        )
    }
    val direction = if (place % 2 == 0) 1f else -1f
    AsyncImage(
        model = url,
        imageLoader = imageLoader,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress.value
                val zoom = 1.06f + 0.10f * p
                scaleX = zoom
                scaleY = zoom
                translationX = direction * size.width * 0.03f * (1f - 2f * p)
                translationY = size.height * 0.01f * (1f - 2f * p)
                this.alpha = alpha()
            },
    )
}

/** Shade the top for the label, and the start side and bottom for the details. */
@Composable
private fun PauseScenesScrims() {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.55f),
                    0.4f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.7f),
                ),
            )
            .background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.6f),
                    0.75f to Color.Transparent,
                ),
            ),
    )
}

@Composable
private fun PausedLabel(
    scale: Float,
    modifier: Modifier = Modifier,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(
            imageVector = Icons.Rounded.Pause,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.size(26.dp * scale),
        )
        Spacer(Modifier.width(8.dp * scale))
        Text(
            text = stringResource(Res.string.compose_player_pause_scenes_paused),
            style = MaterialTheme.nuvioTypeScale.titleLg.copy(
                fontSize = 21.sp * scale,
                lineHeight = 26.sp * scale,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

/** A pill that resumes playback, shown as the scenes begin and then faded away. */
@Composable
private fun ResumeButton(
    scale: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(600)
        shown = true
        delay(ResumeHintMs)
        shown = false
    }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(500)),
        exit = fadeOut(tween(700)),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(
                    start = 12.dp * scale,
                    end = 26.dp * scale,
                    top = 10.dp * scale,
                    bottom = 10.dp * scale,
                ),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp * scale)
                    .clip(CircleShape)
                    .background(Color.White),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(30.dp * scale),
                )
            }
            Spacer(Modifier.width(14.dp * scale))
            Text(
                text = stringResource(Res.string.compose_player_pause_scenes_resume),
                style = MaterialTheme.nuvioTypeScale.titleLg.copy(
                    fontSize = 20.sp * scale,
                    lineHeight = 25.sp * scale,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color.White,
            )
        }
    }
}

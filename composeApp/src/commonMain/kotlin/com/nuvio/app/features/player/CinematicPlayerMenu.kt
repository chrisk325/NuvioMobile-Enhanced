package com.nuvio.app.features.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.PlatformBackHandler

/**
 * Where menus open: [lift] above the bottom of the screen (just over the round buttons), and
 * lined up with the button they came from, [sideMargin] being the controls' own margin.
 */
internal data class CinematicMenuAnchor(val lift: Dp = 147.dp, val sideMargin: Dp = CinematicTokens.SideMargin) {
    /** The menu's right edge sits a little past its button's, as on TV (22 dp for a 40 dp margin). */
    fun menuEnd(fromEnd: Int): Dp =
        sideMargin - 18.dp + (CinematicTokens.RoundButtonSize + CinematicTokens.RoundButtonSpacing) * fromEnd
}

/** One line of a Cinematic player menu. */
internal sealed interface CinematicMenuRow {
    val key: String

    /** Something to pick, with a tick when it is the current one, or a plain command. */
    class Choice(
        override val key: String,
        val label: String,
        val checked: Boolean = false,
        val detail: String? = null,
        val onClick: () -> Unit,
    ) : CinematicMenuRow

    /** Leads to another page of the menu. */
    class Open(
        override val key: String,
        val label: String,
        val value: String? = null,
        val onClick: () -> Unit,
    ) : CinematicMenuRow

    /** The arrows change the value; a tap on the row takes the next one. [onStep] gets ±1. */
    class Stepper(
        override val key: String,
        val label: String,
        val value: String,
        val swatch: Color? = null,
        val onStep: (direction: Int) -> Unit,
    ) : CinematicMenuRow

    class Note(override val key: String, val text: String) : CinematicMenuRow

    class Divider(override val key: String) : CinematicMenuRow
}

/**
 * The menu that opens above a round player button, in frosted glass over the video. A tap outside
 * closes it; a change of [page] swaps the rows with a short fade, and [onBack] steps back a page.
 */
@Composable
internal fun CinematicPlayerMenu(
    title: String,
    page: Any,
    rows: List<CinematicMenuRow>,
    open: Boolean,
    onDismiss: () -> Unit,
    fromEnd: Int,
    anchor: CinematicMenuAnchor,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    startKey: String? = null,
    width: Dp = CinematicTokens.MenuWidth,
    // Long labels (audio tracks) wrap onto more lines instead of being cut off.
    wrapLabels: Boolean = false,
) {
    val grow by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = if (open) CinematicTokens.menuOpen else CinematicTokens.menuClose,
        label = "cinematicMenu",
    )
    val showing by remember { derivedStateOf { grow > 0f } }
    if (!open && !showing) return

    PlatformBackHandler(enabled = open) { onBack?.invoke() ?: onDismiss() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // A tap anywhere outside the menu closes it, as a click on the background does on TV.
        if (open) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }
        val menuWidth = width.coerceAtMost(maxWidth - 32.dp)
        val lift = anchor.lift
        val maxListHeight = (maxHeight - lift - 72.dp).coerceIn(120.dp, 330.dp)
        val endInset = maxOf(0.dp, minOf(anchor.menuEnd(fromEnd), maxWidth - menuWidth - 16.dp))
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = endInset, bottom = lift)
                .graphicsLayer {
                    alpha = grow
                    scaleX = 0.9f + 0.1f * grow
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(0.9f, 1f)
                }
                .width(menuWidth)
                .cinematicGlass(
                    shape = CinematicTokens.MenuShape,
                    tint = CinematicTokens.MenuGlassTint,
                    fallback = CinematicTokens.MenuFill,
                    blurRadius = CinematicTokens.MenuBlur,
                    rim = CinematicTokens.MenuRim,
                    isControl = false,
                )
                // Taps inside the menu never reach the scrim behind it.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = if (onBack != null) 4.dp else 14.dp, top = 3.dp, bottom = 4.dp)
                    .then(if (onBack != null) Modifier.clip(CircleShape).clickable(onClick = onBack) else Modifier),
            ) {
                if (onBack != null) {
                    Icon(
                        CinematicGlyphs.ChevronLeft,
                        contentDescription = null,
                        tint = CinematicTokens.MenuMuted,
                        modifier = Modifier.padding(start = 6.dp, end = 6.dp).size(12.dp),
                    )
                }
                Text(
                    text = title,
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = CinematicTokens.MenuMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            key(page) {
                val reveal = remember { Animatable(0f) }
                LaunchedEffect(Unit) { reveal.animateTo(1f, CinematicTokens.libraryFade) }
                val start = remember {
                    listOf(
                        rows.indexOfFirst { it.key == startKey },
                        rows.indexOfFirst { it is CinematicMenuRow.Choice && it.checked },
                    ).firstOrNull { it >= 0 } ?: 0
                }
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .heightIn(max = maxListHeight)
                        .graphicsLayer {
                            alpha = reveal.value
                            translationY = (1f - reveal.value) * 8.dp.toPx()
                        },
                ) {
                    items(rows, key = { it.key }) { row ->
                        when (row) {
                            is CinematicMenuRow.Choice -> MenuLine(
                                label = row.label,
                                small = row.detail,
                                ticked = row.checked,
                                wrap = wrapLabels,
                                onClick = row.onClick,
                            )
                            is CinematicMenuRow.Open -> MenuLine(
                                label = row.label,
                                small = row.value,
                                chevron = true,
                                onClick = row.onClick,
                            )
                            is CinematicMenuRow.Stepper -> MenuLine(
                                label = row.label,
                                small = row.value,
                                swatch = row.swatch,
                                onClick = { row.onStep(1) },
                                onSide = row.onStep,
                            )
                            is CinematicMenuRow.Note -> Text(
                                text = row.text,
                                style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                                color = CinematicTokens.MenuMuted,
                                modifier = Modifier.padding(start = 35.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                            )
                            is CinematicMenuRow.Divider -> Box(
                                Modifier
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Color.White.copy(alpha = 0.16f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuLine(
    label: String,
    small: String?,
    onClick: () -> Unit,
    onSide: ((Int) -> Unit)? = null,
    ticked: Boolean = false,
    chevron: Boolean = false,
    swatch: Color? = null,
    wrap: Boolean = false,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val lift by animateFloatAsState(if (pressed) 1f else 0f, CinematicTokens.press(pressed), label = "cinematicMenuPress")
    val tall = !small.isNullOrBlank()
    val content = if (pressed) CinematicTokens.TextOnLight else Color.White
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (wrap) {
                    Modifier.heightIn(min = if (tall) 50.dp else 40.dp).padding(vertical = 4.dp)
                } else {
                    Modifier.height(if (tall) 50.dp else 40.dp)
                },
            )
            .graphicsLayer {
                scaleX = 1f + 0.025f * lift
                scaleY = scaleX
            }
            .clip(CinematicTokens.MenuRowShape)
            .background(if (pressed) CinematicTokens.GlassFocused else Color.Transparent)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
    ) {
        if (ticked) {
            SideIcon(CinematicGlyphs.Tick, content, Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(16.dp))
        }
        if (swatch != null) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 11.dp)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(1.dp, CinematicTokens.MenuMuted, CircleShape),
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(
                    start = 35.dp,
                    end = when {
                        onSide != null -> 84.dp
                        chevron -> 30.dp
                        else -> 12.dp
                    },
                ),
        ) {
            Text(
                text = label,
                style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
                color = content,
                maxLines = if (wrap) 3 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (tall) {
                Text(
                    text = small.orEmpty(),
                    style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
                    color = if (pressed) CinematicTokens.MenuMutedOnLight else CinematicTokens.MenuMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onSide != null) {
            // Touch stand-ins for left and right on the remote.
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                StepArrow(CinematicGlyphs.ChevronLeft) { onSide(-1) }
                StepArrow(CinematicGlyphs.ChevronRight) { onSide(1) }
            }
        } else if (chevron) {
            SideIcon(CinematicGlyphs.ChevronRight, content, Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(12.dp))
        }
    }
}

@Composable
private fun StepArrow(icon: ImageVector, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
    }
}

@Composable
private fun SideIcon(icon: ImageVector, tint: Color, modifier: Modifier) {
    Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = modifier)
}

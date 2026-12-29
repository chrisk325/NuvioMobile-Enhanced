package com.nuvio.app.features.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * The look of the Nuvio TV "Cinema" player, carried over to mobile as the Cinematic layout: the
 * same colours, sizes and motion, so both apps read as one player.
 */
/** True while the Cinematic layout is on: the player's other panels then open in Kyant glass too. */
internal val LocalCinematicPanelGlass = staticCompositionLocalOf { false }

internal object CinematicTokens {
    val SideMargin = 40.dp
    /** The controls' own margin: close to the edges, wider only around a camera cutout in the way. */
    val ControlsMargin = 24.dp
    /** From this content width the round buttons sit beside the tray pills, under the time line. */
    val WideControlsWidth = 560.dp

    // Transport segments are painted side by side, so transparency does not stack.
    val Played = Color(0xFFF4F4F4).copy(alpha = 0.56f)
    val Buffered = Color(0xFFEBEBEB).copy(alpha = 0.40f)
    val Remaining = Color(0xFFECECEC).copy(alpha = 0.26f)

    val ControlFill = Color(0xD1202121)
    val ControlOpen = Color(0xE6787979)
    val GlassFocused = Color(0xFFE8EAEB)
    val TextOnLight = Color(0xFF111113)

    val MenuFill = Color(0xF214161A)
    val MenuMuted = Color(0xFFC4C6C5)
    val MenuMutedOnLight = Color(0xFF45474A)
    val MenuShape = RoundedCornerShape(25.dp)
    val MenuRowShape = RoundedCornerShape(22.5.dp)
    val MenuWidth = 360.dp
    /** Audio tracks carry long names (language, channels, codec, title): room for all of it. */
    val WideMenuWidth = 600.dp

    /** Tint laid over the blurred video inside a glass menu: dark enough to read, light enough to see through. */
    val MenuGlassTint = Color(0xFF111317).copy(alpha = 0.60f)
    /** Blur under the menus and trays: heavy, so the text reads over any picture. */
    val MenuBlur = 36.dp
    /** Tint for the round buttons and the metadata pill. */
    val ControlGlassTint = Color(0xFF202121).copy(alpha = 0.48f)
    val GlassRim = Color.White.copy(alpha = 0.07f)
    val MenuRim = Color.White.copy(alpha = 0.12f)

    const val PRESSED_SCALE = 0.95f

    val easeIn = CubicBezierEasing(0.42f, 0f, 1f, 1f)
    val easeOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
    val libraryFade = tween<Float>(150, easing = LinearEasing)
    val playerFade = tween<Float>(300, easing = LinearEasing)
    fun press(pressed: Boolean) = tween<Float>(80, easing = if (pressed) easeOut else easeIn)

    /** The round buttons under the timeline (subtitles, audio, more...). */
    val RoundButtonSize = 40.dp
    val RoundButtonSpacing = 12.dp
    /** The round buttons along the top (back, cast, lock...). */
    val TopButtonSize = 44.dp

    /** Menus sit this far above the round buttons. */
    val MenuGap = 12.dp

    val TimeText = TextStyle(
        fontSize = 12.25.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
}

/**
 * Glass for the Cinematic layout: the live video, blurred, under a dark [tint]. Where there is no
 * live backdrop (older Android, protected video) it falls back to a solid [fallback] fill.
 * Menus always keep their glass; controls follow "Glass Backgrounds on Controls".
 */
@Composable
internal fun Modifier.cinematicGlass(
    shape: Shape,
    tint: Color,
    fallback: Color,
    blurRadius: Dp,
    rim: Color,
    isControl: Boolean,
): Modifier {
    if (isControl && !LocalPlayerControlGlassEnabled.current) {
        return clip(shape).background(fallback, shape).border(0.75.dp, rim, shape)
    }
    return playerLiquidGlass(
        shape = shape,
        blurRadius = blurRadius,
        refractionHeight = 6.dp,
        refractionAmount = 8.dp,
        tint = tint,
        fallback = fallback,
        backdropOpacity = 1f,
        rim = false,
        isControl = false,
    ).border(0.75.dp, rim, shape)
}

/** The TV app's own symbols: a 24 x 24 grid, round ends, the same weights everywhere. */
internal object CinematicGlyphs {
    val Play by symbol("Play") {
        fill("M5.2 3.9 Q5.2 1.9 7 2.9 L20.700 10.600 Q22.4 12 20.7 13.4 L7 21.1 Q5.2 22.1 5.2 20.1 Z")
    }
    val Pause by symbol("Pause") {
        fill("M6.5 3.4 H8.5 C9.32 3.4 10 4.08 10 4.9 V19.1 C10 19.92 9.32 20.6 8.5 20.6 H6.5 C5.67 20.6 5 19.92 5 19.1 V4.9 C5 4.08 5.67 3.4 6.5 3.4 Z M15.5 3.4 H17.5 C18.32 3.4 19 4.08 19 4.9 V19.1 C19 19.92 18.32 20.6 17.5 20.6 H15.5 C14.68 20.6 14 19.920 14 19.1 V4.9 C14 4.08 14.68 3.4 15.5 3.4 Z")
    }
    val PauseRing by symbol("PauseRing") {
        line(2.4f, "M2.3 12 A9.7 9.7 0 1 0 21.7 12 A9.7 9.7 0 1 0 2.3 12 Z")
        fill("M8.3 7.7 H10.3 C10.52 7.7 10.7 7.88 10.7 8.1 V15.9 C10.7 16.12 10.52 16.3 10.3 16.3 H8.3 C8.08 16.3 7.9 16.12 7.9 15.9 V8.1 C7.9 7.88 8.08 7.7 8.3 7.7 Z M13.7 7.7 H15.7 C15.92 7.7 16.1 7.88 16.1 8.1 V15.9 C16.1 16.12 15.92 16.3 15.7 16.3 H13.7 C13.48 16.3 13.3 16.12 13.3 15.9 V8.1 C13.3 7.88 13.48 7.7 13.7 7.7 Z")
    }
    val Layers by symbol("Layers") {
        fill("M11 2.900 Q12 2.4 13 2.9 L21.2 7.2 Q22.4 8 21.2 8.8 L13 13.1 Q12 13.6 11 13.1 L2.8 8.800 Q1.6 8 2.8 7.2 Z")
        line(1.8f, "M3 12.4 L11.2 16.6 Q12 17 12.8 16.6 L21 12.4 M3 16.6 L11.2 20.8 Q12 21.2 12.8 20.8 L21 16.6")
    }
    val Episodes by symbol("Episodes") {
        line(2f, "M6 4.200 H18")
        line(2.1f, "M5.8 7.4 H18.2 C19.85 7.4 21.2 8.75 21.2 10.4 V17.4 C21.2 19.05 19.85 20.4 18.2 20.4 H5.8 C4.15 20.4 2.8 19.05 2.8 17.4 V10.4 C2.8 8.75 4.15 7.4 5.8 7.4 Z")
    }
    val Captions by symbol("Captions") {
        line(2.3f, "M6.200 4 H17.8 Q21 4 21 7.2 V13.8 Q21 17 17.8 17 H12.8 L8.6 20.8 V17 H6.2 Q3 17 3 13.8 V7.2 Q3 4 6.2 4 Z")
        line(1.2f, "M7 10.4 H11.6 M14 10.4 H17 M7 13.2 H9.6 M12 13.2 H17")
    }
    val AudioRing by symbol("AudioRing") {
        line(2.6f, "M2.4 12 A9.6 9.6 0 1 0 21.6 12 A9.6 9.6 0 1 0 2.4 12 Z")
        line(1.05f, "M6.900 11 V13 M8.6 9.8 V14.2 M10.3 8.6 V15.4 M12 7 V17 M13.7 9.2 V14.8 M15.4 8.4 V15.6 M17.1 10.8 V13.2")
    }
    val More by symbol("More") {
        fill("M2.7 12 A2.1 2.1 0 1 0 6.9 12 A2.1 2.1 0 1 0 2.7 12 Z M9.9 12 A2.1 2.1 0 1 0 14.1 12 A2.1 2.1 0 1 0 9.9 12 Z M17.1 12 A2.1 2.1 0 1 0 21.3 12 A2.1 2.1 0 1 0 17.1 12 Z")
    }
    val Tick by symbol("Tick") {
        line(3.1f, "M4 13.3 L9.8 19.8 L19.8 4.5")
    }
    val ChevronRight by symbol("ChevronRight", mirror = true) {
        line(3.2f, "M7.700 4 L16 12 L7.7 20")
    }
    val ChevronLeft by symbol("ChevronLeft", mirror = true) {
        line(3.2f, "M16.3 4 L8 12 L16.3 20")
    }
    val Back by symbol("Back") {
        line(3f, "M13.6 3.2 L10.4 12 L13.6 20.8")
    }
    val Lock by symbol("Lock") {
        line(2.2f, "M7.5 10.6 V7.2 A4.5 4.5 0 0 1 16.5 7.2 V10.6")
        fill("M6.8 10.1 H17.2 C18.63 10.1 19.8 11.27 19.8 12.7 V19 C19.8 20.43 18.63 21.6 17.2 21.6 H6.8 C5.37 21.6 4.2 20.43 4.2 19 V12.7 C4.2 11.27 5.37 10.1 6.8 10.1 Z")
    }
    val People by symbol("People") {
        fill("M5.5 7.8 A3.5 3.8 0 1 0 12.5 7.8 A3.5 3.8 0 1 0 5.5 7.8 Z")
        fill("M2 18.600 C2.3 14.9 5.2 13.2 9 13.2 C12.8 13.2 15.700 14.9 16 18.6 Q16 19.8 14.8 19.8 H3.2 Q2 19.8 2 18.600 Z")
        fill("M14.3 8.8 A2.7 3 0 1 0 19.7 8.8 A2.7 3 0 1 0 14.3 8.8 Z")
        fill("M17.700 19.4 H21 Q22.2 19.4 22.2 18.2 C21.9 15.3 19.9 13.7 17 13.700 Q16.2 13.7 15.6 13.9 C17 15.2 17.8 17 17.7 19.4 Z")
    }
    val Replay by symbol("Replay") {
        line(2.4f, "M19.2 7.8 A8.6 8.6 0 1 0 20.6 12")
        fill("M20.4 2.700 Q21.5 2.2 21.5 3.4 V9 Q21.5 9.9 20.6 9.9 H15 Q13.800 9.9 14.7 9 Z")
    }
    val Forward by symbol("Forward", mirror = false) {
        line(2.4f, "M4.8 7.8 A8.6 8.6 0 1 1 3.4 12")
        fill("M3.6 2.700 Q2.5 2.2 2.5 3.4 V9 Q2.5 9.9 3.4 9.9 H9 Q10.200 9.9 9.3 9 Z")
    }

    val Info by symbol("Info") {
        line(2.5f, "M2.4 12 A9.6 9.6 0 1 0 21.6 12 A9.6 9.6 0 1 0 2.4 12 Z")
        fill("M10.75 7.7 A1.35 1.35 0 1 0 13.45 7.7 A1.35 1.35 0 1 0 10.75 7.7 Z")
        line(1.75f, "M10.6 11 H12.2 V16.3 M10.2 16.3 H14.2")
    }
    val Eye by symbol("Eye") {
        line(1.9f, "M1.8 12 C4.2 7.700 7.8 5.3 12 5.3 C16.2 5.3 19.8 7.7 22.2 12 C19.8 16.3 16.2 18.7 12 18.7 C7.8 18.7 4.2 16.3 1.8 12 Z")
        fill("M8.7 12 A3.3 3.3 0 1 0 15.3 12 A3.3 3.3 0 1 0 8.7 12 Z")
    }
    val History by symbol("History") {
        line(2.2f, "M4.4 6.6 A9.400 9.4 0 1 1 2.700 13")
        line(2.1f, "M4 2.600 V7.2 H8.6 M12.2 7 V12.4 L15.800 14.4")
    }
    val Person by symbol("Person") {
        line(2.08f, "M2.04 12 A9.96 9.96 0 1 0 21.96 12 A9.96 9.96 0 1 0 2.04 12 Z")
        fill("M8.33 9.92 A3.67 4.01 0 1 0 15.67 9.92 A3.67 4.01 0 1 0 8.33 9.92 Z")
        fill("M5.1 18.15 C6.9 16.5 9.3 15.700 12 15.7 C14.7 15.7 17.1 16.5 18.9 18.15 A9.24 9.24 0 0 1 5.1 18.15 Z")
    }

    private fun symbol(name: String, mirror: Boolean = false, draw: ImageVector.Builder.() -> Unit) =
        lazy {
            ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).apply(draw).build()
        }

    private val Ink = SolidColor(Color.White)

    private fun ImageVector.Builder.fill(path: String) {
        addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = Ink)
    }

    private fun ImageVector.Builder.line(width: Float, path: String) {
        addPath(
            addPathNodes(path),
            stroke = Ink,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
}

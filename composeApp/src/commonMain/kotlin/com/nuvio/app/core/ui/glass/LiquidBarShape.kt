package com.nuvio.app.core.ui.glass

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.nuvio.app.core.ui.jelly.JellyDetachedGap
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The navigation bar's silhouette: a tab pill and a circle that behave like two drops of the same
 * liquid. As [open] falls from 1 to 0 the pill draws back from the circle until it is a circle
 * itself, one at either end of the bar.
 *
 * It is one shape rather than two surfaces, so blur, refraction, tint and rim light all follow
 * the neck and nothing is drawn twice where the drops overlap.
 *
 * @param bridge pulls the drops together for as long as the selection crosses between them: a neck
 * forms, carries it over, then thins and pinches off.
 */
internal data class LiquidBarShape(
    val open: Float,
    val bridge: Float,
    val cornerRadiusPercent: Int,
    val mirrored: Boolean,
) : Shape {
    private var cachedSize = Size.Unspecified
    private var cachedDensity = 0f
    private var cachedSilhouette: LiquidBarSilhouette? = null

    /** Shared by everything that is drawn of it in a frame. */
    fun silhouette(size: Size, density: Density): LiquidBarSilhouette {
        cachedSilhouette?.let { if (cachedSize == size && cachedDensity == density.density) return it }
        return liquidBarSilhouette(
            width = size.width,
            height = size.height,
            cornerRadius = size.minDimension * cornerRadiusPercent / 100f,
            open = open,
            bridge = bridge,
            unit = density.density,
            mirrored = mirrored,
        ).also {
            cachedSize = size
            cachedDensity = density.density
            cachedSilhouette = it
        }
    }

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val silhouette = silhouette(size, density)
        return if (silhouette.whole) {
            Outline.Rounded(
                RoundRect(0f, 0f, size.width, size.height, CornerRadius(silhouette.cornerRadius)),
            )
        } else {
            Outline.Generic(silhouette.path)
        }
    }
}

/**
 * Measured left to right, whichever way [mirrored] draws it.
 *
 * @property bodyEnd right edge of the tab pill; the full width once the drops are one.
 * @property neckX where the neck is thinnest.
 * @property neckReach half the distance between the corner centres the neck connects.
 * @property neckHalf half the neck's thickness, measured from those centres.
 * @property neckFillet radius of the curve on either side of the neck; 0 while there is none.
 */
internal class LiquidBarSilhouette(
    val width: Float,
    val height: Float,
    val cornerRadius: Float,
    val bodyEnd: Float,
    val mirrored: Boolean,
    val neckX: Float = 0f,
    val neckReach: Float = 0f,
    val neckHalf: Float = 0f,
    val neckFillet: Float = 0f,
) {
    val whole: Boolean get() = bodyEnd >= width
    val joined: Boolean get() = neckFillet > 0f

    val path: Path by lazy(LazyThreadSafetyMode.NONE) {
        when {
            whole -> Path().apply { addBlock(0f, width) }
            joined -> joinedPath()
            else -> Path().apply {
                addBlock(0f, bodyEnd)
                addBlock(width - height, width)
            }
        }
    }

    private fun Path.addBlock(start: Float, end: Float) {
        addRoundRect(
            RoundRect(
                left = if (mirrored) width - end else start,
                top = 0f,
                right = if (mirrored) width - start else end,
                bottom = height,
                cornerRadius = CornerRadius(cornerRadius),
            ),
        )
    }

    private fun joinedPath(): Path = Path().apply {
        fun x(value: Float) = if (mirrored) width - value else value
        fun arc(centerX: Float, centerY: Float, radius: Float, start: Float, sweep: Float) {
            arcTo(
                rect = Rect(center = Offset(x(centerX), centerY), radius = radius),
                startAngleDegrees = if (mirrored) 180f - start else start,
                sweepAngleDegrees = if (mirrored) -sweep else sweep,
                forceMoveTo = false,
            )
        }

        val radius = cornerRadius
        val top = radius
        val bottom = height - radius
        val bodyX = neckX - neckReach
        val circleX = neckX + neckReach
        val filletOffset = neckHalf + neckFillet
        val angle = (atan2(filletOffset, neckReach) * 180.0 / PI).toFloat()

        moveTo(x(radius), 0f)
        lineTo(x(bodyX), 0f)
        arc(bodyX, top, radius, -90f, 90f - angle)
        arc(neckX, top - filletOffset, neckFillet, 180f - angle, 2f * angle - 180f)
        arc(circleX, top, radius, angle - 180f, 90f - angle)
        lineTo(x(width - radius), 0f)
        arc(width - radius, top, radius, -90f, 90f)
        lineTo(x(width), bottom)
        arc(width - radius, bottom, radius, 0f, 90f)
        lineTo(x(circleX), height)
        arc(circleX, bottom, radius, 90f, 90f - angle)
        arc(neckX, bottom + filletOffset, neckFillet, -angle, 2f * angle - 180f)
        arc(bodyX, bottom, radius, angle, 90f - angle)
        lineTo(x(radius), height)
        arc(radius, bottom, radius, 90f, 90f)
        lineTo(x(0f), top)
        arc(radius, top, radius, 180f, 90f)
        close()
    }
}

internal fun liquidBarSilhouette(
    width: Float,
    height: Float,
    cornerRadius: Float,
    open: Float,
    bridge: Float,
    unit: Float,
    mirrored: Boolean,
): LiquidBarSilhouette {
    fun whole() = LiquidBarSilhouette(width, height, cornerRadius, bodyEnd = width, mirrored = mirrored)

    val travel = width - 2f * height - JellyDetachedGap * unit
    // Not laid out yet, or too narrow to hold two drops.
    if (height <= 0f || travel <= 0f) return whole()

    val apart = height + travel * open.coerceAtLeast(0f)
    val touching = width - height * BridgedOverlap
    val bodyEnd = maxOf(apart, apart + (touching - apart) * bridge.coerceIn(0f, 1f))

    val space = width - height - bodyEnd
    val centers = space + 2f * cornerRadius
    if (centers <= 0f) return whole()

    // Only round ends attract each other from a distance; flat ones simply meet.
    val reach = if (cornerRadius >= height * 0.45f) NeckReach * unit else 0f
    if (space >= reach) return LiquidBarSilhouette(width, height, cornerRadius, bodyEnd, mirrored)

    val halfCenters = centers / 2f
    val neckHalf = if (space > 0f) {
        cornerRadius * NeckAtContact * sqrt(1f - space / reach)
    } else {
        val notch = sqrt((cornerRadius * cornerRadius - halfCenters * halfCenters).coerceAtLeast(0f))
        val merged = 1f - halfCenters / cornerRadius
        notch + (cornerRadius - notch) * (NeckAtContact + (1f - NeckAtContact) * merged)
    }
    // Less than half a pixel of notch left: the drops are one.
    if (cornerRadius - neckHalf < 0.5f) return whole()

    val fillet = (halfCenters * halfCenters + neckHalf * neckHalf - cornerRadius * cornerRadius) /
        (2f * (cornerRadius - neckHalf))
    if (fillet <= 0.01f) return LiquidBarSilhouette(width, height, cornerRadius, bodyEnd, mirrored)
    return LiquidBarSilhouette(
        width = width,
        height = height,
        cornerRadius = cornerRadius,
        bodyEnd = bodyEnd,
        mirrored = mirrored,
        neckX = bodyEnd + space / 2f,
        neckReach = halfCenters,
        neckHalf = neckHalf,
        neckFillet = fillet,
    )
}

/** How close (dp) round ends get before surface tension connects them. Below the resting gap. */
private const val NeckReach = 6f

/** Neck thickness at the moment the drops touch, as a share of their height. */
private const val NeckAtContact = 0.55f

/** Overlap while the selection crosses, as a share of the bar's height. 1 would only just touch. */
private const val BridgedOverlap = 0.92f

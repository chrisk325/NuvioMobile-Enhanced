package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.NuvioMotion
import com.nuvio.app.core.ui.horizontalGlideScroll
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_LETTERBOXD
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_MAL
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_average_score
import org.jetbrains.compose.resources.stringResource

/** A rating out of 100, whatever its site rates out of. */
internal fun MetaExternalRating.outOfHundred(): Double = when (source) {
    PROVIDER_IMDB, PROVIDER_MAL -> value * 10
    PROVIDER_LETTERBOXD -> value * 20
    else -> value
}.coerceIn(0.0, 100.0)

/** What the sites think of the title on the whole, out of 100. Null without any rating. */
internal fun averageScore(ratings: List<MetaExternalRating>): Int? =
    ratings.takeIf { it.isNotEmpty() }?.map { it.outOfHundred() }?.average()?.roundToInt()

private val DialSize = 92.dp

private val DialRingWidth = 6.dp

private val LowScore = Color(0xFFFF5A3C)
private val FairScore = Color(0xFFFFBE3C)
private val HighScore = Color(0xFF45D982)

internal fun scoreColor(score: Int): Color = if (score < 62) {
    lerp(LowScore, FairScore, ((score - 35) / 27f).coerceIn(0f, 1f))
} else {
    lerp(FairScore, HighScore, ((score - 62) / 23f).coerceIn(0f, 1f))
}

/**
 * The average of [ratings] in a ring that is as full as the score is high. The only rating of a title is
 * shown as its site gives it, with the site's logo, and opens the title's page there.
 */
@Composable
internal fun DetailScoreDial(ratings: List<Pair<RatingVisuals, MetaExternalRating>>, modifier: Modifier = Modifier) {
    val score = remember(ratings) { averageScore(ratings.map { it.second }) } ?: return
    // The ring fills up when it is first seen, and not each time it is scrolled back to.
    var filled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { filled = true }
    val sweep = animateFloatAsState(
        targetValue = if (filled) score / 100f else 0f,
        animationSpec = NuvioMotion.emphasized(),
        label = "detail_score",
    )
    val only = ratings.singleOrNull()
    val numberStyle = MaterialTheme.typography.headlineMedium.copy(
        fontSize = 30.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
    )
    val description = stringResource(Res.string.details_average_score, score)
    Box(
        modifier = modifier
            .size(DialSize)
            .drawWithCache {
                val color = scoreColor(score)
                val stroke = Stroke(width = DialRingWidth.toPx(), cap = StrokeCap.Round)
                val inset = stroke.width / 2f
                val ringRadius = size.minDimension / 2f - inset
                val arcTopLeft = Offset(inset, inset)
                val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
                val ring = Brush.linearGradient(
                    colors = listOf(scoreColor(score - 18), lerp(color, Color.White, 0.12f)),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, 0f),
                )
                onDrawBehind {
                    drawCircle(Color.White.copy(alpha = 0.14f), radius = ringRadius, style = stroke)
                    drawArc(
                        brush = ring,
                        startAngle = -90f,
                        sweepAngle = 360f * sweep.value,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = stroke,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (only != null) {
            val (visuals, rating) = only
            Column(
                modifier = Modifier
                    .clip(CircleShape)
                    .ratingActions(visuals, rating)
                    .size(DialSize - DialRingWidth * 2),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Text(text = visuals.format(rating.value), style = numberStyle, color = Color.White, maxLines = 1)
                RatingLogo(visuals = visuals, rating = rating, height = 14.dp)
            }
        } else {
            Text(
                text = score.toString(),
                style = numberStyle,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
            )
        }
    }
}

/** The narrowest a rating gets in the strip, which is also as much as a finger needs. */
private val StripCellMinWidth = 48.dp

/** For a few ratings not to drift apart on wide panels. */
private val StripCellMaxWidth = 120.dp

private val StripLogoHeight = 17.dp

/** As high as the tallest logos, for all of them to be centred on one line. */
private val StripLogoBoxHeight = 24.dp

private val StripCellShape = RoundedCornerShape(12.dp)

/**
 * How wide each of [count] ratings is in a strip of [width]. They share it when they all fit in it. Else they are as
 * wide as leaves the last one in sight cut in half, for it to be seen that there are more.
 */
internal fun scoreStripCellWidth(count: Int, width: Dp, minWidth: Dp, maxWidth: Dp): Dp {
    if (minWidth * count <= width) return minOf(width / count, maxOf(minWidth, maxWidth))
    val whole = (width / minWidth - 0.5f).toInt().coerceAtLeast(1)
    return maxOf(width / (whole + 0.5f), minWidth)
}

/** All the ratings in one line between two rules, each under its site's logo. It scrolls when they don't all fit. */
@Composable
internal fun DetailScoreStrip(ratings: List<Pair<RatingVisuals, MetaExternalRating>>, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(DetailInfoDivider))
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minWidth = StripCellMinWidth * scale
            val cellWidth = scoreStripCellWidth(ratings.size, maxWidth, minWidth, StripCellMaxWidth * scale)
            val scrollState = rememberScrollState()
            Row(
                modifier = if (minWidth * ratings.size > maxWidth) {
                    Modifier.ratingsEdgeFade(scrollState).horizontalGlideScroll(scrollState)
                } else {
                    Modifier
                },
            ) {
                ratings.forEach { (visuals, rating) ->
                    ScoreStripCell(visuals = visuals, rating = rating, modifier = Modifier.width(cellWidth))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(DetailInfoDivider))
    }
}

@Composable
private fun ScoreStripCell(visuals: RatingVisuals, rating: MetaExternalRating, modifier: Modifier) {
    Column(
        modifier = modifier
            .clip(StripCellShape)
            .ratingActions(visuals, rating)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.heightIn(min = StripLogoBoxHeight), contentAlignment = Alignment.Center) {
            RatingLogo(visuals = visuals, rating = rating, height = StripLogoHeight)
        }
        Text(
            text = visuals.format(rating.value),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            ),
            color = Color.White,
            maxLines = 1,
            softWrap = false,
        )
    }
}

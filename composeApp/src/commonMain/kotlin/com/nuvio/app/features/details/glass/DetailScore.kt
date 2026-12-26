package com.nuvio.app.features.details.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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

private val DialSize = 100.dp

/** From the dial's edge to its ring, for the ring's glow. */
private val DialRingInset = 7.dp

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
 * The average of [ratings] in a glowing ring that is as full as the score is high. The only rating of a title is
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
                val radius = size.minDimension / 2f
                val stroke = Stroke(width = DialRingWidth.toPx(), cap = StrokeCap.Round)
                val inset = DialRingInset.toPx() + stroke.width / 2f
                val ringRadius = radius - inset
                val arcTopLeft = Offset(inset, inset)
                val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
                val glow = Brush.radialGradient(
                    0f to color.copy(alpha = 0.10f),
                    0.55f to color.copy(alpha = 0.16f),
                    0.83f to color.copy(alpha = 0.40f),
                    1f to color.copy(alpha = 0f),
                    center = Offset(radius, radius),
                    radius = radius,
                )
                val ring = Brush.linearGradient(
                    colors = listOf(scoreColor(score - 18), lerp(color, Color.White, 0.12f)),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, 0f),
                )
                onDrawBehind {
                    drawCircle(glow)
                    drawCircle(Color.Black.copy(alpha = 0.26f), radius = ringRadius)
                    drawCircle(Color.White.copy(alpha = 0.16f), radius = ringRadius, style = stroke)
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
                    .size(DialSize - (DialRingInset + DialRingWidth) * 2),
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

private val ScorePillHeight = 30.dp
private val ScorePillGap = 6.dp
private val ScorePillMinWidth = 64.dp
private val ScorePillMaxWidth = 88.dp

/** How many pills of at least [minWidth] go in a row, for no row to be left with a single one of many. */
internal fun scorePillColumns(count: Int, width: Dp, minWidth: Dp): Int {
    val fitting = ((width + ScorePillGap) / (minWidth + ScorePillGap)).toInt().coerceIn(1, 4)
    return if (fitting == 4 && count in 5..6) 3 else fitting
}

/** Each rating in a pill of its own, all of them of one size. */
@Composable
internal fun DetailScorePills(ratings: List<Pair<RatingVisuals, MetaExternalRating>>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = scorePillColumns(ratings.size, maxWidth, ScorePillMinWidth * scale)
        val pillWidth = minOf((maxWidth - ScorePillGap * (columns - 1)) / columns, ScorePillMaxWidth * scale * (4f / columns))
        Column(verticalArrangement = Arrangement.spacedBy(ScorePillGap)) {
            ratings.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(ScorePillGap)) {
                    row.forEach { (visuals, rating) ->
                        ScorePill(
                            visuals = visuals,
                            rating = rating,
                            modifier = Modifier.width(pillWidth).height(ScorePillHeight * scale),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScorePill(visuals: RatingVisuals, rating: MetaExternalRating, modifier: Modifier) {
    Row(
        modifier = modifier
            .detailGlassControl()
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .ratingActions(visuals, rating),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        RatingLogo(visuals = visuals, rating = rating, height = 14.dp)
        Text(
            text = visuals.format(rating.value),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            ),
            color = Color.White,
            maxLines = 1,
            softWrap = false,
        )
    }
}

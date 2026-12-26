package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.details.components.ImdbRatingSourceLabel
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.RottenTomatoesStatus
import com.nuvio.app.features.mdblist.rottenTomatoesStatus
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_open_rating
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The ratings a title's page shows: the chosen providers' with MDBList on, else IMDb's alone. */
internal fun overallRatings(
    meta: MetaDetails,
    showOverallRatings: Boolean,
    isMdbListActive: Boolean,
): List<MetaExternalRating> = when {
    isMdbListActive -> meta.externalRatings
    showOverallRatings -> meta.imdbRating?.toDoubleOrNull()
        ?.takeIf { it > 0.0 }
        ?.let { listOf(MetaExternalRating(source = PROVIDER_IMDB, value = it)) }
        .orEmpty()
    else -> emptyList()
}

/**
 * Every rating of the title in one glass pill that scrolls sideways when they don't all fit.
 * Each opens the title's page at the site it is from; holding one copies it.
 */
@Composable
internal fun DetailRatingsPill(
    ratings: List<MetaExternalRating>,
    modifier: Modifier = Modifier,
    topSpacing: Dp = 0.dp,
) {
    val ordered = remember(ratings) { orderedRatings(ratings) }
    AnimatedVisibility(
        visible = ordered.isNotEmpty(),
        modifier = modifier,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(top = topSpacing)
                .fillMaxWidth()
                .height(RatingsPillHeight)
                .detailGlassSurface(shape = CircleShape),
        ) {
            val scrollState = rememberScrollState()
            Row(
                modifier = Modifier
                    .ratingsEdgeFade(scrollState)
                    .horizontalScroll(scrollState)
                    // Ratings that all fit are spread over the pill.
                    .widthIn(min = maxWidth)
                    .height(RatingsPillHeight)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ordered.forEachIndexed { index, (visuals, rating) ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .size(width = 1.dp, height = 18.dp)
                                .background(Color.White.copy(alpha = 0.16f)),
                        )
                    }
                    RatingPillItem(visuals = visuals, rating = rating)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RatingPillItem(visuals: RatingVisuals, rating: MetaExternalRating) {
    val links = LocalDetailTitleLinks.current
    val copy = rememberDetailCopy()
    val value = visuals.format(rating.value)
    val textStyle = MaterialTheme.typography.titleMedium.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
    )
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .then(
                if (links != null) {
                    Modifier.combinedClickable(
                        onClickLabel = stringResource(Res.string.details_open_rating, visuals.displayName),
                        role = Role.Button,
                        onLongClick = { copy("${visuals.displayName} $value") },
                        onClick = { links.openRating(rating) },
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (visuals.source == PROVIDER_IMDB && !AppFeaturePolicy.imdbRatingLogoEnabled) {
            ImdbRatingSourceLabel(storeTextStyle = textStyle)
        } else {
            val certified = when (rating.rottenTomatoesStatus) {
                RottenTomatoesStatus.CERTIFIED_FRESH, RottenTomatoesStatus.VERIFIED_HOT -> true
                else -> false
            }
            val logoHeight = if (certified) 26.dp else 20.dp
            Image(
                painter = painterResource(visuals.logoFor(rating)),
                contentDescription = visuals.displayName,
                modifier = Modifier
                    .width(maxOf(visuals.logoWidth * 1.2f, logoHeight))
                    .height(logoHeight),
            )
        }
        Text(
            text = value,
            style = textStyle,
            color = visuals.valueColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Fades the pill's ends out where there are more ratings to scroll to. */
internal fun Modifier.ratingsEdgeFade(state: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 32.dp.toPx().coerceAtMost(size.width / 3f)
        // Scrolling runs the other way in right-to-left layouts, and what is drawn doesn't.
        val rtl = layoutDirection == LayoutDirection.Rtl
        if (if (rtl) state.canScrollForward else state.canScrollBackward) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startX = 0f,
                    endX = fade,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
        if (if (rtl) state.canScrollBackward else state.canScrollForward) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startX = size.width - fade,
                    endX = size.width,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

internal val RatingsPillHeight = 54.dp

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
import com.nuvio.app.core.ui.horizontalGlideScroll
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
                    .horizontalGlideScroll(scrollState)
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

@Composable
private fun RatingPillItem(visuals: RatingVisuals, rating: MetaExternalRating) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .ratingActions(visuals, rating)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        RatingLogo(visuals = visuals, rating = rating, height = 20.dp)
        Text(
            text = visuals.format(rating.value),
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.sp,
            ),
            color = visuals.valueColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Opens the title's page at the site a rating is from, or copies the rating when held. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.ratingActions(visuals: RatingVisuals, rating: MetaExternalRating): Modifier {
    val links = LocalDetailTitleLinks.current ?: return this
    val copy = rememberDetailCopy()
    return combinedClickable(
        onClickLabel = stringResource(Res.string.details_open_rating, visuals.displayName),
        role = Role.Button,
        onLongClick = { copy("${visuals.displayName} ${visuals.format(rating.value)}") },
        onClick = { links.openRating(rating) },
    )
}

/** The logo of the site a rating is from, or its name where the logo may not be shown. */
@Composable
internal fun RatingLogo(visuals: RatingVisuals, rating: MetaExternalRating, height: Dp) {
    if (visuals.source == PROVIDER_IMDB && !AppFeaturePolicy.imdbRatingLogoEnabled) {
        val style = if (height < 20.dp) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium
        ImdbRatingSourceLabel(storeTextStyle = style.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.sp))
        return
    }
    val certified = when (rating.rottenTomatoesStatus) {
        RottenTomatoesStatus.CERTIFIED_FRESH, RottenTomatoesStatus.VERIFIED_HOT -> true
        else -> false
    }
    val logoHeight = if (certified) height * 1.3f else height
    Image(
        painter = painterResource(visuals.logoFor(rating)),
        contentDescription = visuals.displayName,
        modifier = Modifier
            // The widths are those of logos 16 dp high, which are shown a little narrower than they could be.
            .width(maxOf(visuals.logoWidth * (height / 16.dp) * 0.96f, logoHeight))
            .height(logoHeight),
    )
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

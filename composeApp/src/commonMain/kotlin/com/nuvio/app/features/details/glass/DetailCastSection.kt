package com.nuvio.app.features.details.glass

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.CardRowSheen
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.rememberCardRowMotion
import com.nuvio.app.core.ui.rememberLookAheadRowState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.features.cinema.LocalCinemaCard
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.castAvatarSharedTransitionKey
import com.nuvio.app.features.details.components.DetailSection
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
fun DetailCastSection(
    cast: List<MetaPerson>,
    modifier: Modifier = Modifier,
    crew: List<MetaPerson> = emptyList(),
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
    onCastClick: ((MetaPerson, String?) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    if (cast.isEmpty() && crew.isEmpty()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        if (cast.isNotEmpty()) {
            DetailSection(
                title = stringResource(Res.string.settings_meta_cast),
                showHeader = showHeader,
            ) {
                PeopleRow(
                    people = cast,
                    keyPrefix = "cast",
                    occurrenceOffset = 0,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onCastClick = onCastClick,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
        if (crew.isNotEmpty()) {
            DetailSection(
                title = stringResource(Res.string.details_crew),
                // Below the cast the crew needs its own title to tell the two rows apart.
                showHeader = showHeader || cast.isNotEmpty(),
            ) {
                PeopleRow(
                    people = crew,
                    keyPrefix = "crew",
                    // Keeps shared-element keys apart from the cast's when a person is in both.
                    occurrenceOffset = cast.size,
                    horizontalScrollPadding = horizontalScrollPadding,
                    onCastClick = onCastClick,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
private fun PeopleRow(
    people: List<MetaPerson>,
    keyPrefix: String,
    occurrenceOffset: Int,
    horizontalScrollPadding: Dp,
    onCastClick: ((MetaPerson, String?) -> Unit)?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    BoxWithConstraints {
        val sizing = castSectionSizing(maxWidth.value)

        val glide = rememberRowGlideFlingBehavior()
        val rowState = rememberLookAheadRowState()
        val motion = rememberCardRowMotion(rowState)
        LazyRow(
            flingBehavior = glide,
            state = rowState,
            modifier = Modifier
                .nuvioHorizontalScrollBleed(horizontalScrollPadding)
                .detailRowFade(horizontalScrollPadding)
                .fillMaxWidth()
                .releaseGlideOnTouch(glide)
                .cardRowMotion(motion),
            contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
            horizontalArrangement = Arrangement.spacedBy(sizing.avatarGap),
            verticalAlignment = Alignment.Top,
        ) {
            itemsIndexed(
                items = people,
                key = { index, person -> "$keyPrefix-${person.name}-${person.role.orEmpty()}-${person.photo.orEmpty()}-$index" },
            ) { index, person ->
                val sharedTransitionKey = person.tmdbId
                    ?.takeIf { it > 0 }
                    ?.let { castAvatarSharedTransitionKey(it, occurrenceIndex = occurrenceOffset + index) }
                CardRowItem(motion, index) {
                    CastItem(
                        person = person,
                        sharedTransitionKey = sharedTransitionKey,
                        sizing = sizing,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        onClick = if (onCastClick != null && person.tmdbId != null && person.tmdbId > 0) {
                            { onCastClick(person, sharedTransitionKey) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
private fun CastItem(
    person: MetaPerson,
    modifier: Modifier = Modifier,
    sharedTransitionKey: String? = null,
    sizing: CastSectionSizing,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    onClick: (() -> Unit)? = null,
) {
    val avatarCacheKey = sharedTransitionKey
    val platformContext = LocalPlatformContext.current
    val avatarRequest = if (!person.photo.isNullOrBlank() && !avatarCacheKey.isNullOrBlank()) {
        remember(platformContext, person.photo, avatarCacheKey) {
            ImageRequest.Builder(platformContext)
                .data(person.photo)
                .memoryCacheKey(avatarCacheKey)
                .placeholderMemoryCacheKey(avatarCacheKey)
                .diskCacheKey(person.photo)
                .build()
        }
    } else {
        null
    }

    // A shared element is measured unscaled, so from a page still shown as a card the avatar crossfades.
    val cinemaCard = LocalCinemaCard.current
    val avatarSharedElementModifier = if (
        (cinemaCard == null || cinemaCard.isFullScreen) &&
            sharedTransitionScope != null &&
            animatedVisibilityScope != null &&
            !sharedTransitionKey.isNullOrBlank()
    ) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                sharedContentState = rememberSharedContentState(
                    key = sharedTransitionKey,
                ),
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    } else {
        Modifier
    }

    val openHoldMenu = LocalDetailHoldMenu.current
    val haptics = LocalHapticFeedback.current
    val copy = rememberDetailCopy()
    val placement = rememberDetailHoldPlacement()
    val viewLabel = stringResource(Res.string.details_hold_view_person)
    val copyLabel = stringResource(Res.string.details_copy_name)
    Column(
        modifier = modifier
            .width(sizing.itemWidth)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                enabled = onClick != null || openHoldMenu != null,
                onLongClick = openHoldMenu?.let { open ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        open(
                            DetailHoldTarget(
                                title = person.name,
                                imageUrl = person.photo,
                                anchor = placement.anchor(person.photo, cornerRadius = sizing.avatarSize / 2),
                                actions = buildList {
                                    onClick?.let {
                                        add(PosterZoomOverlayAction(Icons.Rounded.Person, viewLabel, onSelected = it))
                                    }
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Rounded.ContentCopy,
                                            label = copyLabel,
                                            onSelected = { copy(person.name) },
                                        ),
                                    )
                                },
                            ),
                        )
                    }
                },
                onClick = { onClick?.invoke() },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .detailHoldPlacement(placement)
                .then(avatarSharedElementModifier)
                .size(sizing.avatarSize)
                .clip(CircleShape)
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                )
                .nuvioCardDepth(
                    shape = CircleShape,
                    surface = NuvioCardDepthSurface.Cast,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (person.photo != null) {
                AsyncImage(
                    model = avatarRequest ?: person.photo,
                    contentDescription = person.name,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(
                    text = person.name.initials(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
            }
            CardRowSheen()
        }
        Text(
            text = person.name,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = sizing.nameLabelSize,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!person.role.isNullOrBlank()) {
            Text(
                text = person.role,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = sizing.subLabelSize,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class CastSectionSizing(
    val avatarSize: androidx.compose.ui.unit.Dp,
    val itemWidth: androidx.compose.ui.unit.Dp,
    val avatarGap: androidx.compose.ui.unit.Dp,
    val nameLabelSize: TextUnit,
    val subLabelSize: TextUnit,
)

private fun castSectionSizing(maxWidthDp: Float): CastSectionSizing =
    when {
        maxWidthDp >= 1200f -> CastSectionSizing(
            avatarSize = 100.dp,
            itemWidth = 112.dp,
            avatarGap = 20.dp,
            nameLabelSize = 16.sp,
            subLabelSize = 14.sp,
        )
        maxWidthDp >= 840f -> CastSectionSizing(
            avatarSize = 90.dp,
            itemWidth = 102.dp,
            avatarGap = 18.dp,
            nameLabelSize = 15.sp,
            subLabelSize = 13.sp,
        )
        maxWidthDp >= 600f -> CastSectionSizing(
            avatarSize = 85.dp,
            itemWidth = 98.dp,
            avatarGap = 16.dp,
            nameLabelSize = 14.sp,
            subLabelSize = 12.sp,
        )
        else -> CastSectionSizing(
            avatarSize = 80.dp,
            itemWidth = 92.dp,
            avatarGap = 16.dp,
            nameLabelSize = 14.sp,
            subLabelSize = 12.sp,
        )
    }

private fun String.initials(): String {
    val parts = trim().split(" ").filter { it.isNotBlank() }
    return when {
        parts.size >= 2 -> "${parts.first().first().uppercaseChar()}${parts.last().first().uppercaseChar()}"
        parts.size == 1 -> parts.first().take(2).uppercase()
        else -> ""
    }
}

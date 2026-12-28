package com.nuvio.app.features.details.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.CardRowItem
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.cardRowMotion
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import com.nuvio.app.core.ui.rememberCardRowMotion
import com.nuvio.app.core.ui.rememberLookAheadRowState
import com.nuvio.app.core.ui.releaseGlideOnTouch
import com.nuvio.app.core.ui.rememberRowGlideFlingBehavior
import com.nuvio.app.core.ui.withDuplicateSafeLazyKeys
import com.nuvio.app.features.trakt.TraktCommentReview
import kotlinx.coroutines.flow.distinctUntilChanged
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun DetailCommentsSection(
    comments: List<TraktCommentReview>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onCommentClick: (TraktCommentReview) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    horizontalScrollPadding: Dp = 0.dp,
) {
    val listState = rememberLookAheadRowState()

    LaunchedEffect(listState, comments.size, canLoadMore, isLoadingMore, isLoading, error) {
        if (isLoading || !error.isNullOrBlank()) return@LaunchedEffect
        snapshotFlow {
            val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val totalItems = listState.layoutInfo.totalItemsCount
            canLoadMore && !isLoadingMore && totalItems > 0 && lastVisibleIndex >= totalItems - 3
        }
            .distinctUntilChanged()
            .collect { shouldLoadMore ->
                if (shouldLoadMore) onLoadMore()
            }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (showHeader) {
            CommentsHeader()
            Spacer(modifier = Modifier.height(12.dp))
        }

        when {
            isLoading -> {
                val glide = rememberRowGlideFlingBehavior()
                val rowState = rememberLazyListState()
                val motion = rememberCardRowMotion(rowState)
                LazyRow(
                    flingBehavior = glide,
                    state = rowState,
                    modifier = Modifier
                        .nuvioHorizontalScrollBleed(horizontalScrollPadding)
                        .fillMaxWidth()
                        .releaseGlideOnTouch(glide)
                        .cardRowMotion(motion),
                    contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(3) { index ->
                        CardRowItem(motion, index) { LoadingCommentCard() }
                    }
                }
            }

            !error.isNullOrBlank() -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        modifier = Modifier
                            .detailGlassControl()
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.action_retry),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            comments.isEmpty() -> {
                Text(
                    text = stringResource(Res.string.detail_comments_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                val glide = rememberRowGlideFlingBehavior()
                val motion = rememberCardRowMotion(listState)
                LazyRow(
                    flingBehavior = glide,
                    modifier = Modifier
                        .nuvioHorizontalScrollBleed(horizontalScrollPadding)
                        .fillMaxWidth()
                        .releaseGlideOnTouch(glide)
                        .cardRowMotion(motion),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = comments.withDuplicateSafeLazyKeys { it.id },
                        key = { _, keyedReview -> keyedReview.lazyKey },
                    ) { index, keyedReview ->
                        val review = keyedReview.value
                        CardRowItem(motion, index) {
                            CommentCard(
                                review = review,
                                onClick = { onCommentClick(review) },
                            )
                        }
                    }
                    if (isLoadingMore) {
                        item(key = "loading_more_comments") {
                            CardRowItem(motion, comments.size) {
                                LoadingCommentCard()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentsHeader() {
    BoxWithConstraints {
        val isTablet = maxWidth >= 720.dp
        val titleSize = if (isTablet) 22.sp else 20.sp

        Text(
            text = stringResource(Res.string.detail_comments_title),
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = titleSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

private val CommentCardRadius = 22.dp

@Composable
private fun CommentCard(
    review: TraktCommentReview,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val copy = rememberDetailCopy()
    val shape = RoundedCornerShape(CommentCardRadius)
    val bodyText = if (review.hasSpoilerContent) {
        stringResource(Res.string.detail_comments_spoiler_card)
    } else {
        review.comment
    }

    BoxWithConstraints {
        val isTablet = maxWidth >= 720.dp
        val cardWidth = if (isTablet) 340.dp else 280.dp
        val cardHeight = if (isTablet) 210.dp else 190.dp

        Column(
            modifier = modifier
                .width(cardWidth)
                .height(cardHeight)
                .detailHoldable(
                    title = review.authorDisplayName,
                    cornerRadius = CommentCardRadius,
                    onClick = onClick,
                    actions = buildList {
                        add(
                            PosterZoomOverlayAction(
                                icon = Icons.Rounded.ChatBubbleOutline,
                                label = stringResource(Res.string.details_hold_read_comment),
                                onSelected = onClick,
                            ),
                        )
                        // Its text isn't given away before it is opened.
                        if (!review.hasSpoilerContent) {
                            add(
                                PosterZoomOverlayAction(
                                    icon = Icons.Rounded.ContentCopy,
                                    label = stringResource(Res.string.details_copy_text),
                                    onSelected = { copy(review.comment) },
                                ),
                            )
                        }
                    },
                    surface = Modifier.detailGlassControl(shape = shape),
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (review.rating != null || review.review) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    review.rating?.let { rating ->
                        Text(
                            text = stringResource(Res.string.detail_comments_badge_rating, rating),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp,
                            ),
                            color = colorScheme.onBackground,
                            maxLines = 1,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (review.review) {
                        CommentChip(text = stringResource(Res.string.detail_comments_badge_review))
                    }
                }
            }

            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = if (review.hasSpoilerContent) {
                    MaterialTheme.nuvio.colors.warning
                } else {
                    colorScheme.onSurface.copy(alpha = 0.86f)
                },
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = review.authorDisplayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(Res.string.detail_comments_likes, review.likes),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CommentChip(text: String) {
    val accent = MaterialTheme.nuvio.colors.accent
    Box(
        modifier = Modifier
            .background(color = accent.copy(alpha = 0.20f), shape = CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun LoadingCommentCard() {
    BoxWithConstraints {
        val isTablet = maxWidth >= 720.dp
        val cardWidth = if (isTablet) 340.dp else 280.dp
        val cardHeight = if (isTablet) 210.dp else 190.dp

        Surface(
            modifier = Modifier.width(cardWidth).height(cardHeight),
            shape = RoundedCornerShape(CommentCardRadius),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SkeletonBlock(width = 96.dp, height = 14.dp)
                Spacer(modifier = Modifier.height(6.dp))
                SkeletonBlock(modifier = Modifier.fillMaxWidth(), height = 12.dp)
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.94f), height = 12.dp)
                SkeletonBlock(modifier = Modifier.fillMaxWidth(0.68f), height = 12.dp)
                Spacer(modifier = Modifier.weight(1f))
                SkeletonBlock(width = 64.dp, height = 10.dp)
            }
        }
    }
}

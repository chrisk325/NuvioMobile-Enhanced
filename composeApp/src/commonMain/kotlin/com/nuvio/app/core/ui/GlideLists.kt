package com.nuvio.app.core.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Compose's scroll containers with the app's glide (see GlideFlingBehavior), so that everything that
// scrolls feels the same and none of it holds on to a touch while it glides.

/** [verticalScroll] with the page glide. */
@Composable
internal fun Modifier.verticalGlideScroll(state: ScrollState, enabled: Boolean = true): Modifier {
    val glide = rememberGlideFlingBehavior()
    return releaseGlideOnTouch(glide).verticalScroll(state, enabled = enabled, flingBehavior = glide)
}

/** [horizontalScroll] with the row glide. Rows that share a [state] have to share their [glide] too. */
@Composable
internal fun Modifier.horizontalGlideScroll(
    state: ScrollState,
    glide: FlingBehavior = rememberRowGlideFlingBehavior(),
): Modifier = releaseGlideOnTouch(glide).horizontalScroll(state, flingBehavior = glide)

/** [LazyColumn] with the page glide. */
@Composable
internal fun GlideLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    reverseLayout: Boolean = false,
    verticalArrangement: Arrangement.Vertical = if (!reverseLayout) Arrangement.Top else Arrangement.Bottom,
    content: LazyListScope.() -> Unit,
) {
    val glide = rememberGlideFlingBehavior()
    LazyColumn(
        modifier = modifier.releaseGlideOnTouch(glide),
        state = state,
        contentPadding = contentPadding,
        reverseLayout = reverseLayout,
        verticalArrangement = verticalArrangement,
        flingBehavior = glide,
        content = content,
    )
}

/** [LazyRow] with the row glide. */
@Composable
internal fun GlideLazyRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyListScope.() -> Unit,
) {
    val glide = rememberRowGlideFlingBehavior()
    LazyRow(
        modifier = modifier.releaseGlideOnTouch(glide),
        state = state,
        contentPadding = contentPadding,
        horizontalArrangement = horizontalArrangement,
        flingBehavior = glide,
        content = content,
    )
}

package com.nuvio.app.features.details

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.features.details.components.DetailHero
import com.nuvio.app.features.home.MetaPreview

/**
 * What a phone's details page shows while its details load, when the title was opened from a
 * card: the card's backdrop, logo or title and genres in the page's own hero, so the page appears
 * at once and the details fill in under it.
 */
@Composable
internal fun DetailsLoadingPlaceholder(
    preview: MetaPreview,
    modifier: Modifier = Modifier,
) {
    val meta = remember(preview) { preview.toPlaceholderMeta() }
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DetailHero(
            meta = meta,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(24.dp))
        NuvioLoadingIndicator()
    }
}

internal fun MetaPreview.toPlaceholderMeta(): MetaDetails =
    MetaDetails(
        id = id,
        type = type,
        name = name,
        // The card's own poster may carry a custom overlay; the hero only falls back to it
        // when there is no backdrop, as the page does.
        poster = rawPosterUrl?.takeIf { it.isNotBlank() } ?: poster,
        background = banner?.takeIf { it.isNotBlank() },
        logo = logo?.takeIf { it.isNotBlank() },
        genres = genres,
    )

package com.nuvio.app.features.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.SoftArtworkPage
import com.nuvio.app.core.ui.background.LocalAppBackgroundActive
import com.nuvio.app.features.home.HomeLastArtwork

/**
 * What every settings page is laid over: the artwork Home showed last, blurred, with the page's cards and
 * controls as light glass on it. A background image the user has chosen for the app stays in its place.
 */
@Composable
internal fun SettingsGlassPage(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalAppBackgroundActive.current) {
        content()
    } else {
        SoftArtworkPage(artworkUrl = HomeLastArtwork.url, modifier = modifier, content = content)
    }
}

package com.nuvio.app.features.thememusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay

private const val FAILURE_CHECK_MS = 500L

@Composable
internal actual fun rememberThemeMusicPlayer(url: String, onFinished: () -> Unit): ThemeMusicPlayer {
    val currentOnFinished by rememberUpdatedState(onFinished)
    val player = remember(url) { AvThemeMusicPlayer(url) { currentOnFinished() } }
    LaunchedEffect(player) {
        while (!player.failed) delay(FAILURE_CHECK_MS)
        currentOnFinished()
    }
    return player
}

package com.nuvio.app.features.thememusic

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.nuvio.app.features.player.PlatformPlaybackDataSourceFactory

// A short audio clip needs a fraction of the default video-sized buffer.
private const val BUFFER_BYTES = 2 * 1024 * 1024

@Composable
internal actual fun rememberThemeMusicPlayer(
    url: String,
    onPlayedThrough: () -> Unit,
    onFailed: () -> Unit,
): ThemeMusicPlayer {
    val context = LocalContext.current.applicationContext
    val currentOnPlayedThrough by rememberUpdatedState(onPlayedThrough)
    val currentOnFailed by rememberUpdatedState(onFailed)
    return remember(url) {
        ExoThemeMusicPlayer(
            context,
            url,
            onPlayedThrough = { currentOnPlayedThrough() },
            onFailed = { currentOnFailed() },
        )
    }
}

@OptIn(UnstableApi::class)
private class ExoThemeMusicPlayer(
    context: Context,
    url: String,
    onPlayedThrough: () -> Unit,
    onFailed: () -> Unit,
) : ThemeMusicPlayer {
    private val player = ExoPlayer.Builder(context)
        .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(BUFFER_BYTES).build())
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                PlatformPlaybackDataSourceFactory.create(
                    context = context,
                    defaultRequestHeaders = emptyMap(),
                    defaultResponseHeaders = emptyMap(),
                    // YouTube slows down files that are not read in chunks.
                    useYoutubeChunkedPlayback = "googlevideo.com/videoplayback" in url,
                ),
            ),
        )
        .build()
        .apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            // Some themes only come with a picture, which is never shown.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .build()
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) onPlayedThrough()
                }

                override fun onPlayerError(error: PlaybackException) = onFailed()
            })
            setMediaItem(MediaItem.fromUri(url))
            prepare()
        }

    override fun setVolume(volume: Float) {
        player.volume = volume
    }

    override fun play() = player.play()

    override fun pause() = player.pause()

    override fun release() = player.release()
}

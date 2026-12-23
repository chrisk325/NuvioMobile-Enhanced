package com.nuvio.app.features.thememusic

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryAmbient
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setVolume
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL

@OptIn(ExperimentalForeignApi::class)
internal class AvThemeMusicPlayer(
    url: String,
    onPlayedThrough: () -> Unit,
    onFailed: () -> Unit,
) : ThemeMusicPlayer {
    private val item = AVPlayerItem(uRL = NSURL(string = url))
    /** True when the clip could not be loaded, which no notification reports. */
    val failed: Boolean get() = item.status == AVPlayerItemStatusFailed

    private val player = AVPlayer(playerItem = item).apply { setVolume(0f) }
    private var playing = false
    private val observers = listOf(
        observe(AVPlayerItemDidPlayToEndTimeNotification) {
            player.seekToTime(CMTimeMake(value = 0, timescale = 1))
            if (playing) player.play()
            onPlayedThrough()
        },
        observe(AVPlayerItemFailedToPlayToEndTimeNotification, onFailed),
    )

    private fun observe(name: String?, action: () -> Unit) =
        NSNotificationCenter.defaultCenter.addObserverForName(name, item, NSOperationQueue.mainQueue) { action() }

    override fun setVolume(volume: Float) {
        player.setVolume(volume)
    }

    override fun play() {
        // Mixes with music from other apps and stays silent with the ringer off. Video playback
        // sets its own category when it starts.
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryAmbient, error = null)
        playing = true
        player.play()
    }

    override fun pause() {
        playing = false
        player.pause()
    }

    override fun release() {
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}

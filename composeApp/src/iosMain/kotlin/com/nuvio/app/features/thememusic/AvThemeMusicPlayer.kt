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
import platform.AVFoundation.setVolume
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL

@OptIn(ExperimentalForeignApi::class)
internal class AvThemeMusicPlayer(url: String, onFinished: () -> Unit) : ThemeMusicPlayer {
    private val item = AVPlayerItem(uRL = NSURL(string = url))
    /** True when the clip could not be loaded, which no notification reports. */
    val failed: Boolean get() = item.status == AVPlayerItemStatusFailed

    private val player = AVPlayer(playerItem = item).apply { setVolume(0f) }
    private val observers = listOf(
        AVPlayerItemDidPlayToEndTimeNotification,
        AVPlayerItemFailedToPlayToEndTimeNotification,
    ).map { name ->
        NSNotificationCenter.defaultCenter.addObserverForName(name, item, NSOperationQueue.mainQueue) { onFinished() }
    }

    override fun setVolume(volume: Float) {
        player.setVolume(volume)
    }

    override fun play() {
        // Mixes with music from other apps and stays silent with the ringer off. Video playback
        // sets its own category when it starts.
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryAmbient, error = null)
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun release() {
        observers.forEach(NSNotificationCenter.defaultCenter::removeObserver)
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}

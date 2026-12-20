@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.autosync

import android.util.Log
import androidx.media3.common.Format
import com.nuvio.tv.libass.AssTrack
import com.nuvio.tv.libass.media.AssHandler
import com.nuvio.tv.libass.media.parser.AssHeaderParser

private const val TAG = "AutoSyncLibass"

/**
 * Shows [data] in place of the track libass registered under [format]'s id.
 *
 * NuvioTV's nuvio-libass AAR, which this app shares, has no `AssHandler.replaceTrack`, so this does
 * the same: the new track is filled before the renderer switches to it, so the subtitle never
 * disappears while a large file parses, and the track it replaces is released.
 * `AssHandler.availableTracks` and `updateTrack` are private, so they are reached by reflection
 * (kept in proguard-rules.pro). If that fails, [AssHandler.createTrack] registers the track and it
 * is filled right after, which can leave one frame without the subtitle.
 */
internal fun AssHandler.replaceTrackCompat(format: Format, data: ByteArray): AssTrack = synchronized(this) {
    val id = requireNotNull(format.id) { "format.id" }
    swapByReflection(id, format, data)?.let { return it }
    val previous = track
    val created = createTrack(format)
    created.readBuffer(data)
    if (previous != null && previous !== track && previous !== created) {
        // createTrack replaced the map entry; the shown track was the one under this id.
        previous.release()
    }
    created
}

private fun AssHandler.swapByReflection(id: String, format: Format, data: ByteArray): AssTrack? {
    val handlerClass = AssHandler::class.java
    val (tracksField, updateTrack) = try {
        handlerClass.getDeclaredField("availableTracks").apply { isAccessible = true } to
            handlerClass.getDeclaredMethod("updateTrack").apply { isAccessible = true }
    } catch (error: ReflectiveOperationException) {
        Log.w(TAG, "AssHandler internals not found, replacing the track through createTrack", error)
        return null
    }
    @Suppress("UNCHECKED_CAST")
    val tracks = tracksField.get(this) as MutableMap<String, AssTrack>
    // A track is being replaced, so the renderer exists and the fonts are already flushed.
    val created = ass.createTrack()
    if (format.initializationData.isNotEmpty()) created.readBuffer(AssHeaderParser.parse(format))
    created.readBuffer(data)
    val previous = tracks.put(id, created)
    updateTrack.invoke(this)
    if (previous != null && previous !== track) previous.release()
    return created
}

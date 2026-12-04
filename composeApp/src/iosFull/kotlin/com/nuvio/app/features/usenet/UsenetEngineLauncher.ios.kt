@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.usenet

import com.nuvio.app.features.usenet.native.nuvio_usenet_free
import com.nuvio.app.features.usenet.native.nuvio_usenet_start
import com.nuvio.app.features.usenet.native.nuvio_usenet_stop
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDomainMask

/**
 * The engine linked into the app from NuvioUsenet.xcframework: its loopback server runs on the
 * engine's own threads inside this process. Starting it again replaces the running one.
 */
internal object NativeUsenetEngineLauncher : UsenetEngineLauncher {

    override fun start(bootstrap: String): String = memScoped {
        val record = nuvio_usenet_start(bootstrap.cstr.ptr) ?: return@memScoped """{"error":"no answer"}"""
        try {
            record.toKString()
        } finally {
            nuvio_usenet_free(record)
        }
    }

    override fun stop() = nuvio_usenet_stop()

    override val nzbCacheDir: String by lazy {
        val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true)
            .firstOrNull() as? String ?: NSTemporaryDirectory()
        caches.trimEnd('/') + "/" + NZB_CACHE_DIR
    }

    override fun clearNzbCache() {
        val files = NSFileManager.defaultManager
        val names = files.contentsOfDirectoryAtPath(nzbCacheDir, null) ?: return
        names.mapNotNull { it as? String }.forEach { files.removeItemAtPath("$nzbCacheDir/$it", null) }
    }

    private const val NZB_CACHE_DIR = "usenet-nzb"
}

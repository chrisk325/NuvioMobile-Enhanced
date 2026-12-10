@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.usenet

import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.io.IOException
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperatingSystemVersion
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorFailingURLStringErrorKey
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Network.nw_endpoint_create_host
import platform.Network.nw_proxy_config_create_http_connect
import platform.Network.nw_proxy_config_create_socksv5
import platform.Network.nw_proxy_config_set_username_and_password
import platform.Network.nw_tls_create_options
import platform.posix.memcpy

internal actual fun indexerTransport(route: () -> IndexerRoute): IndexerTransport = UrlSessionIndexerTransport(route)

/**
 * Indexer requests through URLSession, directly or through the indexer proxy. API keys are in
 * query strings: an ephemeral session of its own, with no cache, cookies or logging.
 */
internal class UrlSessionIndexerTransport(private val route: () -> IndexerRoute) : IndexerTransport {
    private val direct: NSURLSession by lazy { indexerSession(null) }

    /** The session for the current proxy, made once per proxy. */
    @Volatile private var proxied: Pair<IndexerProxy, NSURLSession>? = null

    /** Sessions by proxy (null for direct) and an indexer's own timeout in seconds. */
    private val timedLock = SynchronizedObject()
    private val timed = mutableMapOf<Pair<IndexerProxy?, Int>, NSURLSession>()

    /** The current route's proxy, null for a direct request. */
    private fun proxy(): IndexerProxy? = when (val current = route()) {
        IndexerRoute.Direct -> null
        // Never a direct request instead: the indexer would see the device's address.
        IndexerRoute.Unavailable -> throw IndexerProxyException("The indexer proxy setting could not be read")
        is IndexerRoute.Via -> current.proxy
    }

    private fun session(): NSURLSession = defaultSession(proxy())

    private fun defaultSession(proxy: IndexerProxy?): NSURLSession = when (proxy) {
        null -> direct
        else -> proxied?.takeIf { it.first == proxy }?.second
            ?: indexerSession(proxy).also { session ->
                // The previous proxy's session finishes what it was asked for, then goes.
                proxied?.second?.finishTasksAndInvalidate()
                proxied = proxy to session
            }
    }

    /**
     * An indexer's own timeout bounds the whole request. Reading may wait as long, so a slow first
     * byte is not cut short by the default request timeout.
     */
    private fun session(timeoutSeconds: Int?): NSURLSession {
        val proxy = proxy()
        val seconds = timeoutSeconds ?: return defaultSession(proxy)
        return synchronized(timedLock) {
            timed[proxy to seconds] ?: run {
                // A previous proxy's sessions finish what they were asked for, then go.
                timed.keys.filter { it.first != null && it.first != proxy }
                    .forEach { key -> timed.remove(key)?.finishTasksAndInvalidate() }
                indexerSession(proxy, seconds.toDouble(), idleSeconds = seconds.toDouble())
                    .also { timed[proxy to seconds] = it }
            }
        }
    }

    override suspend fun get(url: UsenetHttpUrl, agent: String, timeoutSeconds: Int?): IndexerResponse {
        val response = send(session(timeoutSeconds), url.toString(), agent, head = false)
        val body = response.second
        if (body.size > MAX_INDEXER_XML_BYTES) throw IOException("Indexer response is too large")
        val http = response.first
        return IndexerResponse(http.statusCode.toInt(), { name -> http.valueForHTTPHeaderField(name) }, body.decodeToString())
    }

    /**
     * URLSession follows the redirects itself. One to a magnet link cannot be followed: the error
     * names the magnet, which is answered as that redirect.
     */
    override suspend fun getTorrent(url: UsenetHttpUrl, agent: String): TorrentAnswer {
        val target = NSURL.URLWithString(url.toString()) ?: throw IOException("Invalid indexer URL")
        val request = NSMutableURLRequest.requestWithURL(target)
        request.setValue(agent, forHTTPHeaderField = USER_AGENT)
        request.setValue("no-store", forHTTPHeaderField = "Cache-Control")
        request.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
        val session = session()
        return suspendCancellableCoroutine { continuation ->
            val task = session.dataTaskWithRequest(request) { data, response, error ->
                if (!continuation.isActive) return@dataTaskWithRequest
                val http = response as? NSHTTPURLResponse
                val failed = error?.userInfo?.get(NSURLErrorFailingURLStringErrorKey) as? String
                when {
                    failed != null && failed.startsWith("magnet:", ignoreCase = true) ->
                        continuation.resume(TorrentAnswer(302, failed, null))
                    error != null || http == null ->
                        continuation.resumeWithException(IOException("Could not reach indexer"))
                    data != null && data.length > MAX_TORRENT_BYTES.toULong() ->
                        continuation.resumeWithException(IOException("Torrent file is too large"))
                    else -> {
                        val code = http.statusCode.toInt()
                        continuation.resume(TorrentAnswer(code, null, if (code in 200..299) data?.toByteArray() ?: ByteArray(0) else null))
                    }
                }
            }
            continuation.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }
}

/**
 * Asks for [url] with a HEAD request through [proxy]; true when anything answered. A proxy this
 * system cannot use throws [IndexerProxyException].
 */
internal suspend fun headThroughIndexerProxy(proxy: IndexerProxy, url: String, agent: String): Boolean {
    val session = indexerSession(proxy, timeoutSeconds = 20.0)
    return try {
        send(session, url, agent, head = true)
        true
    } catch (e: IndexerProxyException) {
        throw e
    } catch (_: IOException) {
        false
    } finally {
        session.invalidateAndCancel()
    }
}

/** A session for indexer requests; [proxy] carries them all, and needs iOS 17. */
private fun indexerSession(
    proxy: IndexerProxy?,
    timeoutSeconds: Double = UsenetIndexer.DEFAULT_TIMEOUT_SECONDS.toDouble(),
    idleSeconds: Double = minOf(20.0, timeoutSeconds),
): NSURLSession {
    val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
    configuration.timeoutIntervalForRequest = idleSeconds
    configuration.timeoutIntervalForResource = timeoutSeconds
    configuration.URLCache = null
    configuration.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
    configuration.HTTPShouldSetCookies = false
    configuration.HTTPCookieStorage = null
    // proxyConfigurations (iOS 17) is set by key: Kotlin's bindings do not name it.
    if (proxy != null) configuration.setValue(listOf(proxyConfiguration(proxy)), forKey = "proxyConfigurations")
    return NSURLSession.sessionWithConfiguration(configuration)
}

/** Whether this system can send requests through a proxy of the app's own (iOS 17 and later). */
internal fun indexerProxySupported(): Boolean =
    NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(cValueOf17())

@OptIn(ExperimentalForeignApi::class)
private fun cValueOf17() = kotlinx.cinterop.cValue<NSOperatingSystemVersion> {
    majorVersion = 17
    minorVersion = 0
    patchVersion = 0
}

/**
 * [proxy] as the system's proxy configuration: HTTP proxies by CONNECT, over TLS to the proxy
 * for an HTTPS one, and SOCKS5 with names resolved by the proxy.
 */
private fun proxyConfiguration(proxy: IndexerProxy): Any {
    if (!indexerProxySupported()) throw IndexerProxyException("The indexer proxy needs iOS 17 or later")
    val endpoint = nw_endpoint_create_host(proxy.host, proxy.port.toString())
        ?: throw IndexerProxyException("Invalid indexer proxy")
    val configuration = when (proxy.type) {
        IndexerProxy.Type.HTTP -> nw_proxy_config_create_http_connect(endpoint, null)
        IndexerProxy.Type.HTTPS -> nw_proxy_config_create_http_connect(endpoint, nw_tls_create_options())
        IndexerProxy.Type.SOCKS5 -> nw_proxy_config_create_socksv5(endpoint)
    } ?: throw IndexerProxyException("Invalid indexer proxy")
    if (proxy.hasCredentials) nw_proxy_config_set_username_and_password(configuration, proxy.username, proxy.password)
    return configuration
}

/** Sends one request; the response and its body. Throws [IOException] when nothing answered. */
private suspend fun send(session: NSURLSession, url: String, agent: String, head: Boolean): Pair<NSHTTPURLResponse, ByteArray> {
    val target = NSURL.URLWithString(url) ?: throw IOException("Invalid indexer URL")
    val request = NSMutableURLRequest.requestWithURL(target)
    if (head) request.setHTTPMethod("HEAD")
    request.setValue(agent, forHTTPHeaderField = USER_AGENT)
    request.setValue("no-store", forHTTPHeaderField = "Cache-Control")
    request.setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
    return suspendCancellableCoroutine { continuation ->
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            if (!continuation.isActive) return@dataTaskWithRequest
            val http = response as? NSHTTPURLResponse
            if (error != null || http == null) {
                continuation.resumeWithException(IOException("Could not reach indexer"))
            } else {
                continuation.resume(http to (data?.toByteArray() ?: ByteArray(0)))
            }
        }
        continuation.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).apply { usePinned { memcpy(it.addressOf(0), bytes, length) } }
}

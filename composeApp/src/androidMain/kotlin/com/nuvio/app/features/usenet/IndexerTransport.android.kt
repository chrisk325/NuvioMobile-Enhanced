package com.nuvio.app.features.usenet

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal actual fun indexerTransport(route: () -> IndexerRoute): IndexerTransport = OkHttpIndexerTransport(route)

/** Indexer requests through OkHttp, directly or through the indexer proxy. */
private class OkHttpIndexerTransport(private val route: () -> IndexerRoute) : IndexerTransport {
    // API keys are in query strings: use a dedicated client without URL logging,
    // Sentry breadcrumbs or a disk response cache.
    private val direct = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(UsenetIndexer.DEFAULT_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS).build()

    /** The client for the current proxy, built once per proxy; shares the direct client's pool and threads. */
    @Volatile private var proxied: Pair<IndexerProxy, OkHttpClient>? = null

    private fun client(): OkHttpClient = when (val current = route()) {
        IndexerRoute.Direct -> direct
        // Never a direct request instead: the indexer would see the device's address.
        IndexerRoute.Unavailable -> throw IndexerProxyException("The indexer proxy setting could not be read")
        is IndexerRoute.Via -> proxied?.takeIf { it.first == current.proxy }?.second
            ?: direct.newBuilder().indexerProxy(current.proxy).build().also { proxied = current.proxy to it }
    }

    /** Clients of [client] by an indexer's own timeout in seconds; they share its connections. */
    @Volatile private var timed: Pair<OkHttpClient, ConcurrentHashMap<Int, OkHttpClient>>? = null

    private fun client(timeoutSeconds: Int?): OkHttpClient {
        val base = client()
        val seconds = timeoutSeconds ?: return base
        val clients = timed?.takeIf { it.first === base }?.second
            ?: ConcurrentHashMap<Int, OkHttpClient>().also { timed = base to it }
        return clients.getOrPut(seconds) {
            base.newBuilder().connectTimeout(minOf(10, seconds).toLong(), TimeUnit.SECONDS)
                .readTimeout(seconds.toLong(), TimeUnit.SECONDS).callTimeout(seconds.toLong(), TimeUnit.SECONDS).build()
        }
    }

    /** Built once per client: the same pool and proxy, but redirects are read rather than followed. */
    @Volatile private var noRedirects: Pair<OkHttpClient, OkHttpClient>? = null

    override suspend fun getTorrent(url: UsenetHttpUrl, agent: String): TorrentAnswer = suspendCancellableCoroutine { continuation ->
        val base = client()
        val client = noRedirects?.takeIf { it.first === base }?.second
            ?: base.newBuilder().followRedirects(false).followSslRedirects(false).build().also { noRedirects = base to it }
        val call = client.newCall(Request.Builder().url(url.url).header(USER_AGENT, agent)
            .header("Cache-Control", "no-store").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Could not reach indexer"))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val body = if (it.code in 200..299) {
                            val source = it.body?.source() ?: error("Empty torrent response")
                            source.request(MAX_TORRENT_BYTES + 1)
                            check(source.buffer.size <= MAX_TORRENT_BYTES) { "Torrent file is too large" }
                            source.readByteArray()
                        } else null
                        TorrentAnswer(it.code, it.header("Location"), body)
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    override suspend fun get(url: UsenetHttpUrl, agent: String, timeoutSeconds: Int?): IndexerResponse = suspendCancellableCoroutine { continuation ->
        val call = client(timeoutSeconds).newCall(Request.Builder().url(url.url).header(USER_AGENT, agent)
            .header("Cache-Control", "no-store").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                val failure = if (e is IndexerProxyException) e else IOException("Could not reach indexer")
                if (continuation.isActive) continuation.resumeWithException(failure)
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val source = it.body?.source() ?: error("Empty indexer response")
                        source.request(MAX_INDEXER_XML_BYTES + 1)
                        check(source.buffer.size <= MAX_INDEXER_XML_BYTES) { "Indexer response is too large" }
                        val headers = it.headers
                        IndexerResponse(it.code, { name -> headers[name] }, source.readByteArray().toString(Charsets.UTF_8))
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
}

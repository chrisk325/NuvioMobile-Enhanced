package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.Protocol
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * OkHttp only runs 5 requests per host unless told otherwise. A page of posters comes from one or
 * two hosts, so posters being prefetched would hold up the ones on screen.
 */
private val imageDispatcher = Dispatcher().apply {
    maxRequests = 64
    maxRequestsPerHost = IMAGE_CONNECTIONS_PER_HOST
}

/** An address that could not be reached is looked up again next time. */
private val forgetUnreachable = object : EventListener() {
    override fun connectFailed(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?,
        ioe: IOException,
    ) {
        PlaybackDns.forget(call.request().url.host)
    }
}

internal actual fun createImageHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(AppUserAgentPlugin)
    engine {
        preconfigured = SharedOkHttpClient.base
        config {
            dispatcher(imageDispatcher)
            // Idle connections stay open, so scrolling on does not start with new handshakes.
            connectionPool(ConnectionPool(IMAGE_CONNECTIONS_PER_HOST, 5, TimeUnit.MINUTES))
            // Fast lookups with kept answers; a DNS provider chosen in settings is still used.
            dns(PlaybackDns)
            eventListener(forgetUnreachable)
        }
        addInterceptor(NetworkErrorInterceptor())
    }
}

package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createImageHttpClient(): HttpClient = HttpClient(Darwin) {
    install(AppUserAgentPlugin)
    engine {
        configureSession { HTTPMaximumConnectionsPerHost = IMAGE_CONNECTIONS_PER_HOST.toLong() }
    }
}

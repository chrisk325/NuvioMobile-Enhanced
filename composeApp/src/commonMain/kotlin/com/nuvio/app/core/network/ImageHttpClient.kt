package com.nuvio.app.core.network

import io.ktor.client.HttpClient

/** How many images may be downloaded from one host at the same time. */
internal const val IMAGE_CONNECTIONS_PER_HOST = 24

/** The HTTP client posters and other artwork are loaded with, tuned for many small downloads at once. */
internal expect fun createImageHttpClient(): HttpClient

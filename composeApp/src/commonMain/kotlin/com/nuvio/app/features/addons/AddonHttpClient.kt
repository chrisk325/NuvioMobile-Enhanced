package com.nuvio.app.features.addons

import com.nuvio.app.features.aiometadata.AioMetadataAddon

internal suspend fun fetchAddonResponseText(
    url: String,
    forceRefresh: Boolean = false,
): String =
    if (AioMetadataAddon.isBuiltInUrl(url)) {
        // The built-in AIOMetadata addon answers on the device; its URLs never reach the network.
        // A forced refresh (pull to refresh) also drops the provider responses it keeps.
        if (forceRefresh) com.nuvio.app.features.aiometadata.AioMetadataEngine.clearCaches()
        AioMetadataAddon.respond(url)
    } else if (forceRefresh) {
        httpGetTextWithHeaders(
            url = url,
            headers = mapOf("Cache-Control" to "no-cache"),
        )
    } else {
        httpGetText(url)
    }

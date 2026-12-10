package com.nuvio.app.features.aiometadata

/** Keeps the built-in AIOMetadata settings, as one JSON document per profile. */
internal expect object AioMetadataStorage {
    /** False until the platform store can be read. */
    val isReady: Boolean
    fun load(): String?
    fun save(value: String)
}

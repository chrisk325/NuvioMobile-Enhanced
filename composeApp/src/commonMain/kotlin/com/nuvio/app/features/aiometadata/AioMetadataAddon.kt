package com.nuvio.app.features.aiometadata

import com.nuvio.app.features.addons.AddonBehaviorHints
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonExtraProperty
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.ManagedAddon
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The built-in AIOMetadata addon. It is a Stremio addon that never leaves the device: its
 * manifest is built here, and requests to its URLs are answered by [AioMetadataEngine] instead
 * of a server (see `fetchAddonResponseText`), so every screen that reads addons uses it as is.
 */
object AioMetadataAddon {
    const val ID = "nuvio.builtin.aiometadata"
    const val NAME = "AIOMetadata (Built-in)"

    /** Never resolved on the network: the host only marks the built-in addon's URLs. */
    internal const val BASE_URL = "https://aiometadata.builtin.nuvio.invalid"

    private const val VERSION = "1.0.0"

    fun isBuiltInUrl(url: String): Boolean = url.startsWith(BASE_URL)

    fun isBuiltInAddon(manifestUrl: String): Boolean = isBuiltInUrl(manifestUrl)

    /**
     * The manifest URL carries a fingerprint of the settings, so cached responses from before a
     * settings change are not reused. Catalog preferences are keyed by the manifest id, which stays.
     */
    internal fun manifestUrl(settings: AioMetadataSettings): String =
        "$BASE_URL/manifest.json?cfg=${settingsFingerprint(settings)}"

    internal fun managedAddon(settings: AioMetadataSettings): ManagedAddon {
        val url = manifestUrl(settings)
        return ManagedAddon(
            manifestUrl = url,
            manifest = manifest(settings, url),
            enabled = true,
            isRefreshing = false,
        )
    }

    internal fun manifest(settings: AioMetadataSettings, transportUrl: String): AddonManifest {
        val idPrefixes = metaIdPrefixes(settings)
        return AddonManifest(
            id = ID,
            name = NAME,
            description = "Metadata and artwork from TMDB, TVDB, TVmaze, MyAnimeList, Fanart.tv and RPDB, " +
                "fetched on this device. Based on AIOMetadata.",
            version = VERSION,
            logoUrl = null,
            resources = listOf(
                AddonResource(name = "catalog", types = listOf("movie", "series", "anime")),
                AddonResource(name = "meta", types = listOf("movie", "series"), idPrefixes = idPrefixes),
            ),
            types = listOf("movie", "series", "anime"),
            idPrefixes = idPrefixes,
            catalogs = catalogs(settings),
            behaviorHints = AddonBehaviorHints(),
            transportUrl = transportUrl,
        )
    }

    private fun metaIdPrefixes(settings: AioMetadataSettings): List<String> = buildList<String> {
        add("tt")
        add("tmdb:")
        add("tvdb:")
        if (settings.animeMetadata) {
            add("mal:")
            add("kitsu:")
        }
    }

    internal fun catalogs(settings: AioMetadataSettings): List<AddonCatalog> = buildList<AddonCatalog> {
        val skip = AddonExtraProperty(name = "skip")
        AioCatalogs.all
            .filter { it.key in settings.enabledCatalogs }
            .filter { settings.animeMetadata || it.type != "anime" }
            .forEach { definition ->
                val extras = buildList<AddonExtraProperty> {
                    when (definition.id) {
                        "tmdb.top", "tmdb.top_rated" -> add(
                            AddonExtraProperty(
                                name = "genre",
                                options = AioTmdbGenres.forType(definition.type).map { it.second },
                            ),
                        )
                    }
                    if (definition.id != "tvmaze.schedule") add(skip)
                }
                add(AddonCatalog(type = definition.type, id = definition.id, name = definition.name, extra = extras))
            }
        if (settings.searchEnabled) {
            val search = AddonExtraProperty(name = "search", isRequired = true)
            add(AddonCatalog(type = "movie", id = AioCatalogs.SEARCH_TMDB, name = "AIOMetadata Search", extra = listOf(search, skip)))
            add(AddonCatalog(type = "series", id = AioCatalogs.SEARCH_TMDB, name = "AIOMetadata Search", extra = listOf(search, skip)))
            if (settings.animeMetadata) {
                add(AddonCatalog(type = "anime", id = AioCatalogs.SEARCH_ANIME, name = "AIOMetadata Anime Search", extra = listOf(search, skip)))
            }
        }
    }

    /** Answers a request to one of the built-in addon's URLs with the JSON a Stremio addon would send. */
    internal suspend fun respond(url: String): String {
        val settings = AioMetadataRepository.snapshot()
        val path = url.removePrefix(BASE_URL).substringBefore('?').trimStart('/')
        val segments = path.split('/').filter(String::isNotEmpty)
        val response: JsonObject = when {
            path == "manifest.json" -> manifestJson(manifest(settings, url))
            segments.size >= 3 && segments[0] == "catalog" -> {
                val type = segments[1].aioPercentDecode()
                val (catalogId, extras) = if (segments.size >= 4) {
                    segments[2].aioPercentDecode() to parseExtras(segments[3].removeSuffix(".json"))
                } else {
                    segments[2].removeSuffix(".json").aioPercentDecode() to emptyMap<String, String>()
                }
                AioMetadataEngine.catalog(settings, type, catalogId, extras)
            }
            segments.size >= 3 && segments[0] == "meta" -> {
                val type = segments[1].aioPercentDecode()
                val id = segments[2].removeSuffix(".json").aioPercentDecode()
                AioMetadataEngine.meta(settings, type, id)
            }
            else -> error("AIOMetadata: unsupported request $path")
        }
        return response.toString()
    }

    private fun parseExtras(segment: String): Map<String, String> =
        segment.split('&').mapNotNull { part ->
            val name = part.substringBefore('=', "").takeIf(String::isNotBlank) ?: return@mapNotNull null
            name.aioPercentDecode() to part.substringAfter('=').aioPercentDecode()
        }.toMap()

    private fun manifestJson(manifest: AddonManifest): JsonObject = buildJsonObject {
        put("id", manifest.id)
        put("name", manifest.name)
        put("description", manifest.description)
        put("version", manifest.version)
        putJsonArray("types") { manifest.types.forEach { add(it) } }
        putJsonArray("idPrefixes") { manifest.idPrefixes.forEach { add(it) } }
        putJsonArray("resources") {
            manifest.resources.forEach { resource ->
                addJsonObject {
                    put("name", resource.name)
                    putJsonArray("types") { resource.types.forEach { add(it) } }
                    if (resource.idPrefixes.isNotEmpty()) {
                        putJsonArray("idPrefixes") { resource.idPrefixes.forEach { add(it) } }
                    }
                }
            }
        }
        putJsonArray("catalogs") {
            manifest.catalogs.forEach { catalog ->
                addJsonObject {
                    put("type", catalog.type)
                    put("id", catalog.id)
                    put("name", catalog.name)
                    putJsonArray("extra") {
                        catalog.extra.forEach { extra ->
                            addJsonObject {
                                put("name", extra.name)
                                if (extra.isRequired) put("isRequired", true)
                                if (extra.options.isNotEmpty()) {
                                    putJsonArray("options") { extra.options.forEach { add(it) } }
                                }
                            }
                        }
                    }
                }
            }
        }
        putJsonObject("behaviorHints") {
            put("configurable", false)
        }
    }

    private fun settingsFingerprint(settings: AioMetadataSettings): String {
        val text = buildString {
            append(settings.placement.name).append('|')
            append(settings.language).append('|')
            append(settings.tmdbApiKey).append('|')
            append(settings.tvdbApiKey).append('|')
            append(settings.fanartApiKey).append('|')
            append(settings.rpdbApiKey).append('|')
            append(settings.seriesProvider.name).append('|')
            append(settings.animeMetadata).append('|')
            append(settings.posterSource.name).append('|')
            append(settings.backgroundSource.name).append('|')
            append(settings.logoSource.name).append('|')
            append(settings.searchEnabled).append('|')
            append(settings.enabledCatalogs.sorted().joinToString(","))
        }
        // String.hashCode is stable between runs, unlike the hash of the enums inside the settings.
        return text.hashCode().toUInt().toString(16)
    }
}

internal fun String.aioPercentDecode(): String {
    if ('%' !in this && '+' !in this) return this
    val bytes = ArrayList<Byte>(length)
    var index = 0
    while (index < length) {
        val char = this[index]
        when {
            char == '%' && index + 2 <= lastIndex -> {
                val value = substring(index + 1, index + 3).toIntOrNull(16)
                if (value != null) {
                    bytes.add(value.toByte())
                    index += 3
                    continue
                }
                char.toString().encodeToByteArray().forEach(bytes::add)
            }
            char == '+' -> bytes.add(' '.code.toByte())
            else -> char.toString().encodeToByteArray().forEach(bytes::add)
        }
        index++
    }
    return bytes.toByteArray().decodeToString()
}

internal fun String.aioPercentEncode(): String = buildString {
    this@aioPercentEncode.encodeToByteArray().forEach { byte ->
        val value = byte.toInt() and 0xFF
        val char = value.toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '-' || char == '_' || char == '.' || char == '~') {
            append(char)
        } else {
            append('%')
            append("0123456789ABCDEF"[value shr 4])
            append("0123456789ABCDEF"[value and 0x0F])
        }
    }
}

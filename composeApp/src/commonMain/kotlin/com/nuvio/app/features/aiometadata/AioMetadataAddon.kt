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
            description = "Metadata, artwork and catalogs from TMDB, TVDB, TVmaze, IMDb, MyAnimeList, Kitsu, " +
                "AniList and Fanart.tv, fetched on this device. A port of AIOMetadata.",
            version = VERSION,
            logoUrl = null,
            resources = listOf(
                AddonResource(name = "catalog", types = listOf("movie", "series", "anime")),
                AddonResource(name = "meta", types = listOf("movie", "series", "anime"), idPrefixes = idPrefixes),
            ),
            types = listOf("movie", "series", "anime"),
            idPrefixes = idPrefixes,
            catalogs = catalogs(settings),
            behaviorHints = AddonBehaviorHints(),
            transportUrl = transportUrl,
        )
    }

    internal fun metaIdPrefixes(settings: AioMetadataSettings): List<String> = buildList<String> {
        add("tt")
        add("tmdb:")
        add("tvdb:")
        add("tvmaze:")
        // TVDB Collections rows open as one title listing the collection's movies.
        if (settings.tvdbApiKey.isNotBlank()) add("tvdbc:")
        if (settings.animeMetadata) {
            add("mal:")
            add("kitsu:")
            add("anilist:")
            add("anidb:")
        }
    }

    internal fun catalogs(settings: AioMetadataSettings, options: AioOptionLists = AioOptions.lists.value): List<AddonCatalog> =
        defaultCatalogs(settings, options).map { catalog ->
            settings.catalogNames[AioCatalogs.nameKey(catalog.id, catalog.type)]?.let { catalog.copy(name = it) } ?: catalog
        }

    /** Every catalog on offer under its default name, before the user's renames. */
    internal fun defaultCatalogs(settings: AioMetadataSettings, options: AioOptionLists = AioOptions.lists.value): List<AddonCatalog> =
        buildList<AddonCatalog> {
            val skip = AddonExtraProperty(name = "skip")
            AioCatalogs.all
                .filter { settings.animeMetadata || it.type != "anime" }
                .filter { settings.hasKeyFor(it.needsKey) }
                .forEach { definition ->
                    val genreOptions = definition.genreKind?.let { genreOptions(it, definition.type, options) }.orEmpty()
                    val extras = buildList<AddonExtraProperty> {
                        if (genreOptions.isNotEmpty()) add(AddonExtraProperty(name = "genre", options = genreOptions))
                        if (definition.supportsSkip) add(skip)
                    }
                    add(
                        AddonCatalog(
                            type = definition.type,
                            id = definition.id,
                            name = AioCatalogEngine.withPrefix(settings, definition.name),
                            extra = extras,
                            showInHome = definition.key in settings.enabledCatalogs,
                        ),
                    )
                }
            settings.streamingServices.mapNotNull(AioStreamingServices::byId).forEach { service ->
                listOf("movie" to "${service.name} (Movies)", "series" to "${service.name} (Series)").forEach { (type, name) ->
                    add(
                        AddonCatalog(
                            type = type,
                            id = AioStreamingServices.CATALOG_PREFIX + service.id,
                            name = AioCatalogEngine.withPrefix(settings, name),
                            extra = listOf(AddonExtraProperty(name = "genre", options = genreOptions(AioGenreKind.TMDB_GENRE, type, options)), skip),
                            showInHome = service.id !in settings.discoverOnlyStreaming,
                        ),
                    )
                }
            }
            settings.customLists.filter { it.enabled }.forEach { list ->
                val types = when (list.type) {
                    "movie" -> listOf("movie")
                    "series" -> listOf("series")
                    else -> if (list.source == AioListSource.LETTERBOXD) listOf("movie") else listOf("movie", "series")
                }
                types.forEach { type ->
                    add(
                        AddonCatalog(
                            type = type,
                            id = AioCatalogEngine.CUSTOM_LIST_PREFIX + list.id,
                            name = AioCatalogEngine.withPrefix(settings, list.name),
                            extra = listOf(skip),
                            showInHome = list.showInHome,
                        ),
                    )
                }
            }
            if (settings.searchEnabled) {
                val search = AddonExtraProperty(name = "search", isRequired = true)
                val searchName = AioCatalogEngine.withPrefix(settings, "Search")
                add(AddonCatalog(type = "movie", id = AioCatalogs.SEARCH, name = searchName, extra = listOf(search, skip)))
                add(AddonCatalog(type = "series", id = AioCatalogs.SEARCH, name = searchName, extra = listOf(search, skip)))
                if (settings.animeMetadata) {
                    // AIOMetadata's anime_series and anime_movie searches, each with its own provider.
                    add(
                        AddonCatalog(
                            type = "anime",
                            id = AioCatalogs.SEARCH_ANIME_SERIES,
                            name = AioCatalogEngine.withPrefix(settings, "Anime Series Search"),
                            extra = listOf(search, skip),
                        ),
                    )
                    add(
                        AddonCatalog(
                            type = "anime",
                            id = AioCatalogs.SEARCH_ANIME_MOVIE,
                            name = AioCatalogEngine.withPrefix(settings, "Anime Movies Search"),
                            extra = listOf(search, skip),
                        ),
                    )
                }
                if (settings.peopleSearch) {
                    val name = AioCatalogEngine.withPrefix(settings, "People Search")
                    add(AddonCatalog(type = "movie", id = AioCatalogs.SEARCH_PEOPLE, name = name, extra = listOf(search, skip)))
                    add(AddonCatalog(type = "series", id = AioCatalogs.SEARCH_PEOPLE, name = name, extra = listOf(search, skip)))
                }
                if (settings.aiSearch && settings.geminiApiKey.isNotBlank()) {
                    val name = AioCatalogEngine.withPrefix(settings, "AI Search")
                    add(AddonCatalog(type = "movie", id = AioCatalogs.SEARCH_AI, name = name, extra = listOf(search)))
                    add(AddonCatalog(type = "series", id = AioCatalogs.SEARCH_AI, name = name, extra = listOf(search)))
                }
            }
        }

    internal fun genreOptions(kind: AioGenreKind, type: String, options: AioOptionLists): List<String> = when (kind) {
        AioGenreKind.TMDB_GENRE -> (if (type == "movie") options.tmdbMovieGenres else options.tmdbSeriesGenres)
            .map { it.name }
            .ifEmpty { AioTmdbGenres.forType(type).map { it.second }.sorted() }
        AioGenreKind.YEAR -> AioOptions.years()
        AioGenreKind.LANGUAGE -> options.tmdbLanguages.map { it.name }
        AioGenreKind.COUNTRY -> AioOptions.airingCountries
        AioGenreKind.TRENDING_WINDOW -> AioOptions.trendingWindows
        AioGenreKind.TVDB_GENRE -> options.tvdbGenres.map { it.name }
        AioGenreKind.MAL_GENRE -> options.malGenres.map { it.name }
        AioGenreKind.MAL_STUDIO -> options.malStudios.map { it.name }
        AioGenreKind.WEEKDAY -> AioOptions.weekdays
        AioGenreKind.MAL_SEASON -> options.malSeasons.ifEmpty { listOf(AioOptions.currentMalSeason()) }
        AioGenreKind.LUMIERE_GENRE -> if (type == "movie") options.lumiereMovieGenres else options.lumiereSeriesGenres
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

    private val fingerprintJson = kotlinx.serialization.json.Json { encodeDefaults = true }

    private fun settingsFingerprint(settings: AioMetadataSettings): String {
        // The whole settings plus how much of the option lists is loaded: either changing gives a new URL.
        // The refresh interval only says when catalogs are fetched again: changing it must not
        // throw away every cached catalog by giving the addon a new URL.
        val fingerprinted = settings.copy(catalogRefreshHours = AioCatalogs.DEFAULT_REFRESH_HOURS)
        val text = fingerprintJson.encodeToString(AioMetadataSettings.serializer(), fingerprinted) +
            "|" + AioOptions.lists.value.loadedCount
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

package com.nuvio.app.features.details

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import com.nuvio.app.features.streams.normalizeStreamType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal object MetaDetailsParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(payload: String): MetaDetails {
        val root = json.parseToJsonElement(payload).asJsonObjectOrNull()
            ?: error("Expected top-level JSON object in response")
        val meta = root.extractMetaObject()
            ?: error("Response did not contain a valid meta object")
        val links = meta.links()
        val videos = meta.videos()

        return MetaDetails(
            id = meta.requiredString("id"),
            type = meta.requiredString("type"),
            name = meta.requiredString("name"),
            imdbId = meta.string("imdb_id"),
            tvdbId = listOf("_tvdbId", "tvdb_id").firstNotNullOfOrNull { key ->
                (meta[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
            },
            poster = meta.string("poster"),
            background = meta.string("background") ?: meta.string("landscapePoster")?.takeIf(String::isNotBlank),
            landscapePoster = meta.string("landscapePoster")?.takeIf(String::isNotBlank),
            logo = meta.string("logo"),
            description = meta.string("description"),
            tagline = meta.tagline(),
            releaseInfo = meta.string("releaseInfo"),
            releaseDate = meta.string("released")?.trim()?.takeIf(String::isNotBlank),
            lastAirDate = meta.string("lastAirDate"),
            status = meta.string("status"),
            imdbRating = meta.string("imdbRating"),
            ageRating = meta.ageRating(),
            runtime = meta.string("runtime"),
            genres = meta.stringList("genres"),
            director = meta.directors(links),
            writer = meta.writers(links),
            cast = meta.cast(links),
            crew = meta.crew(links),
            country = meta.string("country"),
            awards = meta.string("awards"),
            language = meta.string("language"),
            website = meta.string("website"),
            hasScheduledVideos = meta.behaviorHints().boolean("hasScheduledVideos") == true,
            defaultVideoId = meta.behaviorHints().string("defaultVideoId"),
            trailers = meta.trailers(),
            links = links,
            seasonPosters = meta.seasonPosters(videos),
            videos = videos,
        )
    }

    /**
     * Reads only the artwork an addon's meta response provides, keeping `landscapePoster` apart
     * from `background` (the full [parse] folds it into the background).
     */
    fun parseArtwork(payload: String): com.nuvio.app.core.poster.AddonArtwork? {
        val root = json.parseToJsonElement(payload).asJsonObjectOrNull() ?: return null
        val meta = root.extractMetaObject() ?: return null
        fun field(name: String): String? =
            (meta[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
        return com.nuvio.app.core.poster.AddonArtwork(
            poster = field("poster"),
            landscapePoster = field("landscapePoster"),
            background = field("background"),
            logo = field("logo"),
        )
    }

    private fun JsonObject.requiredString(name: String): String =
        this[name]?.jsonPrimitive?.contentOrNull ?: error("Missing required field '$name'")

    private fun JsonObject.string(name: String): String? =
        this[name]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.array(name: String): JsonArray =
        this[name] as? JsonArray ?: JsonArray(emptyList())

    private fun JsonObject.stringList(name: String): List<String> =
        array(name).mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }

    private fun JsonObject.stringListOrCsv(name: String): List<String> {
        val value = this[name] ?: return emptyList()
        return when (value) {
            is JsonArray -> value.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) }
            is JsonPrimitive -> value.contentOrNull
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotBlank)
                .orEmpty()
            else -> emptyList()
        }
    }

    private fun JsonObject.links(): List<MetaLink> =
        array("links").mapNotNull { element ->
            val link = element as? JsonObject ?: return@mapNotNull null
            val linkName = link.string("name") ?: return@mapNotNull null
            val category = link.string("category") ?: return@mapNotNull null
            val url = link.string("url") ?: return@mapNotNull null
            MetaLink(name = linkName, category = category, url = url)
        }

    private fun JsonObject.int(name: String): Int? =
        this[name]?.jsonPrimitive?.intOrNull

    private fun JsonObject.boolean(name: String): Boolean? =
        this[name]?.jsonPrimitive?.booleanOrNull

    private fun JsonObject.behaviorHints(): JsonObject =
        this["behaviorHints"] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.extractMetaObject(): JsonObject? {
        val data = this["data"].asJsonObjectOrNull()
        val candidates = listOfNotNull(
            this["meta"].asJsonObjectOrNull(),
            data?.get("meta").asJsonObjectOrNull(),
            data?.takeIf { it.looksLikeMetaObject() },
            this.takeIf { it.looksLikeMetaObject() },
        )
        return candidates.firstOrNull()
    }

    private fun JsonObject.looksLikeMetaObject(): Boolean =
        string("id") != null && string("type") != null && string("name") != null

    private fun JsonObject.ageRating(): String? {
        val appExtras = this["app_extras"] as? JsonObject
        return listOf(
            string("ageRating"),
            appExtras?.string("certificationLocal"),
            appExtras?.string("certification"),
            (this["certification"] as? JsonPrimitive)?.contentOrNull,
        ).firstNotNullOfOrNull { value ->
            value?.trim()?.takeIf(String::isNotBlank)
        }
    }

    private fun JsonObject.directors(links: List<MetaLink>): List<String> {
        val appExtras = this["app_extras"] as? JsonObject
        val topLevel = stringListOrCsv("director")
        val extraDirectors = appExtras.personNameList("directors")
        val linkDirectors = links.filter { link ->
            link.category.equals("director", ignoreCase = true) ||
                link.category.equals("directors", ignoreCase = true)
        }.map(MetaLink::name)

        return (topLevel + extraDirectors + linkDirectors)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }

    private fun JsonObject.tagline(): String? {
        val appExtras = this["app_extras"] as? JsonObject
        return listOf(string("tagline"), appExtras?.string("tagline"))
            .firstNotNullOfOrNull { value -> value?.trim()?.takeIf(String::isNotBlank) }
    }

    /**
     * Directors, then writers, as people with their photos when the addon sends them in
     * `app_extras` (AIOMetadata does), else by name only.
     */
    private fun JsonObject.crew(links: List<MetaLink>): List<MetaPerson> {
        val appExtras = this["app_extras"] as? JsonObject
        val directorNames = directors(links)
        val writerNames = writers(links)
        if (directorNames.isEmpty() && writerNames.isEmpty()) return emptyList()
        val directorRole = runBlocking { getString(Res.string.person_role_director) }
        val writerRole = runBlocking { getString(Res.string.person_role_writer) }
        val directorsWithPhotos = appExtras.people("directors").map { it.copy(role = directorRole) }
        val writersWithPhotos = appExtras.people("writers").map { it.copy(role = writerRole) }
        return mergePeople(
            directorsWithPhotos,
            directorNames.map { MetaPerson(name = it, role = directorRole) },
            writersWithPhotos,
            writerNames.map { MetaPerson(name = it, role = writerRole) },
        )
    }

    private fun JsonObject.cast(links: List<MetaLink>): List<MetaPerson> {
        val appExtras = this["app_extras"] as? JsonObject
        val appExtraCast = appExtras.people("cast")
        val topLevelCast = stringListOrCsv("cast").map { name ->
            MetaPerson(name = name)
        }
        val linkedCast = links.filter { link ->
            link.category.equals("cast", ignoreCase = true) ||
                link.category.equals("actor", ignoreCase = true) ||
                link.category.equals("actors", ignoreCase = true)
        }.map { link ->
            MetaPerson(name = link.name)
        }

        return mergePeople(appExtraCast, topLevelCast, linkedCast)
    }

    private fun JsonObject.writers(links: List<MetaLink>): List<String> {
        val appExtras = this["app_extras"] as? JsonObject
        val topLevel = stringListOrCsv("writer")
        val extraWriters = appExtras.personNameList("writers")
        val linkWriters = links.filter { link ->
            link.category.equals("writer", ignoreCase = true) ||
                link.category.equals("writers", ignoreCase = true) ||
                link.category.equals("screenplay", ignoreCase = true)
        }.map(MetaLink::name)

        return (topLevel + extraWriters + linkWriters)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }

    private fun JsonObject?.personNameList(name: String): List<String> =
        people(name).map(MetaPerson::name)

    private fun JsonObject?.people(name: String): List<MetaPerson> {
        if (this == null) return emptyList()
        return when (val value = this[name]) {
            is JsonArray -> value.mapNotNull { element ->
                when (element) {
                    is JsonObject -> {
                        val personName = element.string("name")?.trim()
                            ?.takeIf(String::isNotBlank)
                            ?: return@mapNotNull null
                        MetaPerson(
                            name = personName,
                            role = element.string("character")?.trim()?.takeIf(String::isNotBlank),
                            photo = element.string("photo")?.trim()?.takeIf(String::isNotBlank),
                            // Without its TMDB id a person cannot be opened from the details screen.
                            tmdbId = (element.int("tmdbId") ?: element.int("tmdb_id"))?.takeIf { it > 0 },
                        )
                    }
                    is JsonPrimitive -> element.contentOrNull
                        ?.trim()
                        ?.takeIf(String::isNotBlank)
                        ?.let(::MetaPerson)
                    else -> null
                }
            }
            is JsonPrimitive -> value.contentOrNull
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotBlank)
                ?.map(::MetaPerson)
                .orEmpty()
            else -> emptyList()
        }
    }

    private fun mergePeople(vararg groups: List<MetaPerson>): List<MetaPerson> {
        val merged = linkedMapOf<String, MetaPerson>()
        groups.forEach { group ->
            group.forEach { person ->
                val normalizedName = person.name.trim()
                if (normalizedName.isBlank()) return@forEach
                val key = normalizedName.lowercase()
                val existing = merged[key]
                merged[key] = if (existing == null) {
                    person.copy(name = normalizedName)
                } else {
                    existing.copy(
                        role = existing.role ?: person.role,
                        photo = existing.photo ?: person.photo,
                        tmdbId = existing.tmdbId ?: person.tmdbId,
                    )
                }
            }
        }
        return merged.values.toList()
    }

    private fun JsonObject.videos(): List<MetaVideo> =
        array("videos").mapNotNull { element ->
            val video = element as? JsonObject ?: return@mapNotNull null
            val id = video.string("id") ?: return@mapNotNull null
            val title = video.string("title") ?: video.string("name") ?: return@mapNotNull null
            MetaVideo(
                id = id,
                title = title,
                released = video.string("released"),
                available = video.boolean("available") ?: true,
                thumbnail = video.string("thumbnail"),
                seasonPoster = video.string("seasonPoster") ?: video.string("season_poster_path"),
                season = video.int("season"),
                episode = video.int("episode"),
                overview = video.string("overview") ?: video.string("description"),
                runtime = parseRuntimeMinutes((video["runtime"] as? JsonPrimitive)?.contentOrNull),
                rating = video.string("rating")?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 },
                streams = video.embeddedStreams(),
                // Anime catalogs number episodes their own way and give the IMDb id and numbering
                // beside them. Read leniently, so one addon's unusual form cannot fail the whole meta.
                imdbId = listOf("imdb_id", "imdbId").firstNotNullOfOrNull { key ->
                    (video[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                        ?.takeIf { IMDB_ID.matches(it) }
                },
                imdbSeason = video.wholeNumber("imdbSeason") ?: video.wholeNumber("imdb_season"),
                imdbEpisode = video.wholeNumber("imdbEpisode") ?: video.wholeNumber("imdb_episode"),
            )
        }

    private val IMDB_ID = Regex("tt\\d+")

    /** A whole number sent as a number or as text; null for anything else. */
    private fun JsonObject.wholeNumber(name: String): Int? {
        val value = this[name] as? JsonPrimitive ?: return null
        val text = value.contentOrNull?.trim() ?: return null
        if (value.isString) return text.toIntOrNull()?.takeIf { it >= 0 }
        return text.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && it >= 0.0 && it <= Int.MAX_VALUE }?.toInt()
    }

    private fun JsonObject.seasonPosters(videos: List<MetaVideo>): Map<Int, String> {
        val appExtras = this["app_extras"] as? JsonObject ?: return emptyMap()
        val keyed = parseKeyedSeasonPosters(appExtras["seasonPosters"])
            .ifEmpty { parseKeyedSeasonPosters(appExtras["seasonPosterByNumber"]) }
        if (keyed.isNotEmpty()) return keyed

        val posters = appExtras["seasonPosters"] as? JsonArray ?: return emptyMap()
        val seasons = videos
            .mapNotNull(MetaVideo::season)
            .filter { it >= SPECIALS_SEASON_NUMBER }
            .distinct()
            .sorted()
        val positiveSeasons = seasons.filter { it > SPECIALS_SEASON_NUMBER }
        val posterSeasons = when {
            seasons.size == posters.size -> seasons
            positiveSeasons.size == posters.size -> positiveSeasons
            positiveSeasons.isNotEmpty() &&
                posters.size == positiveSeasons.size + 1 &&
                posters.firstOrNull() == JsonNull -> listOf(SPECIALS_SEASON_NUMBER) + positiveSeasons
            else -> List(posters.size) { index -> index + 1 }
        }
        return posters.mapIndexedNotNull { index, element ->
            (element as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let { posterSeasons[index] to it }
        }.toMap()
    }

    private fun parseKeyedSeasonPosters(element: JsonElement?): Map<Int, String> {
        val posters = element as? JsonObject ?: return emptyMap()
        return posters.entries.mapNotNull { (key, value) ->
            val season = key.toIntOrNull() ?: return@mapNotNull null
            (value as? JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let { season to it }
        }.toMap()
    }

    /**
     * Reads `trailers` and `trailerStreams`. Both may hold YouTube ids or stream objects with a direct
     * http(s) `url`; trailers with a direct URL come first, since every build can play them in the app.
     */
    private fun JsonObject.trailers(): List<MetaTrailer> =
        parseTrailers(this) { runBlocking { getString(Res.string.generic_trailer) } }

    /** [genericTrailerLabel] names a trailer that has no name or type, read only when needed. */
    internal fun parseTrailers(meta: JsonObject, genericTrailerLabel: () -> String): List<MetaTrailer> = with(meta) {
        val genericTrailer by lazy(genericTrailerLabel)
        val trailerStreams = array("trailerStreams").mapNotNull { it as? JsonObject }
        val streamNamesByYtId = trailerStreams
            .mapNotNull { stream ->
                val ytId = stream.trailerYouTubeKey() ?: return@mapNotNull null
                val name = stream.trailerTitle() ?: return@mapNotNull null
                ytId to name
            }
            .distinctBy { it.first }
            .toMap()

        val fromTrailers = array("trailers").mapNotNull { element ->
            val trailer = element as? JsonObject ?: return@mapNotNull null
            val normalizedKey = trailer.trailerYouTubeKey()
            val directUrl = if (normalizedKey == null) trailer.trailerDirectUrl() else null
            val key = normalizedKey ?: directUrl ?: return@mapNotNull null

            MetaTrailer(
                id = trailer.string("id")?.takeIf(String::isNotBlank) ?: key,
                key = key,
                name = trailer.trailerTitle()
                    ?: normalizedKey?.let { streamNamesByYtId[it] }
                    ?: genericTrailer,
                site = if (directUrl != null) {
                    DIRECT_TRAILER_SITE
                } else {
                    trailer.string("site")?.takeIf(String::isNotBlank) ?: "YouTube"
                },
                size = trailer.int("size"),
                type = trailer.string("type")?.takeIf(String::isNotBlank) ?: genericTrailer,
                official = trailer.boolean("official") == true,
                publishedAt = trailer.string("published_at") ?: trailer.string("publishedAt"),
                seasonNumber = trailer.int("seasonNumber") ?: trailer.int("season_number"),
                displayName = trailer.string("displayName")?.takeIf(String::isNotBlank),
                url = directUrl,
                thumbnail = trailer.optionalTrimmedString("thumbnail"),
            )
        }

        val seenKeys = fromTrailers.mapTo(mutableSetOf()) { it.key }
        val fromStreams = trailerStreams.mapNotNull { stream ->
            val ytId = stream.trailerYouTubeKey()
            val directUrl = if (ytId == null) stream.trailerDirectUrl() else null
            val key = ytId ?: directUrl ?: return@mapNotNull null
            if (!seenKeys.add(key)) return@mapNotNull null
            MetaTrailer(
                id = key,
                key = key,
                name = stream.trailerTitle() ?: genericTrailer,
                site = if (directUrl != null) DIRECT_TRAILER_SITE else "YouTube",
                type = genericTrailer,
                url = directUrl,
                thumbnail = stream.optionalTrimmedString("thumbnail"),
            )
        }

        (fromTrailers + fromStreams).sortedByDescending { it.isDirect }
    }

    private fun JsonObject.optionalTrimmedString(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)

    private fun JsonObject.trailerYouTubeKey(): String? =
        listOf("key", "source", "ytId", "ytid").firstNotNullOfOrNull { optionalTrimmedString(it) }
            ?: optionalTrimmedString("url")?.takeIf { isYouTubeUrl(it) }

    private fun JsonObject.trailerTitle(): String? =
        listOf("name", "title", "description").firstNotNullOfOrNull { optionalTrimmedString(it) }

    private fun JsonObject.trailerDirectUrl(): String? =
        optionalTrimmedString("url")?.takeIf { isHttpTrailerUrl(it) && !isYouTubeUrl(it) }

    private fun isHttpTrailerUrl(url: String): Boolean =
        url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

    /** A YouTube page is no video file: it is resolved like a YouTube id, or opened externally. */
    private val youTubeUrlRegex =
        Regex("""^https?://([a-z0-9-]+\.)*(youtube\.com|youtu\.be|youtube-nocookie\.com)([/?#:]|$)""", RegexOption.IGNORE_CASE)

    private fun isYouTubeUrl(url: String): Boolean = youTubeUrlRegex.containsMatchIn(url)

    private fun JsonObject.embeddedStreams(): List<StreamItem> {
        val arr = this["streams"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val url = obj.string("url")
            val infoHash = obj.string("infoHash")
            val externalUrl = obj.string("externalUrl")
            if (url == null && infoHash == null && externalUrl == null) return@mapNotNull null

            val hintsObj = obj["behaviorHints"] as? JsonObject
            val proxyHeaders = hintsObj
                ?.objectValue("proxyHeaders")
                ?.toProxyHeaders()
            val streamData = obj["streamData"] as? JsonObject
            val addonName = streamData?.string("addon")
                ?: obj.string("name")
                ?: runBlocking { getString(Res.string.source_embedded) }
            StreamItem(
                name = obj.string("name"),
                description = obj.string("description") ?: obj.string("title"),
                url = url,
                infoHash = infoHash,
                fileIdx = obj.int("fileIdx"),
                externalUrl = externalUrl,
                addonName = addonName,
                addonId = "embedded",
                streamType = normalizeStreamType(obj.string("type")),
                behaviorHints = StreamBehaviorHints(
                    bingeGroup = hintsObj?.string("bingeGroup"),
                    notWebReady = (hintsObj?.boolean("notWebReady") ?: false) || proxyHeaders != null,
                    videoSize = hintsObj?.long("videoSize"),
                    filename = hintsObj?.string("filename"),
                    proxyHeaders = proxyHeaders,
                ),
            )
        }
    }

    private fun JsonObject.objectValue(name: String): JsonObject? =
        this[name] as? JsonObject

    private fun JsonObject.stringMap(): Map<String, String> =
        entries.mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() }
                ?.let { key to it }
        }.toMap()

    private fun JsonObject.toProxyHeaders(): StreamProxyHeaders? {
        val requestHeaders = objectValue("request")?.stringMap().orEmpty().takeIf { it.isNotEmpty() }
        val responseHeaders = objectValue("response")?.stringMap().orEmpty().takeIf { it.isNotEmpty() }
        if (requestHeaders == null && responseHeaders == null) {
            return null
        }
        return StreamProxyHeaders(
            request = requestHeaders,
            response = responseHeaders,
        )
    }

    private fun JsonObject.long(name: String): Long? =
        this[name]?.jsonPrimitive?.longOrNull
}

private fun JsonElement?.asJsonObjectOrNull(): JsonObject? = this as? JsonObject

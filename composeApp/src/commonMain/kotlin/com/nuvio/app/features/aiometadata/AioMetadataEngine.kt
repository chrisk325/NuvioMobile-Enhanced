package com.nuvio.app.features.aiometadata

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJson
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.round
import kotlin.time.TimeSource

/**
 * The providers behind the built-in AIOMetadata addon: TMDB for movies and series, TVDB or TVmaze
 * episode lists when chosen, MyAnimeList (through Jikan) for anime, the ARM id mapper between
 * anime ids, and Fanart.tv, TVDB or RPDB for artwork. Every call goes from the device straight to
 * the provider; there is no AIOMetadata server.
 */
internal object AioMetadataEngine {
    private const val TAG = "AIOMetadata"
    private const val TMDB_BASE = "https://api.themoviedb.org/3"
    private const val TVDB_BASE = "https://api4.thetvdb.com/v4"
    private const val TVMAZE_BASE = "https://api.tvmaze.com"
    private const val JIKAN_BASE = "https://api.jikan.moe/v4"
    private const val ARM_BASE = "https://arm.haglund.dev/api/v2"
    private const val FANART_BASE = "https://webservice.fanart.tv/v3"
    private const val RPDB_BASE = "https://api.ratingposterdb.com"
    private const val TMDB_PAGE_SIZE = 20
    private const val JIKAN_PAGE_SIZE = 25
    private const val RESPONSE_CACHE_LIMIT = 200
    private const val JIKAN_MIN_SPACING_MS = 400L

    private val json = Json { ignoreUnknownKeys = true }

    private val cacheLock = SynchronizedObject()
    private val responseCache = LinkedHashMap<String, JsonElement>()

    private val tvdbTokenMutex = Mutex()
    private var tvdbToken: Pair<String, String>? = null

    private val jikanMutex = Mutex()
    private var lastJikanCall: TimeSource.Monotonic.ValueTimeMark? = null

    fun clearCaches() {
        synchronized(cacheLock) { responseCache.clear() }
    }

    // region Catalogs

    suspend fun catalog(
        settings: AioMetadataSettings,
        type: String,
        catalogId: String,
        extras: Map<String, String>,
    ): JsonObject {
        val skip = extras["skip"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val genre = extras["genre"]?.takeIf(String::isNotBlank)
        val search = extras["search"]?.trim()?.takeIf(String::isNotBlank)
        val metas = runCatching {
            when {
                catalogId == AioCatalogs.SEARCH_TMDB -> if (search == null) emptyList() else tmdbSearch(settings, type, search, skip)
                catalogId == AioCatalogs.SEARCH_ANIME -> if (search == null) emptyList() else malSearch(settings, search, skip)
                catalogId == "tvmaze.schedule" -> if (skip > 0) emptyList() else tvmazeSchedule(settings)
                catalogId.startsWith("tmdb.") -> tmdbCatalog(settings, type, catalogId, genre, skip)
                catalogId.startsWith("mal.") -> malCatalog(settings, catalogId, skip)
                else -> emptyList()
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            InAppLogger.warn(TAG, "catalog $type/$catalogId failed: ${InAppLogger.throwableSummary(error)}")
            throw error
        }
        return buildJsonObject {
            put("metas", JsonArray(metas))
        }
    }

    private suspend fun tmdbCatalog(
        settings: AioMetadataSettings,
        type: String,
        catalogId: String,
        genre: String?,
        skip: Int,
    ): List<JsonObject> {
        val media = if (type == "movie") "movie" else "tv"
        val page = skip / TMDB_PAGE_SIZE + 1
        val genreId = genre?.let { AioTmdbGenres.idForName(type, it) }
        val region = settings.region()
        val path = when {
            genreId != null && catalogId == "tmdb.top_rated" ->
                "/discover/$media?with_genres=$genreId&sort_by=vote_average.desc&vote_count.gte=300"
            genreId != null -> "/discover/$media?with_genres=$genreId&sort_by=popularity.desc"
            catalogId == "tmdb.top" -> "/$media/popular"
            catalogId == "tmdb.trending" -> "/trending/$media/week"
            catalogId == "tmdb.top_rated" -> "/$media/top_rated"
            catalogId == "tmdb.now_playing" -> "/movie/now_playing" + (region?.let { "?region=$it" } ?: "")
            catalogId == "tmdb.upcoming" -> "/movie/upcoming" + (region?.let { "?region=$it" } ?: "")
            catalogId == "tmdb.airing_today" -> "/tv/airing_today"
            catalogId == "tmdb.on_the_air" -> "/tv/on_the_air"
            else -> return emptyList()
        }
        val response = tmdbGet(settings, path, mapOf("page" to page.toString()))
        return response.objects("results").mapNotNull { tmdbPreview(settings, it, type) }
    }

    private suspend fun tmdbSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        val media = if (type == "movie") "movie" else "tv"
        val page = skip / TMDB_PAGE_SIZE + 1
        val response = tmdbGet(
            settings,
            "/search/$media",
            mapOf("query" to query, "page" to page.toString(), "include_adult" to "false"),
        )
        return response.objects("results").mapNotNull { tmdbPreview(settings, it, type) }
    }

    private fun tmdbPreview(settings: AioMetadataSettings, item: JsonObject, type: String): JsonObject? {
        val tmdbId = item.int("id") ?: return null
        val name = item.str("title") ?: item.str("name") ?: return null
        val date = item.str("release_date") ?: item.str("first_air_date")
        val poster = rpdbPoster(settings, type, imdbId = null, tmdbId = tmdbId)
            ?: item.str("poster_path")?.let { tmdbImage(it, "w500") }
        val genres = item.ints("genre_ids").mapNotNull { AioTmdbGenres.nameForId(type, it) }
        return buildJsonObject {
            put("id", "tmdb:$tmdbId")
            put("type", type)
            put("name", name)
            poster?.let { put("poster", it) }
            put("posterShape", "poster")
            item.str("backdrop_path")?.let { put("background", tmdbImage(it, "w1280")) }
            item.str("overview")?.let { put("description", it) }
            date?.take(4)?.let { put("releaseInfo", it) }
            item.double("vote_average")?.takeIf { it > 0 }?.let { put("imdbRating", it.oneDecimal()) }
            if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
        }
    }

    private suspend fun tvmazeSchedule(settings: AioMetadataSettings): List<JsonObject> {
        val country = settings.region() ?: "US"
        val schedule = getJson("$TVMAZE_BASE/schedule?country=$country") as? JsonArray ?: return emptyList()
        val seen = mutableSetOf<Int>()
        return schedule.mapNotNull { entry ->
            val show = (entry as? JsonObject)?.obj("show") ?: return@mapNotNull null
            val showId = show.int("id") ?: return@mapNotNull null
            if (!seen.add(showId)) return@mapNotNull null
            val externals = show.obj("externals")
            val imdb = externals?.str("imdb")
            val tvdb = externals?.int("thetvdb")
            val id = imdb ?: tvdb?.let { "tvdb:$it" } ?: return@mapNotNull null
            val poster = imdb?.let { rpdbPoster(settings, "series", imdbId = it, tmdbId = null) }
                ?: show.obj("image")?.let { it.str("original") ?: it.str("medium") }
            buildJsonObject {
                put("id", id)
                put("type", "series")
                put("name", show.str("name") ?: return@mapNotNull null)
                poster?.let { put("poster", it) }
                put("posterShape", "poster")
                show.str("summary")?.stripHtml()?.let { put("description", it) }
                show.str("premiered")?.take(4)?.let { put("releaseInfo", it) }
                show.obj("rating")?.double("average")?.let { put("imdbRating", it.oneDecimal()) }
                val genres = show.strings("genres")
                if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
            }
        }
    }

    private suspend fun malCatalog(settings: AioMetadataSettings, catalogId: String, skip: Int): List<JsonObject> {
        val page = skip / JIKAN_PAGE_SIZE + 1
        val path = when (catalogId) {
            "mal.airing" -> "/seasons/now?page=$page&sfw=true"
            "mal.upcoming" -> "/seasons/upcoming?page=$page&sfw=true"
            "mal.top_anime" -> "/top/anime?page=$page&sfw=true"
            "mal.most_popular" -> "/top/anime?filter=bypopularity&page=$page&sfw=true"
            "mal.top_movies" -> "/top/anime?type=movie&page=$page&sfw=true"
            "mal.most_favorites" -> "/top/anime?filter=favorite&page=$page&sfw=true"
            else -> return emptyList()
        }
        return malPreviews(settings, jikanGet(path))
    }

    private suspend fun malSearch(settings: AioMetadataSettings, query: String, skip: Int): List<JsonObject> {
        val page = skip / JIKAN_PAGE_SIZE + 1
        return malPreviews(settings, jikanGet("/anime?q=${query.aioPercentEncode()}&page=$page&sfw=true"))
    }

    @Suppress("UNUSED_PARAMETER")
    private fun malPreviews(settings: AioMetadataSettings, response: JsonObject): List<JsonObject> {
        val seen = mutableSetOf<Int>()
        return response.objects("data").mapNotNull { anime ->
            val malId = anime.int("mal_id") ?: return@mapNotNull null
            if (!seen.add(malId)) return@mapNotNull null
            val name = anime.str("title_english") ?: anime.str("title") ?: return@mapNotNull null
            buildJsonObject {
                put("id", "mal:$malId")
                put("type", anime.malStremioType())
                put("name", name)
                anime.malPoster()?.let { put("poster", it) }
                put("posterShape", "poster")
                anime.str("synopsis")?.let { put("description", it) }
                anime.malYear()?.let { put("releaseInfo", it.toString()) }
                anime.double("score")?.let { put("imdbRating", it.oneDecimal()) }
                val genres = anime.objects("genres").mapNotNull { it.str("name") }
                if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
            }
        }
    }

    // endregion

    // region Meta

    suspend fun meta(settings: AioMetadataSettings, type: String, id: String): JsonObject {
        val meta = runCatching {
            when {
                id.startsWith("mal:") -> animeMeta(settings, malId = id.idNumber("mal:"), requestedId = id, kitsuHint = null)
                id.startsWith("kitsu:") -> {
                    val kitsuId = id.idNumber("kitsu:")
                    val mapping = armIds("kitsu", kitsuId)
                    val malId = mapping?.int("myanimelist") ?: error("No MyAnimeList id for $id")
                    animeMeta(settings, malId = malId, requestedId = id, kitsuHint = kitsuId)
                }
                else -> standardMeta(settings, type, id)
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            InAppLogger.warn(TAG, "meta $type/$id failed: ${InAppLogger.throwableSummary(error)}")
            throw error
        }
        return buildJsonObject { put("meta", meta) }
    }

    private suspend fun standardMeta(settings: AioMetadataSettings, type: String, id: String): JsonObject {
        val isMovie = type == "movie"
        val tmdbId = resolveTmdbId(settings, isMovie, id)
        if (tmdbId == null) {
            if (!isMovie && (settings.seriesProvider == AioSeriesProvider.TVMAZE || id.startsWith("tvdb:"))) {
                return tvmazeStandaloneMeta(settings, id) ?: error("Nothing found for $id")
            }
            error("No TMDB entry for $id")
        }
        return if (isMovie) tmdbMovieMeta(settings, tmdbId, id) else seriesMeta(settings, tmdbId, id)
    }

    private suspend fun resolveTmdbId(settings: AioMetadataSettings, isMovie: Boolean, id: String): Int? {
        val findKey = when {
            id.startsWith("tmdb:") -> return id.idNumber("tmdb:")
            id.startsWith("tt") -> id.substringBefore(':') to "imdb_id"
            id.startsWith("tvdb:") -> id.idNumber("tvdb:").toString() to "tvdb_id"
            else -> return null
        }
        val found = tmdbGet(settings, "/find/${findKey.first}", mapOf("external_source" to findKey.second))
        return found.objects(if (isMovie) "movie_results" else "tv_results").firstOrNull()?.int("id")
    }

    private suspend fun tmdbMovieMeta(settings: AioMetadataSettings, tmdbId: Int, requestedId: String): JsonObject {
        val details = tmdbGet(
            settings,
            "/movie/$tmdbId",
            mapOf(
                "append_to_response" to "credits,videos,images,external_ids,release_dates",
                "include_image_language" to settings.imageLanguages(),
                "include_video_language" to "${settings.lang2()},en",
            ),
        )
        val imdbId = details.str("imdb_id") ?: details.obj("external_ids")?.str("imdb_id")
        val ids = ArtIds(tmdbId = tmdbId, imdbId = imdbId, tvdbId = null)
        val art = resolveArt(settings, isMovie = true, ids = ids, tmdbDetails = details)
        return buildJsonObject {
            put("id", requestedId)
            put("type", "movie")
            put("name", details.str("title") ?: details.str("original_title") ?: requestedId)
            imdbId?.let { put("imdb_id", it) }
            put("moviedb_id", tmdbId)
            putArt(art)
            details.str("overview")?.let { put("description", it) }
            details.str("release_date")?.let { date ->
                put("releaseInfo", date.take(4))
                put("released", date.toIsoDate())
            }
            details.int("runtime")?.takeIf { it > 0 }?.let { put("runtime", "$it min") }
            details.double("vote_average")?.takeIf { it > 0 }?.let { put("imdbRating", it.oneDecimal()) }
            putGenres(details)
            details.str("status")?.let { put("status", it) }
            details.str("homepage")?.let { put("website", it) }
            details.str("original_language")?.let { put("language", it) }
            details.objects("production_countries").mapNotNull { it.str("name") }
                .takeIf { it.isNotEmpty() }?.let { put("country", it.joinToString(", ")) }
            movieCertification(details, settings.region())?.let { put("ageRating", it) }
            putCredits(details.obj("credits"), creators = emptyList())
            putTrailers(details.obj("videos"))
            putJsonObject("behaviorHints") {
                put("defaultVideoId", imdbId ?: requestedId)
            }
        }
    }

    private suspend fun seriesMeta(settings: AioMetadataSettings, tmdbId: Int, requestedId: String): JsonObject {
        val details = tmdbGet(
            settings,
            "/tv/$tmdbId",
            mapOf(
                "append_to_response" to "credits,videos,images,external_ids,content_ratings",
                "include_image_language" to settings.imageLanguages(),
                "include_video_language" to "${settings.lang2()},en",
            ),
        )
        val externalIds = details.obj("external_ids")
        val imdbId = externalIds?.str("imdb_id")
        val tvdbId = externalIds?.int("tvdb_id") ?: requestedId.takeIf { it.startsWith("tvdb:") }?.idNumber("tvdb:")
        val videoBase = imdbId ?: when {
            requestedId.startsWith("tt") -> requestedId.substringBefore(':')
            requestedId.startsWith("tmdb:") || requestedId.startsWith("tvdb:") -> requestedId
            else -> "tmdb:$tmdbId"
        }

        val videos = when (settings.seriesProvider) {
            AioSeriesProvider.TVDB -> tvdbId?.takeIf { settings.tvdbApiKey.isNotBlank() }?.let {
                runCatching { tvdbEpisodes(settings, it, videoBase) }.getOrNull()
            }
            AioSeriesProvider.TVMAZE -> runCatching { tvmazeEpisodes(imdbId, tvdbId, videoBase) }.getOrNull()
            AioSeriesProvider.TMDB -> null
        }?.takeIf { it.isNotEmpty() } ?: tmdbEpisodes(settings, tmdbId, details, videoBase)

        val ids = ArtIds(tmdbId = tmdbId, imdbId = imdbId, tvdbId = tvdbId)
        val art = resolveArt(settings, isMovie = false, ids = ids, tmdbDetails = details)
        val status = details.str("status")
        val firstYear = details.str("first_air_date")?.take(4)
        val lastYear = details.str("last_air_date")?.take(4)
        val ended = status == "Ended" || status == "Canceled"
        return buildJsonObject {
            put("id", requestedId)
            put("type", "series")
            put("name", details.str("name") ?: details.str("original_name") ?: requestedId)
            imdbId?.let { put("imdb_id", it) }
            tvdbId?.let { put("tvdb_id", it.toString()) }
            put("moviedb_id", tmdbId)
            putArt(art)
            details.str("overview")?.let { put("description", it) }
            firstYear?.let {
                put("releaseInfo", if (ended && lastYear != null && lastYear != it) "$it-$lastYear" else if (ended) it else "$it-")
            }
            details.str("first_air_date")?.let { put("released", it.toIsoDate()) }
            details.str("last_air_date")?.let { put("lastAirDate", it) }
            status?.let { put("status", it) }
            details.ints("episode_run_time").firstOrNull()?.takeIf { it > 0 }?.let { put("runtime", "$it min") }
            details.double("vote_average")?.takeIf { it > 0 }?.let { put("imdbRating", it.oneDecimal()) }
            putGenres(details)
            details.str("homepage")?.let { put("website", it) }
            details.str("original_language")?.let { put("language", it) }
            details.strings("origin_country").takeIf { it.isNotEmpty() }?.let { put("country", it.joinToString(", ")) }
            tvCertification(details, settings.region())?.let { put("ageRating", it) }
            putCredits(details.obj("credits"), creators = details.objects("created_by").mapNotNull { it.str("name") })
            putTrailers(details.obj("videos"))
            put("videos", JsonArray(videos))
            putJsonObject("behaviorHints") {
                put("hasScheduledVideos", !ended)
            }
        }
    }

    private suspend fun tmdbEpisodes(
        settings: AioMetadataSettings,
        tmdbId: Int,
        details: JsonObject,
        videoBase: String,
    ): List<JsonObject> {
        val seasons = details.objects("seasons").mapNotNull { it.int("season_number") }
        if (seasons.isEmpty()) return emptyList()
        val seasonPosters = details.objects("seasons").mapNotNull { season ->
            val number = season.int("season_number") ?: return@mapNotNull null
            season.str("poster_path")?.let { number to tmdbImage(it, "w500") }
        }.toMap()
        val chunks = seasons.chunked(20)
        val seasonObjects = coroutineScope {
            chunks.map { chunk ->
                async {
                    val response = tmdbGet(
                        settings,
                        "/tv/$tmdbId",
                        mapOf("append_to_response" to chunk.joinToString(",") { "season/$it" }),
                    )
                    chunk.mapNotNull { number -> response.obj("season/$number")?.let { number to it } }
                }
            }.awaitAll().flatten()
        }
        return seasonObjects.sortedBy { it.first }.flatMap { (seasonNumber, season) ->
            season.objects("episodes").mapNotNull { episode ->
                val number = episode.int("episode_number") ?: return@mapNotNull null
                buildJsonObject {
                    put("id", "$videoBase:$seasonNumber:$number")
                    put("title", episode.str("name") ?: "Episode $number")
                    put("season", seasonNumber)
                    put("episode", number)
                    episode.str("air_date")?.let { put("released", it.toIsoDate()) }
                    episode.str("still_path")?.let { put("thumbnail", tmdbImage(it, "w500")) }
                    episode.str("overview")?.let { put("overview", it) }
                    episode.int("runtime")?.takeIf { it > 0 }?.let { put("runtime", "$it min") }
                    episode.double("vote_average")?.takeIf { it > 0 }?.let { put("rating", it.oneDecimal()) }
                    seasonPosters[seasonNumber]?.let { put("seasonPoster", it) }
                }
            }
        }
    }

    private suspend fun tvdbEpisodes(settings: AioMetadataSettings, tvdbId: Int, videoBase: String): List<JsonObject> {
        val language = settings.tvdbLanguage()
        val episodes = mutableListOf<JsonObject>()
        var page = 0
        while (page < 20) {
            val response = tvdbGet(settings, "/series/$tvdbId/episodes/default/$language?page=$page")
            val data = response.obj("data") ?: break
            episodes += data.objects("episodes")
            val next = response.obj("links")?.str("next")
            if (next.isNullOrBlank()) break
            page++
        }
        return episodes.mapNotNull { episode ->
            val season = episode.int("seasonNumber") ?: return@mapNotNull null
            val number = episode.int("number") ?: return@mapNotNull null
            buildJsonObject {
                put("id", "$videoBase:$season:$number")
                put("title", episode.str("name") ?: "Episode $number")
                put("season", season)
                put("episode", number)
                episode.str("aired")?.let { put("released", it.toIsoDate()) }
                episode.str("image")?.let { put("thumbnail", it.tvdbImageUrl()) }
                episode.str("overview")?.let { put("overview", it) }
                episode.int("runtime")?.takeIf { it > 0 }?.let { put("runtime", "$it min") }
            }
        }.sortedWith(compareBy({ it.int("season") ?: 0 }, { it.int("episode") ?: 0 }))
    }

    private suspend fun tvmazeShow(imdbId: String?, tvdbId: Int?): JsonObject? {
        val lookup = when {
            imdbId != null -> "$TVMAZE_BASE/lookup/shows?imdb=$imdbId"
            tvdbId != null -> "$TVMAZE_BASE/lookup/shows?thetvdb=$tvdbId"
            else -> return null
        }
        val show = getJson(lookup) as? JsonObject ?: return null
        val showId = show.int("id") ?: return null
        return getJson("$TVMAZE_BASE/shows/$showId?embed[]=episodes&embed[]=cast") as? JsonObject
    }

    private suspend fun tvmazeEpisodes(imdbId: String?, tvdbId: Int?, videoBase: String): List<JsonObject> {
        val show = tvmazeShow(imdbId, tvdbId) ?: return emptyList()
        return tvmazeVideos(show, videoBase)
    }

    private fun tvmazeVideos(show: JsonObject, videoBase: String): List<JsonObject> =
        show.obj("_embedded")?.objects("episodes").orEmpty().mapNotNull { episode ->
            val season = episode.int("season") ?: return@mapNotNull null
            val number = episode.int("number") ?: return@mapNotNull null
            buildJsonObject {
                put("id", "$videoBase:$season:$number")
                put("title", episode.str("name") ?: "Episode $number")
                put("season", season)
                put("episode", number)
                (episode.str("airstamp") ?: episode.str("airdate")?.toIsoDate())?.let { put("released", it) }
                episode.obj("image")?.let { it.str("original") ?: it.str("medium") }?.let { put("thumbnail", it) }
                episode.str("summary")?.stripHtml()?.let { put("overview", it) }
                episode.int("runtime")?.takeIf { it > 0 }?.let { put("runtime", "$it min") }
                episode.obj("rating")?.double("average")?.let { put("rating", it.oneDecimal()) }
            }
        }

    /** A series TMDB does not know, described by TVmaze alone. */
    private suspend fun tvmazeStandaloneMeta(settings: AioMetadataSettings, requestedId: String): JsonObject? {
        val imdbId = requestedId.takeIf { it.startsWith("tt") }?.substringBefore(':')
        val tvdbId = requestedId.takeIf { it.startsWith("tvdb:") }?.idNumber("tvdb:")
        val show = tvmazeShow(imdbId, tvdbId) ?: return null
        val showImdb = show.obj("externals")?.str("imdb") ?: imdbId
        val videoBase = showImdb ?: requestedId
        val art = resolveArt(
            settings,
            isMovie = false,
            ids = ArtIds(tmdbId = null, imdbId = showImdb, tvdbId = show.obj("externals")?.int("thetvdb") ?: tvdbId),
            tmdbDetails = null,
        )
        val poster = art.poster ?: show.obj("image")?.let { it.str("original") ?: it.str("medium") }
        return buildJsonObject {
            put("id", requestedId)
            put("type", "series")
            put("name", show.str("name") ?: requestedId)
            showImdb?.let { put("imdb_id", it) }
            putArt(art.copy(poster = poster))
            show.str("summary")?.stripHtml()?.let { put("description", it) }
            show.str("premiered")?.let {
                put("releaseInfo", it.take(4))
                put("released", it.toIsoDate())
            }
            show.str("status")?.let { put("status", it) }
            show.obj("rating")?.double("average")?.let { put("imdbRating", it.oneDecimal()) }
            val genres = show.strings("genres")
            if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
            show.str("officialSite")?.let { put("website", it) }
            val cast = show.obj("_embedded")?.objects("cast").orEmpty().take(15)
            if (cast.isNotEmpty()) {
                putJsonArray("cast") { cast.mapNotNull { it.obj("person")?.str("name") }.forEach { add(it) } }
                putJsonObject("app_extras") {
                    putJsonArray("cast") {
                        cast.forEach { member ->
                            val person = member.obj("person") ?: return@forEach
                            addJsonObject {
                                put("name", person.str("name") ?: return@addJsonObject)
                                member.obj("character")?.str("name")?.let { put("character", it) }
                                person.obj("image")?.str("medium")?.let { put("photo", it) }
                            }
                        }
                    }
                }
            }
            put("videos", JsonArray(tvmazeVideos(show, videoBase)))
            putJsonObject("behaviorHints") { put("hasScheduledVideos", show.str("status") == "Running") }
        }
    }

    private suspend fun animeMeta(
        settings: AioMetadataSettings,
        malId: Int,
        requestedId: String,
        kitsuHint: Int?,
    ): JsonObject {
        val anime = jikanGet("/anime/$malId/full").obj("data") ?: error("MyAnimeList has no anime $malId")
        val mapping = runCatching { armIds("myanimelist", malId) }.getOrNull()
        val kitsuId = kitsuHint ?: mapping?.int("kitsu")
        val imdbId = mapping?.str("imdb")
        val tmdbId = mapping?.int("themoviedb")
        val tvdbId = mapping?.int("thetvdb")
        val stremioType = anime.malStremioType()
        val isMovie = stremioType == "movie"

        // TMDB adds the wide artwork and logos MyAnimeList does not have.
        val tmdbDetails = tmdbId?.let { id ->
            runCatching {
                tmdbGet(
                    settings,
                    if (isMovie) "/movie/$id" else "/tv/$id",
                    mapOf("append_to_response" to "images", "include_image_language" to settings.imageLanguages()),
                )
            }.getOrNull()
        }
        val art = resolveArt(
            settings,
            isMovie = isMovie,
            ids = ArtIds(tmdbId = tmdbId, imdbId = imdbId, tvdbId = tvdbId),
            tmdbDetails = tmdbDetails,
        )
        val poster = when (settings.posterSource) {
            AioArtSource.TMDB -> anime.malPoster() ?: art.poster
            else -> art.poster ?: anime.malPoster()
        }
        val background = art.background ?: anime.malPoster()

        val videos = if (isMovie) emptyList() else animeEpisodes(anime, malId, kitsuId)
        return buildJsonObject {
            put("id", requestedId)
            put("type", stremioType)
            put("name", anime.str("title_english") ?: anime.str("title") ?: requestedId)
            imdbId?.let { put("imdb_id", it) }
            kitsuId?.let { put("kitsu_id", it.toString()) }
            put("mal_id", malId.toString())
            tvdbId?.let { put("tvdb_id", it.toString()) }
            poster?.let { put("poster", it) }
            background?.let { put("background", it) }
            art.logo?.let { put("logo", it) }
            anime.str("synopsis")?.let { put("description", it) }
            anime.malYear()?.let { put("releaseInfo", it.toString()) }
            anime.obj("aired")?.str("from")?.let { put("released", it) }
            anime.str("status")?.let { put("status", it) }
            anime.str("rating")?.let { put("ageRating", it.substringBefore(" - ")) }
            anime.str("duration")?.let { duration ->
                Regex("(\\d+) min").find(duration)?.groupValues?.get(1)?.let { put("runtime", "$it min") }
            }
            anime.double("score")?.let { put("imdbRating", it.oneDecimal()) }
            val genres = (anime.objects("genres") + anime.objects("themes")).mapNotNull { it.str("name") }.distinct()
            if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
            val studios = anime.objects("studios").mapNotNull { it.str("name") }
            if (studios.isNotEmpty()) putJsonArray("director") { studios.forEach { add(it) } }
            anime.obj("trailer")?.str("youtube_id")?.let { key ->
                putJsonArray("trailers") {
                    addJsonObject {
                        put("source", key)
                        put("type", "Trailer")
                        put("name", "Trailer")
                    }
                }
            }
            if (!isMovie) put("videos", JsonArray(videos))
            putJsonObject("behaviorHints") {
                if (isMovie) put("defaultVideoId", imdbId ?: kitsuId?.let { "kitsu:$it" } ?: requestedId)
                put("hasScheduledVideos", anime.bool("airing") == true)
            }
        }
    }

    private suspend fun animeEpisodes(anime: JsonObject, malId: Int, kitsuId: Int?): List<JsonObject> {
        val videoBase = kitsuId?.let { "kitsu:$it" } ?: "mal:$malId"
        val episodes = mutableListOf<JsonObject>()
        var page = 1
        while (page <= 10) {
            val response = runCatching { jikanGet("/anime/$malId/episodes?page=$page") }.getOrNull() ?: break
            episodes += response.objects("data")
            if (response.obj("pagination")?.bool("has_next_page") != true) break
            page++
        }
        val byNumber = episodes.mapNotNull { episode -> episode.int("mal_id")?.let { it to episode } }.toMap()
        val count = maxOf(anime.int("episodes") ?: 0, byNumber.keys.maxOrNull() ?: 0)
        val poster = anime.malPoster()
        return (1..count).map { number ->
            val episode = byNumber[number]
            buildJsonObject {
                put("id", "$videoBase:$number")
                put("title", episode?.str("title") ?: "Episode $number")
                put("season", 1)
                put("episode", number)
                episode?.str("aired")?.let { put("released", it) }
                poster?.let { put("thumbnail", it) }
                episode?.double("score")?.let { put("rating", it.oneDecimal()) }
            }
        }
    }

    // endregion

    // region Artwork

    private data class ArtIds(val tmdbId: Int?, val imdbId: String?, val tvdbId: Int?)

    private data class Art(val poster: String?, val background: String?, val logo: String?)

    private suspend fun resolveArt(
        settings: AioMetadataSettings,
        isMovie: Boolean,
        ids: ArtIds,
        tmdbDetails: JsonObject?,
    ): Art {
        val tmdbPoster = tmdbDetails?.let { tmdbPickImage(settings, it.obj("images")?.objects("posters").orEmpty(), preferTextless = false) }
            ?.let { tmdbImage(it, "w500") }
            ?: tmdbDetails?.str("poster_path")?.let { tmdbImage(it, "w500") }
        val tmdbBackground = tmdbDetails?.str("backdrop_path")?.let { tmdbImage(it, "w1280") }
            ?: tmdbDetails?.let { tmdbPickImage(settings, it.obj("images")?.objects("backdrops").orEmpty(), preferTextless = true) }
                ?.let { tmdbImage(it, "w1280") }
        val tmdbLogo = tmdbDetails?.let { tmdbPickImage(settings, it.obj("images")?.objects("logos").orEmpty(), preferTextless = false) }
            ?.let { tmdbImage(it, "w500") }

        val needsFanart = settings.fanartApiKey.isNotBlank() &&
            AioArtSource.FANART in listOf(settings.posterSource, settings.backgroundSource, settings.logoSource)
        val fanart = if (needsFanart) runCatching { fanartArt(settings, isMovie, ids) }.getOrNull() else null

        val needsTvdb = settings.tvdbApiKey.isNotBlank() && ids.tvdbId != null && !isMovie &&
            AioArtSource.TVDB in listOf(settings.posterSource, settings.backgroundSource, settings.logoSource)
        val tvdb = if (needsTvdb) runCatching { tvdbArt(settings, ids.tvdbId!!) }.getOrNull() else null

        val rpdb = rpdbPoster(settings, if (isMovie) "movie" else "series", ids.imdbId, ids.tmdbId)

        fun pick(source: AioArtSource, fromFanart: String?, fromTvdb: String?, tmdb: String?): String? = when (source) {
            AioArtSource.FANART -> fromFanart ?: tmdb
            AioArtSource.TVDB -> fromTvdb ?: tmdb
            else -> tmdb
        }
        return Art(
            poster = if (settings.posterSource == AioArtSource.RPDB) rpdb ?: tmdbPoster
            else pick(settings.posterSource, fanart?.poster, tvdb?.poster, tmdbPoster),
            background = pick(settings.backgroundSource, fanart?.background, tvdb?.background, tmdbBackground),
            logo = pick(settings.logoSource, fanart?.logo, tvdb?.logo, tmdbLogo),
        )
    }

    private fun tmdbPickImage(settings: AioMetadataSettings, images: List<JsonObject>, preferTextless: Boolean): String? {
        val lang = settings.lang2()
        fun rank(image: JsonObject): Int = when (image.str("iso_639_1")) {
            null -> if (preferTextless) 0 else 2
            lang -> if (preferTextless) 1 else 0
            "en" -> if (preferTextless) 2 else 1
            else -> 3
        }
        return images
            .sortedWith(compareBy<JsonObject>({ rank(it) }, { -(it.double("vote_average") ?: 0.0) }))
            .firstOrNull { rank(it) < 3 }
            ?.str("file_path")
    }

    private suspend fun fanartArt(settings: AioMetadataSettings, isMovie: Boolean, ids: ArtIds): Art? {
        val key = settings.fanartApiKey
        val url = if (isMovie) {
            val id = ids.tmdbId?.toString() ?: ids.imdbId ?: return null
            "$FANART_BASE/movies/$id?api_key=$key"
        } else {
            val id = ids.tvdbId ?: return null
            "$FANART_BASE/tv/$id?api_key=$key"
        }
        val response = getJson(url) as? JsonObject ?: return null
        val lang = settings.lang2()
        fun best(vararg fields: String, textless: Boolean = false): String? {
            val images = fields.flatMap { response.objects(it) }
            fun rank(image: JsonObject): Int = when (image.str("lang")) {
                lang -> if (textless) 1 else 0
                "en" -> if (textless) 2 else 1
                "00", null -> if (textless) 0 else 2
                else -> 3
            }
            return images
                .sortedWith(compareBy<JsonObject>({ rank(it) }, { -(it.str("likes")?.toIntOrNull() ?: 0) }))
                .firstOrNull()
                ?.str("url")
        }
        return if (isMovie) {
            Art(
                poster = best("movieposter"),
                background = best("moviebackground", textless = true),
                logo = best("hdmovielogo", "movielogo"),
            )
        } else {
            Art(
                poster = best("tvposter"),
                background = best("showbackground", textless = true),
                logo = best("hdtvlogo", "clearlogo"),
            )
        }
    }

    private suspend fun tvdbArt(settings: AioMetadataSettings, tvdbId: Int): Art? {
        val data = tvdbGet(settings, "/series/$tvdbId/artworks").obj("data") ?: return null
        val artworks = data.objects("artworks")
        val lang3 = settings.tvdbLanguage()
        fun best(type: Int, textless: Boolean = false): String? = artworks
            .filter { it.int("type") == type }
            .sortedWith(
                compareBy<JsonObject>(
                    {
                        when (it.str("language")) {
                            lang3 -> if (textless) 1 else 0
                            "eng" -> if (textless) 2 else 1
                            null -> if (textless) 0 else 2
                            else -> 3
                        }
                    },
                    { -(it.double("score") ?: 0.0) },
                ),
            )
            .firstOrNull()
            ?.str("image")
            ?.tvdbImageUrl()
        return Art(poster = best(2), background = best(3, textless = true), logo = best(23))
    }

    private fun rpdbPoster(settings: AioMetadataSettings, type: String, imdbId: String?, tmdbId: Int?): String? {
        if (settings.posterSource != AioArtSource.RPDB) return null
        val key = settings.rpdbApiKey.takeIf(String::isNotBlank) ?: return null
        return when {
            imdbId != null -> "$RPDB_BASE/$key/imdb/poster-default/$imdbId.jpg?fallback=true"
            tmdbId != null -> {
                val kind = if (type == "movie") "movie" else "series"
                "$RPDB_BASE/$key/tmdb/poster-default/$kind-$tmdbId.jpg?fallback=true"
            }
            else -> null
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putArt(art: Art) {
        art.poster?.let { put("poster", it) }
        art.background?.let { put("background", it) }
        art.logo?.let { put("logo", it) }
    }

    // endregion

    // region Shared meta parts

    private fun kotlinx.serialization.json.JsonObjectBuilder.putGenres(details: JsonObject) {
        val genres = details.objects("genres").mapNotNull { it.str("name") }
        if (genres.isNotEmpty()) putJsonArray("genres") { genres.forEach { add(it) } }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putCredits(credits: JsonObject?, creators: List<String>) {
        val cast = credits?.objects("cast").orEmpty().take(20)
        val crew = credits?.objects("crew").orEmpty()
        val directors = (creators + crew.filter { it.str("job") == "Director" }.mapNotNull { it.str("name") }).distinct()
        val writers = crew.filter { it.str("department") == "Writing" }.mapNotNull { it.str("name") }.distinct().take(6)
        if (cast.isNotEmpty()) putJsonArray("cast") { cast.mapNotNull { it.str("name") }.forEach { add(it) } }
        if (directors.isNotEmpty()) putJsonArray("director") { directors.forEach { add(it) } }
        if (writers.isNotEmpty()) putJsonArray("writer") { writers.forEach { add(it) } }
        if (cast.isNotEmpty()) {
            putJsonObject("app_extras") {
                putJsonArray("cast") {
                    cast.forEach { member ->
                        val name = member.str("name") ?: return@forEach
                        addJsonObject {
                            put("name", name)
                            member.str("character")?.let { put("character", it) }
                            member.str("profile_path")?.let { put("photo", tmdbImage(it, "w185")) }
                        }
                    }
                }
            }
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putTrailers(videos: JsonObject?) {
        val trailers = videos?.objects("results").orEmpty()
            .filter { it.str("site") == "YouTube" && it.str("type") in setOf("Trailer", "Teaser") }
            .sortedWith(compareBy({ if (it.str("type") == "Trailer") 0 else 1 }, { if (it.bool("official") == true) 0 else 1 }))
            .take(5)
        if (trailers.isEmpty()) return
        putJsonArray("trailers") {
            trailers.forEach { video ->
                val key = video.str("key") ?: return@forEach
                addJsonObject {
                    put("source", key)
                    put("type", video.str("type") ?: "Trailer")
                    video.str("name")?.let { put("name", it) }
                    video.bool("official")?.let { put("official", it) }
                    video.str("published_at")?.let { put("published_at", it) }
                }
            }
        }
    }

    private fun movieCertification(details: JsonObject, region: String?): String? {
        val results = details.obj("release_dates")?.objects("results").orEmpty()
        fun forCountry(country: String): String? = results.firstOrNull { it.str("iso_3166_1") == country }
            ?.objects("release_dates")?.firstNotNullOfOrNull { it.str("certification") }
        return region?.let(::forCountry) ?: forCountry("US")
    }

    private fun tvCertification(details: JsonObject, region: String?): String? {
        val results = details.obj("content_ratings")?.objects("results").orEmpty()
        fun forCountry(country: String): String? = results.firstOrNull { it.str("iso_3166_1") == country }?.str("rating")
        return region?.let(::forCountry) ?: forCountry("US")
    }

    // endregion

    // region HTTP

    private suspend fun tmdbGet(settings: AioMetadataSettings, path: String, params: Map<String, String> = emptyMap()): JsonObject {
        val key = settings.tmdbApiKey.ifBlank { TmdbSettingsRepository.effectiveApiKey() }
        require(key.isNotBlank()) { "No TMDB API key" }
        val query = buildList {
            add("api_key=${key.aioPercentEncode()}")
            if (params["language"] == null) add("language=${settings.language.aioPercentEncode()}")
            params.forEach { (name, value) -> add("$name=${value.aioPercentEncode()}") }
        }.joinToString("&")
        val separator = if ('?' in path) "&" else "?"
        return getJson("$TMDB_BASE$path$separator$query") as? JsonObject ?: error("Unexpected TMDB response")
    }

    private suspend fun tvdbGet(settings: AioMetadataSettings, path: String): JsonObject {
        val token = tvdbToken(settings.tvdbApiKey)
        val url = "$TVDB_BASE$path"
        cached(url)?.let { return it as JsonObject }
        val text = httpGetTextWithHeaders(url, mapOf("Authorization" to "Bearer $token"))
        val parsed = json.parseToJsonElement(text) as? JsonObject ?: error("Unexpected TVDB response")
        remember(url, parsed)
        return parsed
    }

    private suspend fun tvdbToken(apiKey: String): String = tvdbTokenMutex.withLock {
        tvdbToken?.takeIf { it.first == apiKey }?.let { return@withLock it.second }
        val body = buildJsonObject { put("apikey", apiKey) }.toString()
        val response = json.parseToJsonElement(httpPostJson("$TVDB_BASE/login", body)) as? JsonObject
        val token = response?.obj("data")?.str("token") ?: error("TVDB login failed")
        tvdbToken = apiKey to token
        token
    }

    private suspend fun jikanGet(path: String): JsonObject {
        val url = "$JIKAN_BASE$path"
        cached(url)?.let { return it as JsonObject }
        // Jikan allows three requests a second; space them out and retry once when throttled.
        repeat(2) { attempt ->
            jikanMutex.withLock {
                lastJikanCall?.elapsedNow()?.inWholeMilliseconds?.let { elapsed ->
                    if (elapsed < JIKAN_MIN_SPACING_MS) delay(JIKAN_MIN_SPACING_MS - elapsed)
                }
                lastJikanCall = TimeSource.Monotonic.markNow()
            }
            val result = runCatching { httpGetText(url) }
            result.getOrNull()?.let { text ->
                val parsed = json.parseToJsonElement(text) as? JsonObject ?: error("Unexpected Jikan response")
                remember(url, parsed)
                return parsed
            }
            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            if (attempt == 1) throw error ?: IllegalStateException("Jikan request failed")
            delay(1_200L)
        }
        error("Jikan request failed")
    }

    private suspend fun armIds(source: String, id: Int): JsonObject? {
        val element = getJson("$ARM_BASE/ids?source=$source&id=$id")
        return when (element) {
            is JsonObject -> element
            is JsonArray -> element.firstOrNull() as? JsonObject
            else -> null
        }
    }

    private suspend fun getJson(url: String): JsonElement {
        cached(url)?.let { return it }
        val parsed = json.parseToJsonElement(httpGetText(url))
        remember(url, parsed)
        return parsed
    }

    private fun cached(url: String): JsonElement? = synchronized(cacheLock) { responseCache[url] }

    private fun remember(url: String, value: JsonElement) = synchronized(cacheLock) {
        responseCache.remove(url)
        responseCache[url] = value
        while (responseCache.size > RESPONSE_CACHE_LIMIT) {
            responseCache.remove(responseCache.keys.first())
        }
    }

    // endregion
}

// region JSON and value helpers

private fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject

private fun JsonObject.str(name: String): String? =
    (this[name] as? JsonPrimitive)?.takeIf { it.isString || it.contentOrNull != null }
        ?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

private fun JsonObject.int(name: String): Int? {
    val primitive = this[name] as? JsonPrimitive ?: return null
    return primitive.intOrNull ?: primitive.contentOrNull?.toDoubleOrNull()?.toInt()
}

private fun JsonObject.double(name: String): Double? = (this[name] as? JsonPrimitive)?.doubleOrNull

private fun JsonObject.bool(name: String): Boolean? =
    (this[name] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

private fun JsonObject.objects(name: String): List<JsonObject> =
    (this[name] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun JsonObject.ints(name: String): List<Int> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()

private fun JsonObject.strings(name: String): List<String> =
    (this[name] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty()

private fun JsonObject.malStremioType(): String = if (str("type") == "Movie") "movie" else "series"

private fun JsonObject.malPoster(): String? {
    val images = obj("images") ?: return null
    return images.obj("webp")?.str("large_image_url")
        ?: images.obj("jpg")?.str("large_image_url")
        ?: images.obj("jpg")?.str("image_url")
}

private fun JsonObject.malYear(): Int? =
    int("year") ?: obj("aired")?.obj("prop")?.obj("from")?.int("year")

private fun String.idNumber(prefix: String): Int =
    removePrefix(prefix).substringBefore(':').toIntOrNull() ?: error("Bad id $this")

private fun tmdbImage(path: String, size: String): String = "https://image.tmdb.org/t/p/$size$path"

private fun String.tvdbImageUrl(): String =
    if (startsWith("http")) this else "https://artworks.thetvdb.com$this"

private fun String.toIsoDate(): String = if (length == 10) "${this}T00:00:00.000Z" else this

private fun String.stripHtml(): String =
    replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()

private fun Double.oneDecimal(): String {
    val rounded = round(this * 10) / 10
    val whole = rounded.toLong()
    val tenth = round((rounded - whole) * 10).toInt()
    return "$whole.$tenth"
}

private fun AioMetadataSettings.lang2(): String = language.substringBefore('-').lowercase().ifBlank { "en" }

private fun AioMetadataSettings.region(): String? =
    language.substringAfter('-', "").uppercase().takeIf { it.length == 2 }

private fun AioMetadataSettings.imageLanguages(): String =
    listOf(lang2(), "en", "null").distinct().joinToString(",")

private fun AioMetadataSettings.tvdbLanguage(): String = when (lang2()) {
    "en" -> "eng"
    "de" -> "deu"
    "fr" -> "fra"
    "es" -> "spa"
    "it" -> "ita"
    "pt" -> "por"
    "nl" -> "nld"
    "ja" -> "jpn"
    "ko" -> "kor"
    "zh" -> "zho"
    "ru" -> "rus"
    "pl" -> "pol"
    "sv" -> "swe"
    "da" -> "dan"
    "fi" -> "fin"
    "no", "nb" -> "nor"
    "tr" -> "tur"
    "ar" -> "ara"
    "he" -> "heb"
    "hi" -> "hin"
    "cs" -> "ces"
    "hu" -> "hun"
    "el" -> "ell"
    "ro" -> "ron"
    "uk" -> "ukr"
    else -> "eng"
}

// endregion

/** TMDB's genre ids, which its discover endpoint filters by. */
internal object AioTmdbGenres {
    private val movie = listOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
        27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance", 878 to "Science Fiction",
        10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
    )
    private val series = listOf(
        10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
        18 to "Drama", 10751 to "Family", 10762 to "Kids", 9648 to "Mystery", 10763 to "News",
        10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk",
        10768 to "War & Politics", 37 to "Western",
    )

    fun forType(type: String): List<Pair<Int, String>> = if (type == "movie") movie else series

    fun idForName(type: String, name: String): Int? =
        forType(type).firstOrNull { it.second.equals(name, ignoreCase = true) }?.first

    fun nameForId(type: String, id: Int): String? = forType(type).firstOrNull { it.first == id }?.second
}

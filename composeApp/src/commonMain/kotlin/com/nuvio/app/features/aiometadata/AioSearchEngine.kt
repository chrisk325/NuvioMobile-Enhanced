package com.nuvio.app.features.aiometadata

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** AIOMetadata's getSearch: title search per provider, anime search, people search and AI search. */
internal object AioSearchEngine {
    private const val PAGE_SIZE = 20

    suspend fun search(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        val isMovie = type == "movie"
        val provider = if (isMovie) settings.movieSearch else settings.seriesSearch
        val items = when (provider) {
            AioSearchProvider.TMDB -> tmdbSearch(settings, type, query, skip)
            AioSearchProvider.TVDB -> if (settings.tvdbApiKey.isBlank()) tmdbSearch(settings, type, query, skip) else tvdbSearch(settings, type, query, skip)
            AioSearchProvider.TVMAZE -> if (isMovie) tmdbSearch(settings, type, query, skip) else tvmazeSearch(query, skip)
            AioSearchProvider.IMDB -> imdbSearch(type, query, skip)
            // Without a LumiereDB address AIOMetadata falls back to the default provider, TMDB.
            AioSearchProvider.LUMIERE -> if (settings.lumiereApiBase.isBlank()) tmdbSearch(settings, type, query, skip) else lumiereSearch(settings, type, query, skip)
        }
        return AioCatalogEngine.tmdbPreviews(settings, items)
    }

    private suspend fun tmdbSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<AioListItem> {
        val media = if (type == "movie") "movie" else "tv"
        val page = skip / PAGE_SIZE + 1
        val results = AioHttp.tmdb(
            settings,
            "/search/$media",
            mapOf("query" to query, "page" to page.toString(), "include_adult" to settings.includeAdult.toString()),
        ).objects("results")
        return results.mapNotNull { item -> item.int("id")?.let { AioListItem(type, tmdbId = it) } }
    }

    private suspend fun tvdbSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<AioListItem> {
        val kind = if (type == "movie") "movie" else "series"
        val response = AioHttp.tvdb(settings, "/search?query=${query.aioPercentEncode()}&type=$kind&limit=$PAGE_SIZE&offset=$skip")
        return response.objects("data").mapNotNull { row ->
            val remote = row.objects("remote_ids")
            fun remoteId(source: String) = remote.firstOrNull { it.str("sourceName")?.contains(source, ignoreCase = true) == true }?.str("id")
            AioListItem(
                type = type,
                tmdbId = remoteId("TheMovieDB")?.toIntOrNull(),
                imdbId = remoteId("IMDB"),
                tvdbId = row.str("tvdb_id")?.toIntOrNull() ?: row.str("id")?.substringAfter('-')?.toIntOrNull(),
                name = row.str("name"),
                poster = row.str("image_url") ?: row.str("thumbnail"),
                year = row.str("year"),
            )
        }
    }

    /** AIOMetadata's performLumiereSearch: LumiereDB's ranking, built with the usual providers. One page. */
    private suspend fun lumiereSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<AioListItem> {
        if (skip > 0) return emptyList()
        return AioLumiere.search(settings, type, query).map { AioListItem(type, imdbId = it) }
    }

    private suspend fun tvmazeSearch(query: String, skip: Int): List<AioListItem> {
        if (skip > 0) return emptyList()
        val results = AioHttp.getJson("${AioHttp.TVMAZE_BASE}/search/shows?q=${query.aioPercentEncode()}") as? JsonArray
            ?: return emptyList()
        return results.objects().mapNotNull { row ->
            val show = row.obj("show") ?: return@mapNotNull null
            AioListItem(
                type = "series",
                imdbId = show.obj("externals")?.str("imdb"),
                tvdbId = show.obj("externals")?.int("thetvdb"),
                name = show.str("name"),
                poster = show.obj("image")?.let { it.str("original") ?: it.str("medium") },
                year = show.str("premiered")?.take(4),
            )
        }
    }

    /** IMDb's suggestion service, as AIOMetadata's IMDb search uses. */
    private suspend fun imdbSearch(type: String, query: String, skip: Int): List<AioListItem> {
        if (skip > 0) return emptyList()
        val response = AioHttp.getObject("https://v3.sg.media-imdb.com/suggestion/titles/x/${query.aioPercentEncode()}.json")
        val movieKinds = setOf("movie", "tvMovie", "video", "short")
        val seriesKinds = setOf("tvSeries", "tvMiniSeries")
        return response.objects("d").mapNotNull { row ->
            val id = row.str("id")?.takeIf { it.startsWith("tt") } ?: return@mapNotNull null
            val kind = row.str("qid") ?: return@mapNotNull null
            val matches = if (type == "movie") kind in movieKinds else kind in seriesKinds
            if (!matches) return@mapNotNull null
            AioListItem(
                type = type,
                imdbId = id,
                name = row.str("l"),
                poster = row.obj("i")?.str("imageUrl"),
                year = row.int("y")?.toString(),
            )
        }
    }

    /**
     * AIOMetadata's anime_series and anime_movie searches. [type] is "series" or "movie"; each
     * has its own provider, and every provider answers with all formats, so results are kept to
     * the formats getSearch keeps for that type.
     */
    suspend fun animeSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        val provider = if (type == "movie") settings.animeMovieSearchProvider else settings.animeSeriesSearchProvider
        return when (provider) {
            // Simkl needs a connected Simkl account; without one, or when Simkl fails, MAL answers.
            AioAnimeSearchProvider.SIMKL -> {
                val simkl = if (AioSimklSearch.usable()) {
                    try {
                        AioSimklSearch.animeSearch(settings, type, query, skip)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                simkl ?: malSearch(settings, type, query, skip)
            }
            AioAnimeSearchProvider.KITSU -> kitsuSearch(settings, type, query, skip)
            AioAnimeSearchProvider.MAL -> malSearch(settings, type, query, skip)
        }
    }

    /**
     * The formats getSearch keeps; series drop OVAs and specials when they show IMDb ids. MAL names
     * the special format "tv special", while Kitsu and Simkl call it "special".
     */
    internal fun animeFormatsFor(settings: AioMetadataSettings, type: String, malNames: Boolean = false): Set<String> = when {
        type == "movie" -> setOf("movie")
        settings.animeUseImdbIdForCatalogAndSearch -> setOf("tv", "ona")
        else -> setOf("tv", "ova", "ona", if (malNames) "tv special" else "special")
    }

    private suspend fun malSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        val page = skip / AioCatalogEngine.JIKAN_PAGE_SIZE + 1
        val sfw = if (settings.sfw) "&sfw=true" else ""
        val results = AioHttp.jikan("/anime?q=${query.aioPercentEncode()}&limit=${AioCatalogEngine.JIKAN_PAGE_SIZE}&page=$page$sfw")
        val formats = animeFormatsFor(settings, type, malNames = true)
        val matching = results.objects("data").filter { it.str("type")?.lowercase() in formats }
        return AioCatalogEngine.malPreviews(settings, matching)
    }

    private suspend fun kitsuSearch(settings: AioMetadataSettings, requestedType: String, query: String, skip: Int): List<JsonObject> {
        val response = AioHttp.kitsu("/anime?filter[text]=${query.aioPercentEncode()}&page[limit]=20&page[offset]=$skip")
        val formats = animeFormatsFor(settings, requestedType)
        return response.objects("data").mapNotNull { row ->
            val kitsuId = row.str("id")?.toIntOrNull() ?: return@mapNotNull null
            val attributes = row.obj("attributes") ?: return@mapNotNull null
            if (settings.sfw && attributes.bool("nsfw") == true) return@mapNotNull null
            if (attributes.str("subtype")?.lowercase() !in formats) return@mapNotNull null
            val type = if (attributes.str("subtype") == "movie") "movie" else "series"
            val imdbId = if (settings.animeUseImdbIdForCatalogAndSearch && type == "series") {
                AioHttp.armIds("kitsu", kitsuId)?.str("imdb")
            } else {
                null
            }
            val itemId = imdbId ?: "kitsu:$kitsuId"
            val ids = AioIds(id = itemId, kitsuId = kitsuId, imdbId = imdbId)
            val art = AioArt.applyPatterns(
                settings,
                type,
                ids,
                AioArtSet(
                    poster = attributes.obj("posterImage")?.let { it.str("original") ?: it.str("large") },
                    background = attributes.obj("coverImage")?.let { it.str("original") ?: it.str("large") },
                ),
            )
            kotlinx.serialization.json.buildJsonObject {
                put("id", kotlinx.serialization.json.JsonPrimitive(itemId))
                put("type", kotlinx.serialization.json.JsonPrimitive(type))
                put("name", kotlinx.serialization.json.JsonPrimitive(AioMetaEngine.kitsuTitle(settings, attributes) ?: return@mapNotNull null))
                art.poster?.let { put("poster", kotlinx.serialization.json.JsonPrimitive(it)) }
                put("posterShape", kotlinx.serialization.json.JsonPrimitive("poster"))
                art.background?.let { put("background", kotlinx.serialization.json.JsonPrimitive(it)) }
                put("description", kotlinx.serialization.json.JsonPrimitive(AioMetaEngine.describe(settings, attributes.str("synopsis"), "KITSU", null)))
                attributes.str("startDate")?.take(4)?.let { put("releaseInfo", kotlinx.serialization.json.JsonPrimitive(it)) }
                attributes.double("averageRating")?.let { put("imdbRating", kotlinx.serialization.json.JsonPrimitive((it / 10).oneDecimal())) }
            }
        }
    }

    /** The best matching person's work of the asked type, most popular first. */
    suspend fun peopleSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        if (settings.peopleSearchProvider == AioPeopleSearchProvider.LUMIERE && settings.lumiereApiBase.isNotBlank()) {
            // AIOMetadata's performLumierePeopleSearch: the person's titles in LumiereDB's order, a page at a time.
            val titles = AioLumiere.peopleSearch(settings, type, query).drop(skip).take(PAGE_SIZE)
            return AioCatalogEngine.tmdbPreviews(settings, titles.map { AioListItem(type, imdbId = it) })
        }
        val person = AioHttp.tmdb(settings, "/search/person", mapOf("query" to query, "include_adult" to settings.includeAdult.toString()))
            .objects("results").firstOrNull() ?: return emptyList()
        val personId = person.int("id") ?: return emptyList()
        val credits = AioHttp.tmdb(settings, "/person/$personId/combined_credits")
        val media = if (type == "movie") "movie" else "tv"
        val work = (credits.objects("cast") + credits.objects("crew").filter { it.str("job") in setOf("Director", "Creator", "Writer", "Screenplay") })
            .filter { it.str("media_type") == media }
            .filterNot { media == "tv" && it.ints("genre_ids").any { genre -> genre == 10767 || genre == 10763 } }
            .distinctBy { it.int("id") }
            .sortedByDescending { it.double("popularity") ?: 0.0 }
            .drop(skip)
            .take(PAGE_SIZE)
        return AioCatalogEngine.tmdbPreviews(settings, work.mapNotNull { it.int("id")?.let { id -> AioListItem(type, tmdbId = id) } })
    }

    /** Gemini turns a description into titles, which TMDB then resolves, as AIOMetadata's AI search. */
    suspend fun aiSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        if (skip > 0) return emptyList()
        val key = settings.geminiApiKey.takeIf(String::isNotBlank) ?: error("AI search needs a Gemini API key")
        val kind = if (type == "movie") "movies" else "TV series"
        val prompt = """
            You recommend $kind. The request is: "$query".
            Answer with only a JSON array of up to 20 objects, most relevant first, each {"title": string, "year": number}.
            Use the original release title and first release year. No commentary, no markdown.
        """.trimIndent()
        val answer = AioHttp.gemini(key, settings.aiModel, prompt)
        val jsonText = answer.substringAfter('[', "").substringBeforeLast(']', "")
        val suggestions = runCatching { AioHttp.json.parseToJsonElement("[$jsonText]") as? JsonArray }.getOrNull()
            ?.objects().orEmpty()
        val media = if (type == "movie") "movie" else "tv"
        val items = suggestions.mapNotNull { suggestion ->
            val title = suggestion.str("title") ?: return@mapNotNull null
            val year = suggestion.int("year")
            val params = buildMap<String, String> {
                put("query", title)
                put("include_adult", settings.includeAdult.toString())
                if (year != null) put(if (type == "movie") "primary_release_year" else "first_air_date_year", year.toString())
            }
            val found = try {
                AioHttp.tmdb(settings, "/search/$media", params).objects("results").firstOrNull()
                    ?: AioHttp.tmdb(settings, "/search/$media", mapOf("query" to title)).objects("results").firstOrNull()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
            found?.int("id")?.let { AioListItem(type, tmdbId = it) }
        }
        return AioCatalogEngine.tmdbPreviews(settings, items)
    }
}

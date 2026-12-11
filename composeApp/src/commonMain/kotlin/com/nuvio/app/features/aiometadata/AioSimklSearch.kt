package com.nuvio.app.features.aiometadata

import com.nuvio.app.features.simkl.SimklApi
import com.nuvio.app.features.simkl.SimklApiRequest
import com.nuvio.app.features.simkl.SimklAuthRepository
import com.nuvio.app.features.simkl.SimklConfig
import com.nuvio.app.features.simkl.SimklHttpMethod
import com.nuvio.app.features.simkl.SimklRetryPolicy
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * AIOMetadata's Simkl anime search (simkl.search.series and simkl.search.movie in getSearch).
 *
 * Simkl searches every translated title it stores, so it finds titles by aliases that MAL and
 * Kitsu miss. As upstream does, each result is turned into a MAL id and built through the same
 * anime path MAL and Kitsu search use, so the anime ID provider and "use IMDb ID for
 * catalog/search" still apply. A result with no MAL id falls back to its TMDB or IMDb id.
 *
 * The app is a Simkl AUTH V2 app, and Simkl answers such an app with 401 user_token_required
 * unless the user's token comes along (upstream's simklUserTokenIfRequired). Requests therefore
 * go through the app's Simkl client with the connected account's token, and without a connected
 * account the search falls back to MyAnimeList, as upstream does.
 */
internal object AioSimklSearch {
    private const val PAGE_SIZE = 20

    /** Simkl clamps the page at 20. */
    private const val MAX_PAGE = 20
    private const val DETAIL_CONCURRENCY = 4

    /** Search results carry only simkl and tmdb ids; what Simkl's records add is kept here. */
    private const val ID_CACHE_LIMIT = 1000
    private val idCache = LinkedHashMap<String, AioIds>()
    private val idCacheLock = SynchronizedObject()

    /** Simkl answers nothing without a client id, which the app is built with. */
    fun available(): Boolean = SimklConfig.CLIENT_ID.isNotBlank()

    /** Whether a search can run now: a client id and a connected Simkl account. */
    fun usable(): Boolean {
        if (!available()) return false
        SimklAuthRepository.ensureLoaded()
        return SimklAuthRepository.isAuthenticated.value
    }

    /** GET through the app's Simkl client, with the user's token; null on any failure. */
    private suspend fun simklGet(path: String, query: Map<String, String>): kotlinx.serialization.json.JsonElement? = try {
        val response = SimklApi.client.execute(
            SimklApiRequest(
                method = SimklHttpMethod.GET,
                path = path,
                query = query,
                requiresAuthentication = true,
                retryPolicy = SimklRetryPolicy.TRANSIENT_FAILURES,
            ),
        )
        if (response.status in 200..299 && response.body.isNotBlank()) AioHttp.json.parseToJsonElement(response.body) else null
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }

    suspend fun animeSearch(settings: AioMetadataSettings, type: String, query: String, skip: Int): List<JsonObject> {
        val page = skip / PAGE_SIZE + 1
        if (page > MAX_PAGE) return emptyList()
        val response = simklGet(
            "/search/anime",
            mapOf("q" to query, "limit" to PAGE_SIZE.toString(), "page" to page.toString(), "extended" to "full"),
        ) ?: error("Simkl search failed")
        val results = (response as? JsonArray)?.objects().orEmpty()
        if (results.isEmpty()) return emptyList()

        // Simkl's anime endpoint answers with every format at once; search names it "type"
        // (tv, movie, ova, ona, special, music), other objects "anime_type".
        val formats = AioSearchEngine.animeFormatsFor(settings, type)
        val matching = results.filter { item ->
            (item.str("anime_type") ?: item.str("type"))?.lowercase() in formats
        }
        if (matching.isEmpty()) return emptyList()

        val semaphore = Semaphore(DETAIL_CONCURRENCY)
        val resolved = coroutineScope {
            matching.map { item -> async { semaphore.withPermit { resolveIds(item) } } }.awaitAll()
        }

        val stubs = matching.mapIndexed { index, item ->
            resolved[index].malId?.let { malStub(item, it, type) }
        }
        val malRows = AioCatalogEngine.malPreviewsAligned(settings, stubs.map { it ?: JsonObject(emptyMap()) })

        val fallbackItems = matching.mapIndexed { index, item ->
            val ids = resolved[index]
            if (ids.malId != null || (ids.tmdbId == null && ids.imdbId == null && ids.tvdbId == null)) {
                null
            } else {
                AioListItem(
                    type = type,
                    tmdbId = ids.tmdbId,
                    imdbId = ids.imdbId,
                    tvdbId = ids.tvdbId,
                    name = item.title(),
                    poster = posterUrl(item.str("poster")),
                    year = item.int("year")?.toString(),
                )
            }
        }
        val fallbackRows = coroutineScope {
            fallbackItems.map { item ->
                async { item?.let { AioCatalogEngine.tmdbPreviews(settings, listOf(it)).firstOrNull() } }
            }.awaitAll()
        }

        return matching.indices
            .mapNotNull { index -> malRows[index] ?: fallbackRows[index] }
            .distinctBy { it.str("id") }
    }

    /**
     * Search carries few ids. MAL, AniList, Kitsu or AniDB ids are mapped through ARM; anything
     * left over is read from Simkl's own record, the only place a simkl id becomes a MAL id.
     */
    private suspend fun resolveIds(item: JsonObject): AioIds {
        val fromSearch = item.obj("ids")?.let(::idsOf) ?: AioIds()
        if (fromSearch.malId != null) return fromSearch
        val simklId = item.obj("ids")?.let { it.str("simkl_id") ?: it.str("simkl") }
        simklId?.let { id -> synchronized(idCacheLock) { idCache[id] } }?.let { return fromSearch.merge(it) }
        val viaArm = armIds(fromSearch)
        if (viaArm?.malId != null || simklId == null) return fromSearch.merge(viaArm)
        val detailIds = (simklGet("/anime/$simklId", mapOf("extended" to "full")) as? JsonObject)?.obj("ids")?.let(::idsOf)
            ?: return fromSearch.merge(viaArm)
        val merged = fromSearch.merge(viaArm).merge(detailIds)
        val resolved = if (merged.malId != null) merged else merged.merge(armIds(merged))
        synchronized(idCacheLock) {
            idCache[simklId] = resolved
            while (idCache.size > ID_CACHE_LIMIT) idCache.remove(idCache.keys.first())
        }
        return resolved
    }

    private suspend fun armIds(ids: AioIds): AioIds? = when {
        ids.anilistId != null -> AioIds.fromArm(AioHttp.armIds("anilist", ids.anilistId))
        ids.kitsuId != null -> AioIds.fromArm(AioHttp.armIds("kitsu", ids.kitsuId))
        ids.anidbId != null -> AioIds.fromArm(AioHttp.armIds("anidb", ids.anidbId))
        else -> null
    }

    private fun idsOf(ids: JsonObject): AioIds = AioIds(
        malId = ids.positiveInt("mal"),
        anilistId = ids.positiveInt("anilist"),
        kitsuId = ids.positiveInt("kitsu"),
        anidbId = ids.positiveInt("anidb"),
        tmdbId = ids.positiveInt("tmdb"),
        tvdbId = ids.positiveInt("tvdb"),
        imdbId = ids.str("imdb")?.let { if (it.startsWith("tt")) it else "tt$it" }?.takeIf { it.length > 2 },
    )

    private fun JsonObject.positiveInt(name: String): Int? = int(name)?.takeIf { it > 0 }

    private fun JsonObject.title(): String? = str("title") ?: str("title_romaji") ?: str("title_en")

    /** `_m` is the largest true 2:3 poster Simkl stores; upstream serves it through wsrv.nl. */
    private fun posterUrl(poster: String?): String? =
        poster?.let { "https://wsrv.nl/?url=https://simkl.in/posters/${it}_m.webp&q=90" }

    /**
     * Simkl's search row in the shape of a Jikan record, as upstream's parseSimklItems builds it,
     * so the MAL preview path can read it.
     */
    private fun malStub(item: JsonObject, malId: Int, type: String): JsonObject? {
        val title = item.title() ?: return null
        val year = item.int("year")
        val ratings = item.obj("ratings")
        val score = ratings?.obj("mal")?.double("rating") ?: ratings?.obj("simkl")?.double("rating")
        return buildJsonObject {
            put("mal_id", malId)
            put("type", if (type == "movie") "Movie" else "TV")
            put("title", title.replace("\\'", "'"))
            item.str("title_en")?.let { put("title_english", it) }
            item.str("overview")?.let { put("synopsis", it) }
            score?.let { put("score", it) }
            posterUrl(item.str("poster"))?.let { poster ->
                putJsonObject("images") { putJsonObject("jpg") { put("large_image_url", poster) } }
            }
            year?.let { putJsonObject("aired") { put("from", "$it-01-01") } }
        }
    }
}

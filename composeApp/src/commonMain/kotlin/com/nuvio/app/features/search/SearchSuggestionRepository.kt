package com.nuvio.app.features.search

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.buildTmdbUrl
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One type-ahead entry shown under the search field while the user is typing. */
data class SearchSuggestion(
    val title: String,
    val year: String? = null,
    /** True when the title is in one of the user's connected media servers (Jellyfin, Emby, Plex...). */
    val inLibrary: Boolean = false,
)

/**
 * Type-ahead title suggestions for the Search screen.
 *
 * TMDB's `search/multi` powers the suggestions in every mode (addons or media server), so they show
 * up as soon as the user types, before any addon/server search has answered. TMDB suggestions follow
 * the TMDB enrichment toggle and only use the user's own API key. When a media server is
 * connected, titles from its search results are merged in first, so library matches lead the list.
 */
object SearchSuggestionRepository {
    private const val MAX_SUGGESTIONS = 6
    private const val CACHE_SIZE = 64
    private const val EXACT_MATCH_MIN_POPULARITY = 3.0

    private val json = Json { ignoreUnknownKeys = true }
    private val cacheMutex = Mutex()
    private val cache = linkedMapOf<String, List<SearchSuggestion>>()

    /**
     * Fetches TMDB title suggestions for [query]. Returns an empty list on failure, when TMDB
     * enrichment or its search suggestions module is turned off, or when the user has not entered their own TMDB API key
     * (the app's built-in key is never used here).
     */
    suspend fun tmdbSuggestions(query: String): List<SearchSuggestion> {
        val normalized = query.trim()
        if (normalized.length < 2) return emptyList()
        val settings = TmdbSettingsRepository.snapshot()
        if (!settings.enabled || !settings.useSearchSuggestions) return emptyList()
        val apiKey = settings.apiKey.trim().takeIf(String::isNotBlank) ?: return emptyList()
        val language = settings.language.ifBlank { "en" }
        val cacheKey = "${apiKey.hashCode()}|${language.lowercase()}|${normalized.lowercase()}"
        cacheMutex.withLock { cache[cacheKey] }?.let { return it }

        val suggestions = try {
            fetchSuggestions(normalized, apiKey, language)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn("Search/Suggestions", "TMDB suggestions failed: ${InAppLogger.throwableSummary(error)}")
            return emptyList()
        }

        cacheMutex.withLock {
            cache[cacheKey] = suggestions
            while (cache.size > CACHE_SIZE) cache.remove(cache.keys.first())
        }
        return suggestions
    }

    /**
     * Searches TMDB for [query]. If none of the results actually contain what was typed (usually a
     * typo: "avenfers", "avvenger", "avender"), a few looser queries from
     * [SearchFuzzyMatcher.fallbackQueries] are searched too, and every candidate within the allowed
     * number of typos is ranked by closeness, then popularity.
     */
    private suspend fun fetchSuggestions(
        query: String,
        apiKey: String,
        language: String,
    ): List<SearchSuggestion> {
        val primary = searchTmdb("search/multi", query, apiKey, language)
        // An exact hit only counts if it is a real title, not an obscure one that happens to be
        // spelled like the typo (TMDB has a near-zero-popularity film called "Avangers").
        if (primary.any { it.popularity >= EXACT_MATCH_MIN_POPULARITY && SearchFuzzyMatcher.distance(query, it.title) == 0 }) {
            return primary.toSuggestions().take(MAX_SUGGESTIONS)
        }

        val fallbackQueries = SearchFuzzyMatcher.fallbackQueries(query)
        if (fallbackQueries.isEmpty()) return primary.toSuggestions().take(MAX_SUGGESTIONS)
        InAppLogger.debug("Search/Suggestions", "no close match, fuzzy fallback queries=${fallbackQueries.size}")
        val fallback = coroutineScope {
            fallbackQueries
                .map { fallbackQuery ->
                    async {
                        try {
                            // search/multi pads short prefixes with people ("aven" -> actors named
                            // Aven), pushing titles off the first page, so short ones query movies
                            // and shows separately.
                            if (fallbackQuery.length >= 5) {
                                searchTmdb("search/multi", fallbackQuery, apiKey, language)
                            } else {
                                coroutineScope {
                                    val movies = async { searchTmdb("search/movie", fallbackQuery, apiKey, language) }
                                    val shows = async { searchTmdb("search/tv", fallbackQuery, apiKey, language) }
                                    movies.await() + shows.await()
                                }
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_error: Throwable) {
                            emptyList()
                        }
                    }
                }
                .awaitAll()
                .flatten()
        }

        val allowedTypos = SearchFuzzyMatcher.allowedTypos(query)
        val close = (primary + fallback)
            .map { candidate -> candidate to SearchFuzzyMatcher.rank(query, candidate.title) }
            .filter { (_, rank) -> rank.first <= allowedTypos }
            .sortedWith(
                compareBy<Pair<TmdbCandidate, Triple<Int, Int, Int>>> { (_, rank) -> rank.first }
                    .thenBy { (_, rank) -> rank.second }
                    .thenBy { (_, rank) -> rank.third }
                    .thenByDescending { (candidate, _) -> candidate.popularity },
            )
            .map { (candidate, _) -> candidate }
        // Keep TMDB's own (non-close) hits for the typed query after the corrected ones.
        return (close + primary).toSuggestions().take(MAX_SUGGESTIONS)
    }

    private suspend fun searchTmdb(
        endpoint: String,
        query: String,
        apiKey: String,
        language: String,
    ): List<TmdbCandidate> {
        val impliedMediaType = when (endpoint) {
            "search/movie" -> "movie"
            "search/tv" -> "tv"
            else -> null
        }
        val url = buildTmdbUrl(
            endpoint = endpoint,
            apiKey = apiKey,
            query = mapOf(
                "query" to query.encodeURLParameter(),
                "language" to language.encodeURLParameter(),
                "include_adult" to "false",
                "page" to "1",
            ),
        )
        val body = json.decodeFromString<TmdbMultiSearchResponse>(httpGetText(url))
        return body.results
            .filter { (it.mediaType ?: impliedMediaType).let { type -> type == "movie" || type == "tv" } }
            .mapNotNull { result ->
                val title = (result.title ?: result.name)?.trim()?.takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
                TmdbCandidate(
                    title = title,
                    year = (result.releaseDate ?: result.firstAirDate)
                        ?.take(4)
                        ?.takeIf { it.length == 4 && it.all(Char::isDigit) },
                    popularity = result.popularity ?: 0.0,
                )
            }
    }

    private fun List<TmdbCandidate>.toSuggestions(): List<SearchSuggestion> =
        map { SearchSuggestion(title = it.title, year = it.year) }.distinctBy { it.dedupeKey() }

    /** Titles from media-server search sections (already loaded by [SearchRepository]) that match [query]. */
    fun serverSuggestions(query: String, sections: List<HomeCatalogSection>): List<SearchSuggestion> {
        val normalized = query.trim()
        if (normalized.isBlank()) return emptyList()
        return sections
            .asSequence()
            .filter { it.target is CatalogTarget.Server }
            .flatMap { it.items.asSequence() }
            // Typo-tolerant, so a library title still shows up for "avenfers".
            .filter { SearchFuzzyMatcher.matches(normalized, it.name) }
            .map { item ->
                SearchSuggestion(
                    title = item.name.trim(),
                    year = item.releaseInfo?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) },
                    inLibrary = true,
                )
            }
            .distinctBy { it.dedupeKey() }
            .toList()
    }

    /** Library titles first, then TMDB titles not already listed; capped to a short list. */
    fun merge(
        query: String,
        server: List<SearchSuggestion>,
        tmdb: List<SearchSuggestion>,
    ): List<SearchSuggestion> {
        val normalized = query.trim()
        val combined = server.take(MAX_SUGGESTIONS / 2 + 1) +
            tmdb.filter { suggestion ->
                server.none { libraryItem ->
                    libraryItem.title.equals(suggestion.title, ignoreCase = true) &&
                        // Server items sometimes lack a year: match on the title alone then.
                        (libraryItem.year == null || suggestion.year == null || libraryItem.year == suggestion.year)
                }
            }
        return combined
            // Hide a lone suggestion that is exactly what the user already typed.
            .filterNot { combined.size == 1 && it.title.equals(normalized, ignoreCase = true) }
            .take(MAX_SUGGESTIONS)
    }

    private fun SearchSuggestion.dedupeKey(): String = "${title.lowercase()}|${year.orEmpty()}"
}

@Serializable
private data class TmdbMultiSearchResponse(
    val results: List<TmdbMultiSearchResult> = emptyList(),
)

@Serializable
private data class TmdbMultiSearchResult(
    @SerialName("media_type") val mediaType: String? = null,
    val title: String? = null,
    val name: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("first_air_date") val firstAirDate: String? = null,
    val popularity: Double? = null,
)

private data class TmdbCandidate(
    val title: String,
    val year: String?,
    val popularity: Double,
)

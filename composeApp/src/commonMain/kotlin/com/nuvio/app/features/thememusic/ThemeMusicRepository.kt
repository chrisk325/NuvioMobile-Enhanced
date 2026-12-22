package com.nuvio.app.features.thememusic

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.tmdb.TmdbService
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

private const val SHOW_THEMES_URL = "https://tvthemes.plexapp.com"
private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
private const val CACHE_ENTRIES = 200

/**
 * Finds a short piece of theme music for a title: a show's opening from Plex's theme archive, else
 * (and for every movie) the preview clip of its soundtrack's main theme from the iTunes store.
 */
internal object ThemeMusicRepository {
    private val log = Logger.withTag("ThemeMusic")
    private val json = Json { ignoreUnknownKeys = true }
    private val year = Regex("""\b(19|20)\d{2}\b""")

    /** Finished lookups by title; null records that a title has no theme. */
    private val cache = linkedMapOf<String, String?>()
    private val cacheMutex = Mutex()

    /** The url of the title's theme, or null when it has none or it could not be looked up. */
    suspend fun find(meta: MetaDetails): String? {
        val mediaType = TmdbService.normalizeMediaType(meta.type)
        if (mediaType != "movie" && mediaType != "tv") return null
        return try {
            val tmdbId = TmdbService.ensureTmdbId(meta.id, meta.type, meta.imdbId)?.toIntOrNull() ?: return null
            val key = "$mediaType:$tmdbId"
            cacheMutex.withLock { if (key in cache) return cache[key] }
            val url = (if (mediaType == "tv") showTheme(meta, tmdbId) else null)
                ?: soundtrackPreview(meta, tmdbId, mediaType)
            cacheMutex.withLock {
                if (cache.size >= CACHE_ENTRIES) cache.remove(cache.keys.first())
                cache[key] = url
            }
            url
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // Not cached, so the title is tried again on the next visit.
            log.w { "Theme lookup failed for ${meta.id}: ${error.message}" }
            null
        }
    }

    private suspend fun showTheme(meta: MetaDetails, tmdbId: Int): String? {
        val tvdbId = meta.tvdbId?.toIntOrNull() ?: TmdbService.tvdbId(tmdbId) ?: return null
        val url = "$SHOW_THEMES_URL/$tvdbId.mp3"
        return try {
            val response = httpRequestRaw(method = "HEAD", url = url, headers = emptyMap(), body = "")
            url.takeIf { response.status in 200..299 }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w { "Show theme lookup failed: ${error.message}" }
            null
        }
    }

    private suspend fun soundtrackPreview(meta: MetaDetails, tmdbId: Int, mediaType: String): String? {
        // Albums are listed under the English title, which the page may not be showing.
        val title = TmdbService.englishTitle(tmdbId, mediaType) ?: meta.name
        val term = "$title soundtrack".encodeURLParameter()
        val payload = httpGetText("$ITUNES_SEARCH_URL?term=$term&media=music&entity=song&country=US&limit=100")
        return pickThemeTrack(
            tracks = json.decodeFromString<ITunesSearchResponse>(payload).results,
            title = title,
            year = (meta.releaseInfo ?: meta.releaseDate)?.let { year.find(it)?.value?.toInt() },
            isMovie = mediaType == "movie",
        )?.previewUrl
    }
}

package com.nuvio.app.features.thememusic

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import io.ktor.http.encodeURLParameter
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val THEMERR_DB_URL = "https://themerr.lizardbyte.dev/ThemerrDB"
private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
private const val HTTP_NOT_FOUND = 404
private const val CACHE_ENTRIES = 200

/** Where a theme comes from, in the order they are tried. */
internal enum class ThemeMusicSource(val lookupTimeoutMs: Long) {
    /** The full theme picked by the ThemerrDB community, played from YouTube. */
    THEMERR(lookupTimeoutMs = 10_000L),

    /** The theme of the film's series, for when the film has none of its own or it cannot be played. */
    THEMERR_COLLECTION(lookupTimeoutMs = 10_000L),

    /** A short preview clip of the soundtrack's main theme from the iTunes store. */
    ITUNES(lookupTimeoutMs = 6_000L),
}

internal data class ThemeMusic(val url: String, val source: ThemeMusicSource)

@Serializable
internal data class ThemerrEntry(
    @SerialName("youtube_theme_url") val youtubeThemeUrl: String? = null,
)

/** Finds the theme music of a movie or show. */
internal object ThemeMusicRepository {
    /** How long the answer of one source holds; [url] is null when it has no theme. */
    private class Lookup(val url: String?, validFor: Duration) {
        private val expiry = TimeSource.Monotonic.markNow() + validFor
        val expired: Boolean get() = expiry.hasPassedNow()
    }

    private val log = Logger.withTag("ThemeMusic")
    private val json = Json { ignoreUnknownKeys = true }
    private val year = Regex("""\b(19|20)\d{2}\b""")

    private val settled = 24.hours
    /** YouTube's audio links stop working after about six hours. */
    private val streamLifetime = 3.hours
    /** Whatever kept a theme from playing may pass, so it is tried again after a while. */
    private val failurePause = 10.minutes

    private val cache = linkedMapOf<String, Lookup>()
    private val cacheMutex = Mutex()

    /** The title's theme from the first source not in [failed] that has one, or null when none does. */
    suspend fun find(meta: MetaDetails, failed: Set<ThemeMusicSource>): ThemeMusic? {
        val mediaType = TmdbService.normalizeMediaType(meta.type)
        if (mediaType != "movie" && mediaType != "tv") return null
        val tmdbId = try {
            TmdbService.ensureTmdbId(meta.id, meta.type, meta.imdbId)?.toIntOrNull()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w { "Theme lookup failed for ${meta.id}: ${error.message}" }
            null
        } ?: return null

        for (source in ThemeMusicSource.entries) {
            val key = "$mediaType:$tmdbId:$source"
            if (source in failed) {
                remember(key, Lookup(null, failurePause))
                continue
            }
            val lookup = cached(key) ?: lookUp(source, meta, tmdbId, mediaType)?.also { remember(key, it) }
            lookup?.url?.let { return ThemeMusic(it, source) }
        }
        return null
    }

    private suspend fun cached(key: String): Lookup? = cacheMutex.withLock {
        cache[key]?.takeUnless { it.expired }
    }

    private suspend fun remember(key: String, lookup: Lookup) = cacheMutex.withLock {
        cache.remove(key)
        if (cache.size >= CACHE_ENTRIES) cache.remove(cache.keys.first())
        cache[key] = lookup
    }

    /** Null when the source could not be asked, so the title is tried again on the next visit. */
    private suspend fun lookUp(
        source: ThemeMusicSource,
        meta: MetaDetails,
        tmdbId: Int,
        mediaType: String,
    ): Lookup? = try {
        withTimeoutOrNull(source.lookupTimeoutMs.milliseconds) {
            when (source) {
                ThemeMusicSource.THEMERR ->
                    fullTheme { themerrVideo(if (mediaType == "tv") "tv_shows" else "movies", tmdbId) }
                ThemeMusicSource.THEMERR_COLLECTION ->
                    fullTheme { if (mediaType == "movie") collectionVideo(tmdbId) else null }
                ThemeMusicSource.ITUNES -> Lookup(soundtrackPreview(meta, tmdbId, mediaType), settled)
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        log.w { "$source theme lookup failed for ${meta.id}: ${error.message}" }
        null
    }

    private suspend fun fullTheme(findVideo: suspend () -> String?): Lookup {
        val youtubeUrl = findVideo() ?: return Lookup(null, settled)
        val audioUrl = TrailerPlaybackResolver.resolveAudioFromYouTubeUrl(youtubeUrl)
        return Lookup(audioUrl, if (audioUrl == null) failurePause else streamLifetime)
    }

    private suspend fun collectionVideo(tmdbId: Int): String? =
        TmdbService.movieCollectionId(tmdbId)?.let { themerrVideo("movie_collections", it) }

    /** The YouTube link of a ThemerrDB entry, or null when the title is not listed. */
    private suspend fun themerrVideo(category: String, tmdbId: Int): String? {
        val response = httpRequestRaw(
            method = "GET",
            url = "$THEMERR_DB_URL/$category/themoviedb/$tmdbId.json",
            headers = mapOf("Accept" to "application/json"),
            body = "",
        )
        if (response.status == HTTP_NOT_FOUND) return null
        if (response.status !in 200..299) error("ThemerrDB returned ${response.status}")
        return json.decodeFromString<ThemerrEntry>(response.body).youtubeThemeUrl?.takeIf { it.isNotBlank() }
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

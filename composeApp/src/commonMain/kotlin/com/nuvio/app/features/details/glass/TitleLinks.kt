package com.nuvio.app.features.details.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaExternalRating
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_AUDIENCE
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_IMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_LETTERBOXD
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_MAL
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_METACRITIC
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TMDB
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TOMATOES
import com.nuvio.app.features.mdblist.MdbListMetadataService.PROVIDER_TRAKT
import com.nuvio.app.features.tmdb.TmdbService
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** What is needed to find a title on another site. */
internal data class TitleIdentity(
    val name: String,
    val isSeries: Boolean,
    val imdbId: String?,
    val tmdbId: String? = null,
)

private val imdbIdRegex = Regex("tt\\d+")

internal fun MetaDetails.knownImdbId(): String? =
    imdbIdRegex.find(id)?.value ?: imdbId?.let { imdbIdRegex.find(it)?.value }

internal fun MetaDetails.isSeriesLike(): Boolean = when (type.trim().lowercase()) {
    "movie" -> false
    "series", "tv", "show", "tvshow" -> true
    else -> videos.any { it.season != null || it.episode != null }
}

/** IMDb's parents guide for a title: what is behind its age rating. */
internal fun imdbParentsGuideUrl(title: TitleIdentity): String =
    title.imdbId?.let { "https://www.imdb.com/title/$it/parentalguide/" }
        ?: "https://www.imdb.com/find/?q=${title.name.encodeURLParameter()}"

/**
 * The page of [title] at the site a rating is from. The rating's own [link] is used where the
 * ratings service gave one, then the title's ids, then a search for its name.
 */
internal fun ratingPageUrl(source: String, link: String?, title: TitleIdentity): String? {
    val query = title.name.encodeURLParameter()
    val imdb = title.imdbId
    return when (source) {
        PROVIDER_IMDB -> imdb?.let { "https://www.imdb.com/title/$it/" }
            ?: "https://www.imdb.com/find/?q=$query"

        PROVIDER_TMDB -> {
            val kind = if (title.isSeries) "tv" else "movie"
            title.tmdbId?.let { "https://www.themoviedb.org/$kind/$it" }
                ?: "https://www.themoviedb.org/search/$kind?query=$query"
        }

        PROVIDER_TRAKT ->
            providerPage(link, "trakt.tv", if (title.isSeries) "shows" else "movies", numericIsSlug = false)
                ?: imdb?.let { "https://trakt.tv/search/imdb/$it" }
                ?: "https://trakt.tv/search?query=$query"

        PROVIDER_LETTERBOXD ->
            providerPage(link, "letterboxd.com", "film", numericIsSlug = false)
                ?: imdb?.let { "https://letterboxd.com/imdb/$it/" }
                ?: "https://letterboxd.com/search/$query/"

        PROVIDER_TOMATOES, PROVIDER_AUDIENCE ->
            providerPage(link, "www.rottentomatoes.com", if (title.isSeries) "tv" else "m")
                ?: "https://www.rottentomatoes.com/search?search=$query"

        PROVIDER_METACRITIC ->
            providerPage(link, "www.metacritic.com", if (title.isSeries) "tv" else "movie")
                ?: "https://www.metacritic.com/search/$query/"

        PROVIDER_MAL ->
            providerPage(link, "myanimelist.net", "anime")
                ?: "https://myanimelist.net/anime.php?q=$query"

        else -> null
    }
}

/**
 * [link] as a page at [host]: a full address (kept only if it does lead there), a path, or a slug
 * under [section]. Null when it is none of these, such as an id the site has no page address for.
 */
private fun providerPage(
    link: String?,
    host: String,
    section: String,
    numericIsSlug: Boolean = true,
): String? {
    val value = link?.trim()?.takeIf(String::isNotEmpty) ?: return null
    if (value.any { it.isWhitespace() }) return null
    if ("://" in value) {
        val linkHost = value.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        val site = host.removePrefix("www.")
        val leadsThere = linkHost == site || linkHost.endsWith(".$site")
        return ("https://" + value.substringAfter("://")).takeIf { leadsThere }
    }
    val path = value.trim('/')
    if (path.isEmpty()) return null
    return when {
        '/' in path -> "https://$host/$path"
        path.all(Char::isDigit) && !numericIsSlug -> null
        else -> "https://$host/$section/$path"
    }
}

/** Opens the pages other sites have for the title on show. */
@Stable
internal class DetailTitleLinks(
    private val meta: MetaDetails,
    private val scope: CoroutineScope,
    private val uriHandler: UriHandler,
) {
    private var opening: Job? = null

    fun openRating(rating: MetaExternalRating) = open(needsTmdbId = rating.source == PROVIDER_TMDB) { title ->
        ratingPageUrl(rating.source, rating.link, title)
    }

    fun openParentsGuide() = open(needsTmdbId = false, ::imdbParentsGuideUrl)

    private fun open(needsTmdbId: Boolean, urlFor: (TitleIdentity) -> String?) {
        // An id may have to be looked up first; a second tap meanwhile must not open a second page.
        if (opening?.isActive == true) return
        opening = scope.launch {
            val knownImdb = meta.knownImdbId()
            val tmdbId = if (needsTmdbId || knownImdb == null) {
                runCatching { TmdbService.ensureTmdbId(meta.id, meta.type, meta.imdbId) }.getOrNull()
            } else {
                null
            }
            val imdbId = knownImdb ?: tmdbId?.toIntOrNull()?.let { id ->
                runCatching { TmdbService.tmdbToImdb(id, meta.type) }.getOrNull()
            }
            val title = TitleIdentity(
                name = meta.name,
                isSeries = meta.isSeriesLike(),
                imdbId = imdbId,
                tmdbId = tmdbId,
            )
            // The lookups may have been cut short by leaving the page.
            ensureActive()
            urlFor(title)?.let { url -> runCatching { uriHandler.openUri(url) } }
        }
    }
}

@Composable
internal fun rememberDetailTitleLinks(meta: MetaDetails): DetailTitleLinks {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    return remember(meta, scope, uriHandler) { DetailTitleLinks(meta, scope, uriHandler) }
}

/** Null where a title is only previewed: its ratings and age rating can't be opened there. */
internal val LocalDetailTitleLinks = staticCompositionLocalOf<DetailTitleLinks?> { null }

package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.streams.StreamItem

data class MetaDetails(
    val id: String,
    val type: String,
    val name: String,
    val imdbId: String? = null,
    val tvdbId: String? = null,
    val poster: String? = null,
    val background: String? = null,
    /** Wide artwork made for cards: an addon's `landscapePoster`, or a media server's Thumb image. */
    val landscapePoster: String? = null,
    val logo: String? = null,
    val description: String? = null,
    /** A short catchphrase shown under the title, e.g. "Meet your doom." */
    val tagline: String? = null,
    val releaseInfo: String? = null,
    /** The full release (movie) or first-air (series) date, ISO formatted when known. */
    val releaseDate: String? = null,
    val lastAirDate: String? = null,
    val status: String? = null,
    val imdbRating: String? = null,
    val ageRating: String? = null,
    val runtime: String? = null,
    val externalRatings: List<MetaExternalRating> = emptyList(),
    val genres: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val cast: List<MetaPerson> = emptyList(),
    /** Directors, creators and writers, shown in their own row apart from the cast. */
    val crew: List<MetaPerson> = emptyList(),
    val productionCompanies: List<MetaCompany> = emptyList(),
    val networks: List<MetaCompany> = emptyList(),
    val country: String? = null,
    val awards: String? = null,
    val language: String? = null,
    val budget: Long? = null,
    val revenue: Long? = null,
    val website: String? = null,
    val hasScheduledVideos: Boolean = false,
    /** The next episode to air, from a metadata provider, used when [videos] has no future episode. */
    val nextEpisodeToAir: MetaNextEpisode? = null,
    val defaultVideoId: String? = null,
    val moreLikeThis: List<MetaPreview> = emptyList(),
    val moreLikeThisSource: MoreLikeThisSource? = null,
    val moreLikeThisHasMore: Boolean = false,
    val collectionName: String? = null,
    val collectionItems: List<MetaPreview> = emptyList(),
    val trailers: List<MetaTrailer> = emptyList(),
    val links: List<MetaLink> = emptyList(),
    val seasonPosters: Map<Int, String> = emptyMap(),
    val videos: List<MetaVideo> = emptyList(),
)

enum class MoreLikeThisSource {
    TMDB,
    TRAKT,
    SIMKL,
}

data class MoreLikeThisPage(
    val items: List<MetaPreview> = emptyList(),
    val hasMore: Boolean = false,
)

data class MetaExternalRating(
    val source: String,
    val value: Double,
    val isCertified: Boolean = false,
    /** What the ratings service gives for the title's page at [source]: a link, a path or a bare slug. */
    val link: String? = null,
)

data class MetaTrailer(
    val id: String,
    val key: String,
    val name: String,
    val site: String,
    val size: Int? = null,
    val type: String = "Trailer",
    val official: Boolean = false,
    val publishedAt: String? = null,
    val seasonNumber: Int? = null,
    val displayName: String? = null,
    val iso6391: String? = null,
    /** A direct http(s) video URL from an addon trailer stream; set only when there's no YouTube id. */
    val url: String? = null,
    val thumbnail: String? = null,
) {
    /** The direct URL to play, or null for a YouTube trailer. */
    val directUrl: String?
        get() = url?.trim()?.takeIf(String::isNotBlank)

    val isDirect: Boolean
        get() = directUrl != null
}

internal const val DIRECT_TRAILER_SITE = "Direct"

data class MetaNextEpisode(
    val season: Int,
    val episode: Int,
    val airDate: String,
    val title: String? = null,
)

data class MetaPerson(
    val name: String,
    val role: String? = null,
    val photo: String? = null,
    val tmdbId: Int? = null,
)

data class MetaCompany(
    val name: String,
    val logo: String? = null,
    val tmdbId: Int? = null,
)

data class MetaLink(
    val name: String,
    val category: String,
    val url: String,
)

data class MetaVideo(
    val id: String,
    val title: String,
    val released: String? = null,
    val available: Boolean = true,
    val thumbnail: String? = null,
    val seasonPoster: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val overview: String? = null,
    val runtime: Int? = null,
    val tmdbRating: Double? = null,
    val imdbRating: Double? = null,
    val rating: Double? = null,
    val streams: List<StreamItem> = emptyList(),
    /**
     * The episode on IMDb, when the addon numbers it its own way (anime catalogs restart each
     * season or count on past a thousand): its IMDb id, season and episode.
     */
    val imdbId: String? = null,
    val imdbSeason: Int? = null,
    val imdbEpisode: Int? = null,
    /** The addon's own [thumbnail], once TMDB enrichment may have put another in its place. */
    val addonThumbnail: String? = null,
)

data class MetaDetailsUiState(
    val isLoading: Boolean = false,
    val meta: MetaDetails? = null,
    val errorMessage: String? = null,
)

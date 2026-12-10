package com.nuvio.app.features.aiometadata

import kotlinx.serialization.Serializable

/**
 * Settings of the built-in AIOMetadata engine: an in-app take on the AIOMetadata Stremio addon
 * (github.com/cedya77/aiometadata) that runs on the device, so nothing has to be self-hosted.
 */
@Serializable
data class AioMetadataSettings(
    val enabled: Boolean = false,
    /** Where the built-in addon sits among the installed addons when the app looks up metadata. */
    val placement: AioPlacement = AioPlacement.PRIMARY,
    /** TMDB style language tag, e.g. "en-US" or "de-DE". */
    val language: String = "en-US",
    /** Blank uses the app's built-in TMDB key. */
    val tmdbApiKey: String = "",
    val tvdbApiKey: String = "",
    val fanartApiKey: String = "",
    val rpdbApiKey: String = "",
    val seriesProvider: AioSeriesProvider = AioSeriesProvider.TMDB,
    val animeMetadata: Boolean = true,
    val posterSource: AioArtSource = AioArtSource.TMDB,
    val backgroundSource: AioArtSource = AioArtSource.TMDB,
    val logoSource: AioArtSource = AioArtSource.TMDB,
    val searchEnabled: Boolean = true,
    /** Keys of [AioCatalogDefinition]s, `id:type`, that are switched on. */
    val enabledCatalogs: Set<String> = AioCatalogs.defaultEnabledKeys,
)

@Serializable
enum class AioPlacement { PRIMARY, FALLBACK }

@Serializable
enum class AioSeriesProvider { TMDB, TVDB, TVMAZE }

@Serializable
enum class AioArtSource { TMDB, FANART, TVDB, RPDB }

/** One catalog the built-in addon can offer. */
data class AioCatalogDefinition(
    val id: String,
    val type: String,
    val name: String,
    val defaultEnabled: Boolean,
) {
    val key: String get() = "$id:$type"
}

object AioCatalogs {
    const val SEARCH_TMDB = "aiom.search"
    const val SEARCH_ANIME = "aiom.search.anime"

    val all: List<AioCatalogDefinition> = listOf(
        AioCatalogDefinition("tmdb.top", "movie", "TMDB Popular", true),
        AioCatalogDefinition("tmdb.top", "series", "TMDB Popular", true),
        AioCatalogDefinition("tmdb.trending", "movie", "TMDB Trending", true),
        AioCatalogDefinition("tmdb.trending", "series", "TMDB Trending", true),
        AioCatalogDefinition("tmdb.top_rated", "movie", "TMDB Top Rated", true),
        AioCatalogDefinition("tmdb.top_rated", "series", "TMDB Top Rated", true),
        AioCatalogDefinition("tmdb.now_playing", "movie", "TMDB In Theaters", false),
        AioCatalogDefinition("tmdb.upcoming", "movie", "TMDB Upcoming", false),
        AioCatalogDefinition("tmdb.airing_today", "series", "TMDB Airing Today", true),
        AioCatalogDefinition("tmdb.on_the_air", "series", "TMDB On The Air", false),
        AioCatalogDefinition("tvmaze.schedule", "series", "TVmaze Daily Schedule", false),
        AioCatalogDefinition("mal.airing", "anime", "MAL Airing Now", true),
        AioCatalogDefinition("mal.upcoming", "anime", "MAL Upcoming Season", false),
        AioCatalogDefinition("mal.top_anime", "anime", "MAL Top Anime", true),
        AioCatalogDefinition("mal.most_popular", "anime", "MAL Most Popular", false),
        AioCatalogDefinition("mal.top_movies", "anime", "MAL Top Movies", false),
        AioCatalogDefinition("mal.most_favorites", "anime", "MAL Most Favorites", false),
    )

    val defaultEnabledKeys: Set<String> = all.filter { it.defaultEnabled }.mapTo(linkedSetOf()) { it.key }
}

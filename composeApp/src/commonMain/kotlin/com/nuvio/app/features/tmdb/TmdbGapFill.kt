package com.nuvio.app.features.tmdb

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.MoreLikeThisPage
import com.nuvio.app.features.details.MoreLikeThisSource
import com.nuvio.app.features.home.MetaPreview
import kotlinx.datetime.LocalDate
import kotlin.math.abs

/**
 * What a meta that is otherwise kept as its provider wrote it leaves out and TMDB can add, among
 * what the enrichment toggles allow. Nothing is asked of TMDB for what the meta already has.
 */
internal data class TmdbGaps(
    /** Description, genres, status, runtime, country, language, budget, revenue or main artwork. */
    val details: Boolean = false,
    val logo: Boolean = false,
    val credits: Boolean = false,
    val trailers: Boolean = false,
    val moreLikeThis: Boolean = false,
    val collection: Boolean = false,
    /** The seasons with episodes that miss something. */
    val seasons: List<Int> = emptyList(),
) {
    val isEmpty: Boolean
        get() = this == TmdbGaps()
}

/** Choices of the meta's provider that a missing value may come from, so it is not filled in. */
internal data class TmdbGapOptions(
    /** The most cast members to add; 0 leaves the cast out. */
    val castLimit: Int = Int.MAX_VALUE,
    /** False while episode stills are hidden as spoilers. */
    val episodeThumbnails: Boolean = true,
    /** The language to take TMDB's trailers over the meta's own in; null only fills in missing ones. */
    val preferredTrailerLanguage: String? = null,
) {
    val preferTrailers: Boolean
        get() = preferredTrailerLanguage != null
}

internal fun MetaDetails.tmdbGaps(settings: TmdbSettings, options: TmdbGapOptions = TmdbGapOptions()): TmdbGaps {
    val isMovie = !isTmdbSeries()
    val basicInfo = settings.useBasicInfo && (description.isNullOrBlank() || genres.isEmpty())
    val facts = settings.useDetails && (
        status.isNullOrBlank() || runtime.isNullOrBlank() || country.isNullOrBlank() || language.isNullOrBlank() ||
            isMovie && (budget == null || revenue == null)
        )
    val artwork = settings.useArtwork && (poster.isNullOrBlank() || background.isNullOrBlank())
    return TmdbGaps(
        details = basicInfo || facts || artwork,
        logo = settings.useArtwork && logo.isNullOrBlank(),
        credits = settings.useCredits && (cast.isEmpty() && options.castLimit > 0 || crew.isEmpty()),
        trailers = settings.useTrailers && (options.preferTrailers || trailers.isEmpty()),
        moreLikeThis = settings.useMoreLikeThis && moreLikeThis.isEmpty(),
        collection = settings.useCollections && isMovie && collectionItems.isEmpty(),
        seasons = if (isMovie) {
            emptyList()
        } else {
            videos.filter { it.episode != null && it.hasTmdbGap(settings, options) }.mapNotNull(MetaVideo::season).distinct()
        },
    )
}

private fun MetaVideo.hasTmdbGap(settings: TmdbSettings, options: TmdbGapOptions): Boolean {
    // Episodes that have not aired rarely have more to show yet.
    if (!available) return false
    val info = settings.useEpisodes && (
        overview.isNullOrBlank() || runtime == null || hasPlaceholderTitle() ||
            options.episodeThumbnails && thumbnail.isNullOrBlank()
        )
    return info || settings.useEpisodeRatings && tmdbRating == null
}

private val placeholderTitle = Regex("episode\\s*\\d+", RegexOption.IGNORE_CASE)

private fun MetaVideo.hasPlaceholderTitle(): Boolean = title.isBlank() || placeholderTitle.matches(title.trim())

/** TMDB's answers for a meta's [TmdbGaps]; what was not asked for or did not come in time is empty. */
internal data class TmdbGapFill(
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val status: String? = null,
    val runtime: String? = null,
    val country: String? = null,
    val language: String? = null,
    val budget: Long? = null,
    val revenue: Long? = null,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val cast: List<MetaPerson> = emptyList(),
    val crew: List<MetaPerson> = emptyList(),
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val trailers: List<MetaTrailer> = emptyList(),
    val moreLikeThis: MoreLikeThisPage = MoreLikeThisPage(),
    val collectionName: String? = null,
    val collectionItems: List<MetaPreview> = emptyList(),
    val episodes: Map<Pair<Int, Int>, TmdbEpisodeEnrichment> = emptyMap(),
) {
    /** Adds these to [meta] where it has nothing; everything it has stays as it is. */
    fun applyTo(
        meta: MetaDetails,
        settings: TmdbSettings,
        options: TmdbGapOptions = TmdbGapOptions(),
    ): MetaDetails {
        var updated = meta
        if (settings.useBasicInfo) {
            updated = updated.copy(
                description = updated.description.orIfBlank(description),
                genres = updated.genres.ifEmpty { genres },
            )
        }
        if (settings.useDetails) {
            updated = updated.copy(
                status = updated.status.orIfBlank(status),
                runtime = updated.runtime.orIfBlank(runtime),
                country = updated.country.orIfBlank(country),
                language = updated.language.orIfBlank(language),
                budget = updated.budget ?: budget,
                revenue = updated.revenue ?: revenue,
            )
        }
        if (settings.useArtwork) {
            updated = updated.copy(
                poster = updated.poster.orIfBlank(poster),
                background = updated.background.orIfBlank(background),
                logo = updated.logo.orIfBlank(logo),
            )
        }
        if (settings.useCredits) {
            // Names and people are filled together, so the crew row and the names always agree.
            val fillCrew = updated.crew.isEmpty()
            updated = updated.copy(
                cast = updated.cast.ifEmpty { cast.take(options.castLimit) },
                crew = updated.crew.ifEmpty { crew },
                director = if (fillCrew) updated.director.ifEmpty { directors } else updated.director,
                writer = if (fillCrew) updated.writer.ifEmpty { writers } else updated.writer,
            )
        }
        if (settings.useTrailers && (options.preferTrailers || updated.trailers.isEmpty())) {
            updated = updated.withTmdbTrailers(trailers)
        }
        if (settings.useMoreLikeThis && updated.moreLikeThis.isEmpty() && moreLikeThis.items.isNotEmpty()) {
            updated = updated.copy(
                moreLikeThis = moreLikeThis.items,
                moreLikeThisSource = MoreLikeThisSource.TMDB,
                moreLikeThisHasMore = moreLikeThis.hasMore,
            )
        }
        if (settings.useCollections && updated.collectionItems.isEmpty() &&
            collectionName != null && collectionItems.isNotEmpty()
        ) {
            updated = updated.copy(collectionName = collectionName, collectionItems = collectionItems)
        }
        if (episodes.isNotEmpty()) {
            updated = updated.copy(videos = updated.videos.map { fillEpisode(it, settings, options) })
        }
        return updated
    }

    private fun fillEpisode(video: MetaVideo, settings: TmdbSettings, options: TmdbGapOptions): MetaVideo {
        if (!video.hasTmdbGap(settings, options)) return video
        val season = video.season ?: return video
        val episode = video.episode ?: return video
        val match = episodes[season to episode] ?: return video
        // TVDB, TVmaze and anime providers can number a show their own way: the same number is
        // only the same episode when it aired at the same time.
        if (!airedTogether(video.released, match.airDate)) return video
        var filled = video
        if (settings.useEpisodes) {
            filled = filled.copy(
                title = if (video.hasPlaceholderTitle()) match.title ?: video.title else video.title,
                overview = video.overview.orIfBlank(match.overview),
                thumbnail = if (options.episodeThumbnails) video.thumbnail.orIfBlank(match.thumbnail) else video.thumbnail,
                runtime = video.runtime ?: match.runtimeMinutes,
            )
        }
        if (settings.useEpisodeRatings) {
            filled = filled.copy(tmdbRating = video.tmdbRating ?: match.voteAverage?.takeIf { it > 0.0 })
        }
        return filled
    }
}

/**
 * This meta with TMDB's [tmdbTrailers] in place of its own, when there are any. TMDB only lists
 * YouTube videos, so direct-URL trailers, which every build can play in the app, are kept.
 */
internal fun MetaDetails.withTmdbTrailers(tmdbTrailers: List<MetaTrailer>): MetaDetails {
    if (tmdbTrailers.isEmpty()) return this
    val tmdbKeys = tmdbTrailers.mapTo(mutableSetOf()) { it.key }
    return copy(trailers = tmdbTrailers + trailers.filter { it.isDirect && it.key !in tmdbKeys })
}

/** Whether both dates are known and at most a day apart, as time zones can shift them. */
private fun airedTogether(first: String?, second: String?): Boolean {
    val firstDay = first.toEpochDay() ?: return false
    val secondDay = second.toEpochDay() ?: return false
    return abs(firstDay - secondDay) <= 1L
}

private fun String?.toEpochDay(): Long? {
    val date = this?.trim()?.take(10)?.takeIf { it.length == 10 } ?: return null
    return runCatching { LocalDate.parse(date).toEpochDays().toLong() }.getOrNull()
}

private fun String?.orIfBlank(other: String?): String? = this?.takeIf(String::isNotBlank) ?: other ?: this

private fun MetaDetails.isTmdbSeries(): Boolean = TmdbService.normalizeMediaType(type) == "tv"

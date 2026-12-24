package com.nuvio.app.features.aiometadata

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.core.poster.AddonArtwork
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaCompany
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaNextEpisode
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tmdb.TmdbGapOptions
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.tmdb.TmdbSettings
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.tmdb.tmdbGaps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * How the rest of the app defers to the built-in AIOMetadata engine. While it is on with
 * "use everywhere", every metadata lookup asks it first, its results are taken as they are, and
 * its artwork replaces the posters other catalogs carry.
 */
object AioMetadataIntegration {
    /** Whether AIOMetadata is the app-wide metadata and artwork source right now. */
    fun isActive(): Boolean {
        val settings = AioMetadataRepository.snapshot()
        return settings.enabled && settings.useEverywhere
    }

    /** Whether the built-in addon is placed before the installed ones. */
    fun isPrimary(settings: AioMetadataSettings = AioMetadataRepository.settings.value): Boolean =
        settings.useEverywhere || settings.placement == AioPlacement.PRIMARY

    fun isBuiltIn(manifest: AddonManifest?): Boolean =
        manifest != null && AioMetadataAddon.isBuiltInUrl(manifest.transportUrl)

    fun isBuiltInUrl(url: String?): Boolean = url != null && AioMetadataAddon.isBuiltInUrl(url)

    /** The time a lookup may take: the engine fetches several services per title, so it gets longer. */
    fun metaTimeoutMs(manifest: AddonManifest, default: Long): Long =
        if (isBuiltIn(manifest)) maxOf(default, BUILT_IN_META_TIMEOUT_MS) else default

    private val artworkCache = LinkedHashMap<String, AddonArtwork>()
    private val artworkLock = Mutex()

    /**
     * The artwork AIOMetadata picks for a title, without building its episode list. Returns null
     * when the engine has nothing for it.
     */
    suspend fun artwork(type: String, id: String): AddonArtwork? {
        val settings = AioMetadataRepository.snapshot()
        if (!settings.enabled) return null
        val key = "${AioMetadataAddon.manifestUrl(settings)}|$type|$id"
        artworkLock.withLock { artworkCache[key] }?.let { return it }
        val meta = try {
            AioMetaEngine.meta(settings, type, id, includeVideos = false)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn("AIOMetadata", "artwork $type/$id failed: ${InAppLogger.throwableSummary(error)}")
            null
        } ?: return null
        val artwork = meta.toArtwork()
        if (!artwork.isEmpty) {
            artworkLock.withLock {
                artworkCache[key] = artwork
                while (artworkCache.size > ARTWORK_CACHE_SIZE) artworkCache.remove(artworkCache.keys.first())
            }
        }
        return artwork
    }

    /**
     * Fills what the details screen needs and the provider AIOMetadata picked may leave out: a
     * poster for each season and the TMDB id of each cast member, which opens their page. What the
     * meta already has is kept; the rest comes from TMDB, asked with AIOMetadata's own key.
     */
    suspend fun fillDetailGaps(meta: MetaDetails, fallbackId: String): MetaDetails {
        val settings = AioMetadataRepository.snapshot()
        if (!settings.enabled) return meta
        val isMovie = meta.type.equals("movie", ignoreCase = true)
        val seasons = if (isMovie) emptyList() else meta.videos.mapNotNull(MetaVideo::season).distinct()
        val postered = meta.videos.filter { !it.seasonPoster.isNullOrBlank() }.mapNotNull(MetaVideo::season).toSet() +
            meta.seasonPosters.filterValues(String::isNotBlank).keys
        val needsPosters = seasons.size > 1 && seasons.any { it !in postered }
        val needsCastIds = meta.cast.any { it.tmdbId == null }
        val needsCrewDetails = meta.crew.any { it.tmdbId == null || it.photo.isNullOrBlank() }
        val needsTagline = meta.tagline.isNullOrBlank()
        val needsReleaseDate = meta.releaseDate.isNullOrBlank()
        val needsNextEpisode = !isMovie && meta.nextEpisodeToAir == null
        // TVDB and some anime metas carry no age rating; TMDB's fills it for the details screen.
        val needsAgeRating = meta.ageRating.isNullOrBlank()
        // AIOMetadata's meta carries no networks or production companies, so the details screen's
        // Networks / Production row comes from TMDB here, as the TMDB enrichment toggles ask.
        TmdbSettingsRepository.ensureLoaded()
        val tmdbSettings = TmdbSettingsRepository.snapshot()
        val needsNetworks = !isMovie && tmdbSettings.useNetworks && meta.networks.isEmpty()
        val needsProductions = tmdbSettings.useProductions && meta.productionCompanies.isEmpty()
        if (!needsPosters && !needsCastIds && !needsCrewDetails && !needsTagline && !needsReleaseDate &&
            !needsNextEpisode && !needsAgeRating && !needsNetworks && !needsProductions
        ) {
            return meta
        }
        return try {
            val tmdbId = tmdbIdOf(settings, meta, fallbackId) ?: return meta
            val details = AioHttp.tmdb(
                settings,
                if (isMovie) "/movie/$tmdbId" else "/tv/$tmdbId",
                mapOf(
                    "append_to_response" to when {
                        !needsAgeRating -> "credits"
                        isMovie -> "credits,release_dates"
                        else -> "credits,content_ratings"
                    },
                ),
            )
            var updated = meta
            if (needsPosters) {
                val posters = details.objects("seasons").mapNotNull { season ->
                    val number = season.int("season_number") ?: return@mapNotNull null
                    season.str("poster_path")?.let { number to tmdbImage(it, "w500") }
                }.toMap()
                updated = updated.copy(seasonPosters = posters + meta.seasonPosters.filterValues(String::isNotBlank))
            }
            if (needsAgeRating) {
                AioMetaEngine.tmdbCertification(settings, details, isMovie)
                    ?.let { updated = updated.copy(ageRating = it) }
            }
            if (needsTagline) {
                details.str("tagline")?.trim()?.takeIf(String::isNotBlank)?.let { updated = updated.copy(tagline = it) }
            }
            if (needsReleaseDate) {
                (details.str("release_date") ?: details.str("first_air_date"))
                    ?.trim()?.takeIf(String::isNotBlank)
                    ?.let { updated = updated.copy(releaseDate = it) }
            }
            if (needsNextEpisode) {
                details.obj("next_episode_to_air")?.let { next ->
                    val season = next.int("season_number")
                    val episode = next.int("episode_number")
                    val airDate = next.str("air_date")?.trim()?.takeIf(String::isNotBlank)
                    if (season != null && episode != null && airDate != null) {
                        updated = updated.copy(
                            nextEpisodeToAir = MetaNextEpisode(
                                season = season,
                                episode = episode,
                                airDate = airDate,
                                title = next.str("name")?.trim()?.takeIf(String::isNotBlank),
                            ),
                        )
                    }
                }
            }
            if (needsNetworks) {
                details.companies("networks").takeIf { it.isNotEmpty() }
                    ?.let { updated = updated.copy(networks = it) }
            }
            if (needsProductions) {
                details.companies("production_companies").takeIf { it.isNotEmpty() }
                    ?.let { updated = updated.copy(productionCompanies = it) }
            }
            if (needsCrewDetails) {
                val crewByName = details.obj("credits")?.objects("crew").orEmpty()
                    .plus(details.objects("created_by"))
                    .mapNotNull { person ->
                        val name = person.str("name")?.trim()?.lowercase() ?: return@mapNotNull null
                        name to person
                    }
                    .reversed()
                    .toMap()
                updated = updated.copy(
                    crew = updated.crew.map { person ->
                        val match = crewByName[person.name.trim().lowercase()] ?: return@map person
                        person.copy(
                            tmdbId = person.tmdbId ?: match.int("id")?.takeIf { it > 0 },
                            photo = person.photo?.takeIf(String::isNotBlank)
                                ?: match.str("profile_path")?.let { tmdbImage(it, "w500") },
                        )
                    },
                )
            }
            if (needsCastIds) {
                val credits = details.obj("credits")
                val people = (credits?.objects("cast").orEmpty() + credits?.objects("crew").orEmpty())
                val idsByName = people.mapNotNull { person ->
                    val id = person.int("id")?.takeIf { it > 0 } ?: return@mapNotNull null
                    listOfNotNull(person.str("name"), person.str("original_name")).map { it.trim().lowercase() to id }
                }.flatten().reversed().toMap()
                updated = updated.copy(
                    cast = updated.cast.map { person ->
                        if (person.tmdbId != null) person
                        else idsByName[person.name.trim().lowercase()]?.let { person.copy(tmdbId = it) } ?: person
                    },
                )
            }
            updated
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn("AIOMetadata", "detail gaps for ${meta.id} failed: ${InAppLogger.throwableSummary(error)}")
            meta
        }
    }

    /**
     * The TMDB enrichment settings to go by. While AIOMetadata is used everywhere TMDB only adds
     * what AIOMetadata has nothing for, so it counts as on whatever its own switch says, in
     * AIOMetadata's language; its toggles still leave parts out.
     */
    fun tmdbSettings(): TmdbSettings {
        val settings = TmdbSettingsRepository.snapshot()
        if (!isActive()) return settings
        return settings.copy(enabled = true, language = AioMetadataRepository.snapshot().language)
    }

    /**
     * What TMDB has for the parts of the page [meta] leaves empty, decided title by title: each of
     * AIOMetadata's providers leaves out something else, and none has collections or More Like
     * This. Trailers are the exception: with TMDB enrichment and its trailers switched on, TMDB's
     * replace AIOMetadata's, in the rows and as background trailers. Returns how to add it to the
     * meta, or null when there is nothing to add.
     */
    suspend fun tmdbGapFill(meta: MetaDetails, fallbackId: String): ((MetaDetails) -> MetaDetails)? {
        val aioSettings = AioMetadataRepository.snapshot()
        val settings = tmdbSettings()
        val options = TmdbGapOptions(
            castLimit = aioSettings.castCount,
            episodeThumbnails = !aioSettings.blurThumbs,
            // The user's own switch, which tmdbSettings() leaves out.
            preferredTrailerLanguage = TmdbSettingsRepository.snapshot()
                .takeIf { it.enabled && it.useTrailers }
                ?.language,
        )
        val gaps = meta.tmdbGaps(settings, options)
        if (gaps.isEmpty) return null
        val tmdbId = tmdbIdOf(aioSettings, meta, fallbackId) ?: return null
        val fill = TmdbMetadataService.fetchGaps(
            tmdbId = tmdbId,
            type = meta.type,
            gaps = gaps,
            settings = settings,
            trailerLanguage = options.preferredTrailerLanguage ?: settings.language,
        )
        return { fill.applyTo(it, settings, options) }
    }

    private suspend fun tmdbIdOf(settings: AioMetadataSettings, meta: MetaDetails, fallbackId: String): Int? {
        val isMovie = meta.type.equals("movie", ignoreCase = true)
        return listOfNotNull(meta.id, meta.imdbId, fallbackId).distinct().firstNotNullOfOrNull { id ->
            try {
                AioMetaEngine.tmdbIdFor(settings, isMovie, id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun JsonObject.companies(key: String): List<MetaCompany> =
        objects(key).mapNotNull { company ->
            val name = company.str("name")?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            MetaCompany(
                name = name,
                logo = company.str("logo_path")?.trim()?.takeIf(String::isNotBlank)?.let { tmdbImage(it, "w300") },
                tmdbId = company.int("id")?.takeIf { it > 0 },
            )
        }

    private fun JsonObject.toArtwork(): AddonArtwork {
        fun field(name: String): String? =
            (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
        return AddonArtwork(
            poster = field("poster"),
            landscapePoster = field("landscapePoster"),
            background = field("background"),
            logo = field("logo"),
        )
    }

    private const val BUILT_IN_META_TIMEOUT_MS = 30_000L
    private const val ARTWORK_CACHE_SIZE = 600
}

/** Whether AIOMetadata is on and used everywhere, following changes to its settings. */
@Composable
fun rememberAioMetadataEverywhere(): Boolean {
    val flow = remember {
        AioMetadataRepository.ensureLoaded()
        AioMetadataRepository.settings
    }
    val settings by flow.collectAsStateWithLifecycle()
    return settings.enabled && settings.useEverywhere
}

/**
 * Whether posters from this catalog should take AIOMetadata's artwork: everything but its own
 * catalogs, which carry its art already. Media server items are looked up by their IMDb/TMDB ids.
 */
fun CatalogTarget.takesAioArtwork(): Boolean = when (this) {
    is CatalogTarget.Addon -> !AioMetadataAddon.isBuiltInUrl(manifestUrl)
    else -> true
}

/** The id metadata addons look this title up by: IMDb first, then TMDB, then TVDB. */
fun com.nuvio.app.features.tracking.TrackingExternalIds.metadataLookupId(): String? =
    imdb?.takeIf { it.startsWith("tt") }
        ?: tmdb?.let { "tmdb:$it" }
        ?: tvdb?.takeIf { it.isNotBlank() }?.let { "tvdb:$it" }

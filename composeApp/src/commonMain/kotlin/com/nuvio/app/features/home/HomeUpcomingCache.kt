package com.nuvio.app.features.home

import coil3.PlatformContext
import com.nuvio.app.core.cache.ImageCache
import com.nuvio.app.features.aiometadata.AioMetadataEngine
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingEnrichmentCache
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Clears what is kept for Home's Upcoming row, and nothing of the other rows. */
internal object UpcomingRowCache {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var shownItems: List<ContinueWatchingItem> = emptyList()

    /** Remembers the cards on the row with the artwork they show. Call on the main thread. */
    fun onShown(items: List<ContinueWatchingItem>) {
        shownItems = items
    }

    /**
     * Deletes the row's releases and artwork, then looks its titles up again past the metadata cache,
     * so new episode thumbnails are picked up. Call on the main thread.
     */
    fun clear(context: PlatformContext) {
        scope.launch { clearNow(context) }
    }

    private suspend fun clearNow(context: PlatformContext) {
        val profileId = ProfileRepository.activeProfileId
        val cachedNextUp = ContinueWatchingEnrichmentCache.removeUpcoming(profileId)
        val libraryTitles = LibraryUpcomingRepository.titles.value.values.filter { it.releases.isNotEmpty() }

        // The built-in AIOMetadata addon keeps its providers' responses itself.
        AioMetadataEngine.clearCaches()
        MetaDetailsRepository.refetch(
            buildSet {
                shownItems.forEach { item -> add(item.parentMetaId) }
                cachedNextUp.forEach { item -> add(item.contentId) }
                libraryTitles.forEach { title -> add(title.contentId) }
            },
        )

        val imageUrls = buildSet<String?> {
            shownItems.forEach { item ->
                add(item.episodeThumbnail)
                add(item.imageUrl)
                add(item.poster)
                add(item.background)
                add(item.landscapePoster)
                add(item.logo)
                add(item.rawPosterUrl)
                add(item.rawBackgroundUrl)
            }
            cachedNextUp.forEach { item ->
                add(item.episodeThumbnail)
                add(item.poster)
                add(item.backdrop)
                add(item.landscapePoster)
                add(item.logo)
            }
            libraryTitles.forEach { title ->
                add(title.poster)
                add(title.background)
                add(title.landscapePoster)
                add(title.logo)
                title.releases.forEach { release -> add(release.thumbnail) }
            }
        }.filterNotNull().filter(String::isNotBlank)
        ImageCache.remove(imageUrls, context)
        if (ProfileRepository.activeProfileId == profileId) LibraryUpcomingRepository.clear(profileId)
    }
}

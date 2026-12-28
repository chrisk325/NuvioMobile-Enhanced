package com.nuvio.app.features.home

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.features.catalog.nextCatalogPaginationState
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.core.cache.MetadataCache
import com.nuvio.app.features.aiometadata.AioMetadataAddon
import com.nuvio.app.features.aiometadata.AioMetadataEngine
import com.nuvio.app.features.aiometadata.AioMetadataRepository
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.hours

object HomeRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeRequestKey: String? = null
    private var currentRequestKey: String? = null
    private var currentDefinitions: List<HomeCatalogDefinition> = emptyList()
    private var cachedSections: Map<String, HomeCatalogSection> = emptyMap()
    private var cachedCollectionHeroItems: List<MetaPreview> = emptyList()
    private var collectionHeroJob: Job? = null
    private var collectionHeroRequestKey: String? = null
    private var lastPublishedCatalogHeroEmpty: Boolean = true
    private var lastErrorMessage: String? = null
    private var lastPublishedEntries: List<Pair<String, HomeCatalogSection>> = emptyList()
    private var preloadedSnapshot: HomeSnapshot? = null
    private var snapshotGeneration = 0
    private var snapshotSaveJob: Job? = null
    private var lastRefreshAddonSignature: List<String>? = null
    private var collectionHeroResolving: Boolean = false

    /** Seeds the hero shuffle. Picked fresh on every app start, and again whenever titles are replaced. */
    private var heroSeed: Int = Random.nextInt()
    /** The catalog titles (by [stableKey]) the hero shows right now, kept so it does not reshuffle on every publish. */
    private var heroKeys: List<String> = emptyList()
    /** Titles the hero has already shown since its pool was last renewed, so new picks are different ones. */
    private val shownHeroKeys = mutableSetOf<String>()
    /** The titles of [heroKeys] the hero has settled on, as opposed to those still to come. */
    private var seenHeroKeys: Set<String> = emptySet()
    /** How many titles the hero has settled on since it last asked for new ones. */
    private var heroTitlesSinceRenewal = 0
    /** Titles fetched past a hero source row's first page, by row cache key, to renew the hero pool. */
    private var heroExtraItems: Map<String, List<MetaPreview>> = emptyMap()
    /** Where the next extra hero page of each row starts; absent when the row has no more pages. */
    private val heroExtraNextSkip = mutableMapOf<String, Int?>()
    private var heroAdvanceJob: Job? = null
    private val loadMoreMutex = Mutex()
    private val loadingMoreKeys = mutableSetOf<String>()

    private val _refreshingSectionKeys = MutableStateFlow<Set<String>>(emptySet())

    /** Keys ([HomeCatalogSection.key]) of the rows being refreshed one by one right now. */
    val refreshingSectionKeys: StateFlow<Set<String>> = _refreshingSectionKeys.asStateFlow()

    /** When each row (by cache key) was last fetched, for the built-in catalogs' own refresh interval. */
    private val sectionFetchedAt = mutableMapOf<String, TimeSource.Monotonic.ValueTimeMark>()
    private var builtInAutoRefreshJob: Job? = null

    fun preloadSnapshot() {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        preloadedSnapshot = HomeSnapshotStore.load(profileKey)
    }

    fun refresh(addons: List<ManagedAddon>, force: Boolean = false) {
        val activeAddons = addons.enabledAddons()
        lastRefreshAddonSignature = buildAddonCatalogRefreshSignature(addons)
        val requests = buildHomeCatalogDefinitions(activeAddons)
        currentDefinitions = requests
        val requestCacheKeys = requests.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
        cachedSections = cachedSections.filterKeys(requestCacheKeys::contains)
        val requestKey = requests.joinToString(separator = "|", transform = HomeCatalogDefinition::cacheKey)
        currentRequestKey = requestKey

        if (!force && activeRequestKey == requestKey && _uiState.value.isLoading) return
        activeRequestKey = requestKey
        snapshotGeneration++
        if (force) resetHeroRotation()

        if (requests.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            cachedSections = emptyMap()
            lastErrorMessage = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
            return
        }

        ensureBuiltInAutoRefresh()
        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        activeJob = scope.launch {
            val settingsSnapshot = HomeCatalogSettingsRepository.snapshot()
            val prioritizedRequests = prioritizeDefinitions(
                definitions = requests,
                snapshot = settingsSnapshot,
            )
            val loadedSections = linkedMapOf<String, HomeCatalogSection>().apply {
                putAll(cachedSections)
            }
            val heroSourceKeys = prioritizedRequests
                .filter { definition ->
                    settingsSnapshot.heroEnabled &&
                        settingsSnapshot.preferences[definition.key]?.heroSourceEnabled != false
                }
                .mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            val attemptedKeys = mutableSetOf<String>()
            var heroSourcesPublished = false
            var firstErrorMessage: String? = null
            var publishedOnce = false
            var lastPublishMark = TimeSource.Monotonic.markNow()
            val fetchPermits = Semaphore(HOME_CATALOG_MAX_CONCURRENT_FETCHES)
            val completions = Channel<Pair<HomeCatalogDefinition, Result<HomeCatalogSection>>>(Channel.UNLIMITED)

            prioritizedRequests.forEach { request ->
                launch {
                    val result = fetchPermits.withPermit {
                        runCatching {
                            withTimeoutOrNull(HOME_CATALOG_FETCH_TIMEOUT_MS) {
                                request.toSection(forceRefresh = force)
                            } ?: throw IllegalStateException("Catalog request timed out: ${request.defaultTitle}")
                        }
                    }
                    completions.trySend(request to result)
                }
            }

            repeat(prioritizedRequests.size) {
                val (request, result) = completions.receive()
                if (activeRequestKey != requestKey) return@launch

                result.getOrNull()?.let { section ->
                    loadedSections[request.cacheKey] = section
                    loadMoreMutex.withLock { sectionFetchedAt[request.cacheKey] = TimeSource.Monotonic.markNow() }
                }
                if (firstErrorMessage == null) {
                    firstErrorMessage = result.exceptionOrNull()?.message
                }
                attemptedKeys += request.cacheKey
                val heroSourcesResolved = attemptedKeys.containsAll(heroSourceKeys)
                cachedSections = loadedSections.toMap()
                lastErrorMessage = firstErrorMessage
                if (
                    !publishedOnce ||
                    lastPublishMark.elapsedNow().inWholeMilliseconds >= HOME_CATALOG_PUBLISH_THROTTLE_MS ||
                    (heroSourcesResolved && !heroSourcesPublished)
                ) {
                    publishedOnce = true
                    lastPublishMark = TimeSource.Monotonic.markNow()
                    publishCurrentState(
                        isLoading = true,
                        requestKey = requestKey,
                        heroSourcesResolved = heroSourcesResolved,
                    )
                    heroSourcesPublished = heroSourcesResolved
                }
            }

            if (activeRequestKey != requestKey) return@launch

            cachedSections = loadedSections.toMap()
            lastErrorMessage = firstErrorMessage
            activeRequestKey = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            scheduleSnapshotSave()
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
        }
    }

    /**
     * Appends the next page of the home row identified by [sectionKey] (the definition key exposed as
     * [HomeCatalogSection.key]) so the row keeps scrolling. No-op while a load for the row is in flight
     * or when the catalog has no further pages.
     */
    fun loadMoreSection(sectionKey: String) {
        val definition = currentDefinitions.firstOrNull { it.key == sectionKey } ?: return
        val cacheKey = definition.cacheKey
        val base = cachedSections[cacheKey] ?: return
        val requestedSkip = base.nextSkip ?: return
        scope.launch {
            val acquired = loadMoreMutex.withLock { loadingMoreKeys.add(cacheKey) }
            if (!acquired) return@launch
            try {
                val page = runCatching {
                    withTimeoutOrNull(HOME_CATALOG_FETCH_TIMEOUT_MS) {
                        definition.fetchNextPage(base.target, requestedSkip)
                    }
                }.getOrNull() ?: return@launch
                val applied = loadMoreMutex.withLock {
                    val current = cachedSections[cacheKey]
                    // A refresh replaced the row (or another load already advanced it): drop this page.
                    if (current == null || current.nextSkip != requestedSkip || current.items.size != base.items.size) {
                        return@withLock false
                    }
                    val appended = current.appendCatalogPage(
                        page = page,
                        requestedSkip = requestedSkip,
                        supportsPagination = definition.supportsPagination || definition.serverConnectionId != null,
                    )
                    cachedSections = cachedSections + (cacheKey to appended)
                    true
                }
                if (applied) {
                    publishCurrentState(
                        isLoading = _uiState.value.isLoading,
                        requestKey = currentRequestKey,
                    )
                }
            } finally {
                loadMoreMutex.withLock { loadingMoreKeys.remove(cacheKey) }
            }
        }
    }

    /**
     * Fetches the row [sectionKey] again on its own, past every cache, and puts the new first page
     * in its place. Later pages are fetched again as the row is scrolled.
     */
    fun refreshSection(sectionKey: String) {
        val definition = currentDefinitions.firstOrNull { it.key == sectionKey } ?: return
        scope.launch { refreshDefinition(definition, forceRefresh = true) }
    }

    /** The home row key of the built-in AIOMetadata catalog [catalogId] of [type], when it is on Home. */
    fun builtInSectionKey(type: String, catalogId: String): String? =
        currentDefinitions.firstOrNull { it.isBuiltInAio() && it.type == type && it.catalogId == catalogId }?.key

    /**
     * Refreshes one built-in AIOMetadata catalog: its home row when it has one, otherwise its cached
     * first page, so Discover and the catalog screen get the new one too.
     */
    fun refreshBuiltInCatalog(type: String, catalogId: String) {
        val definition = currentDefinitions.firstOrNull { it.isBuiltInAio() && it.type == type && it.catalogId == catalogId }
        scope.launch {
            if (definition != null) {
                refreshDefinition(definition, forceRefresh = true)
            } else {
                val manifestUrl = AioMetadataRepository.addon.value?.manifestUrl ?: return@launch
                runCatching {
                    fetchCatalogPage(manifestUrl = manifestUrl, type = type, catalogId = catalogId, forceRefresh = true)
                }
            }
        }
    }

    /** Refreshes every built-in AIOMetadata row on Home. */
    fun refreshAllBuiltInCatalogs() {
        val definitions = currentDefinitions.filter { it.isBuiltInAio() }
        if (definitions.isEmpty()) return
        // Drop the provider responses once, then let every row fetch through the shared ones.
        AioMetadataEngine.clearCaches()
        scope.launch {
            val permits = Semaphore(HOME_CATALOG_MAX_CONCURRENT_FETCHES)
            definitions.map { definition ->
                async { permits.withPermit { refreshDefinition(definition, forceRefresh = true) } }
            }.awaitAll()
        }
    }

    private fun HomeCatalogDefinition.isBuiltInAio(): Boolean =
        serverConnectionId == null && AioMetadataAddon.isBuiltInUrl(manifestUrl)

    private suspend fun refreshDefinition(definition: HomeCatalogDefinition, forceRefresh: Boolean) {
        val sectionKey = definition.key
        while (true) {
            val keys = _refreshingSectionKeys.value
            if (sectionKey in keys) return
            if (_refreshingSectionKeys.compareAndSet(keys, keys + sectionKey)) break
        }
        try {
            val section = runCatching {
                withTimeoutOrNull(HOME_CATALOG_FETCH_TIMEOUT_MS) { definition.toSection(forceRefresh = forceRefresh) }
            }.getOrNull() ?: return
            val cacheKey = definition.cacheKey
            val changed = loadMoreMutex.withLock {
                // The row went away (addons or settings changed) while it was fetched.
                if (currentDefinitions.none { it.cacheKey == cacheKey }) return@withLock false
                sectionFetchedAt[cacheKey] = TimeSource.Monotonic.markNow()
                if (cachedSections[cacheKey] == section) return@withLock false
                cachedSections = cachedSections + (cacheKey to section)
                true
            }
            if (changed) {
                publishCurrentState(
                    isLoading = _uiState.value.isLoading,
                    requestKey = currentRequestKey,
                )
                scheduleSnapshotSave()
            }
        } finally {
            _refreshingSectionKeys.update { it - sectionKey }
        }
    }

    /**
     * Keeps the built-in AIOMetadata rows as fresh as their refresh interval while the app stays
     * open. With the metadata cache on, a row asks for its catalog and the cache answers until its
     * page is older than the interval; with it off, rows are fetched once the interval has passed.
     */
    private fun ensureBuiltInAutoRefresh() {
        if (builtInAutoRefreshJob?.isActive == true) return
        builtInAutoRefreshJob = scope.launch {
            while (true) {
                delay(HOME_BUILT_IN_REFRESH_CHECK_MS)
                val settings = AioMetadataRepository.snapshot()
                if (!settings.enabled) continue
                val interval = settings.catalogRefreshHours.hours
                currentDefinitions.filter { it.isBuiltInAio() }.forEach { definition ->
                    val fetchedAt = sectionFetchedAt[definition.cacheKey]
                    val due = fetchedAt == null || fetchedAt.elapsedNow() >= interval
                    if (due || MetadataCache.isEnabled) refreshDefinition(definition, forceRefresh = false)
                }
            }
        }
    }

    private suspend fun HomeCatalogDefinition.fetchNextPage(target: CatalogTarget, skip: Int): CatalogPage {
        if (target is CatalogTarget.Server) {
            return ServerCatalog.page(target, skip = skip)
        }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        val page = fetchCatalogPage(
            manifestUrl = manifestUrl,
            type = type,
            catalogId = catalogId,
            skip = skip.takeIf { it > 0 },
        )
        return if (pattern.isNotBlank()) page.copy(items = page.items.withCustomPosterUrls(pattern)) else page
    }

    fun applyCurrentSettings(heroSourcesChanged: Boolean = false) {
        if (heroSourcesChanged) {
            // Pick again from all sources, or a source just added would only show up later.
            heroKeys = emptyList()
            shownHeroKeys.clear()
        }
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = currentRequestKey,
            keepVisibleHeroWhilePending = !heroSourcesChanged,
        )
        ensureCollectionHeroFallback(
            addons = AddonRepository.uiState.value.addons.enabledAddons(),
            forceRefresh = false,
            refreshSources = false,
            requestKey = currentRequestKey,
        )
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        activeRequestKey = null
        currentRequestKey = null
        currentDefinitions = emptyList()
        cachedSections = emptyMap()
        sectionFetchedAt.clear()
        cachedCollectionHeroItems = emptyList()
        collectionHeroJob?.cancel()
        collectionHeroJob = null
        collectionHeroRequestKey = null
        lastPublishedCatalogHeroEmpty = true
        lastErrorMessage = null
        lastPublishedEntries = emptyList()
        snapshotSaveJob?.cancel()
        snapshotSaveJob = null
        lastRefreshAddonSignature = null
        collectionHeroResolving = false
        resetHeroRotation()
        _uiState.value = HomeUiState()
        restoreSnapshot()
    }

    private fun restoreSnapshot() {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        val generation = ++snapshotGeneration
        val preloaded = preloadedSnapshot?.takeIf { it.profileKey == profileKey }
        preloadedSnapshot = null
        if (preloaded != null) {
            applySnapshot(preloaded)
            return
        }
        scope.launch {
            val loaded = HomeSnapshotStore.load(profileKey) ?: return@launch
            if (generation != snapshotGeneration || cachedSections.isNotEmpty()) return@launch
            applySnapshot(loaded)
        }
    }

    private fun applySnapshot(snapshot: HomeSnapshot) {
        if (snapshot.sections.isEmpty()) return
        cachedSections = snapshot.sections.toMap()
        _uiState.value = HomeUiState(
            isLoading = true,
            heroItems = snapshot.heroItems,
            sections = snapshot.sections.map { (_, section) -> section },
        )
    }

    private fun scheduleSnapshotSave() {
        val profileKey = HomeSnapshotStore.currentProfileKey() ?: return
        // Rows grow as the user scrolls them; persist only the preview so snapshots stay small.
        val entries = lastPublishedEntries.map { (cacheKey, section) ->
            cacheKey to section.copy(items = section.items.take(HOME_CATALOG_PREVIEW_FETCH_LIMIT), nextSkip = null)
        }
        if (entries.isEmpty()) return
        val heroItems = _uiState.value.heroItems
        snapshotSaveJob?.cancel()
        snapshotSaveJob = scope.launch {
            delay(HOME_SNAPSHOT_SAVE_DELAY_MS)
            HomeSnapshotStore.save(
                profileKey = profileKey,
                savedAtMillis = Clock.System.now().toEpochMilliseconds(),
                sections = entries,
                heroItems = heroItems,
            )
        }
    }

    private fun publishCurrentState(
        isLoading: Boolean,
        requestKey: String?,
        keepVisibleHeroWhilePending: Boolean = true,
        heroSourcesResolved: Boolean = !isLoading,
        staleHeroKeys: List<String> = emptyList(),
        currentHeroKey: String? = null,
    ) {
        if (currentDefinitions.isEmpty() && cachedSections.isNotEmpty()) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val preferences = snapshot.preferences
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun HomeCatalogSection.withReleaseFilter(): HomeCatalogSection =
            if (todayIsoDate == null) this else filterReleasedItems(todayIsoDate)
        fun HomeCatalogSection.withPosterOverlay(): HomeCatalogSection =
            copy(items = items.reapplyCustomPosterUrls(posterPattern))

        val entries = currentDefinitions
            .sortedBy { definition -> preferences[definition.key]?.order ?: Int.MAX_VALUE }
            .mapNotNull { definition ->
                val preference = preferences[definition.key]
                if (preference?.enabled == false) return@mapNotNull null

                val section = cachedSections[definition.cacheKey]
                    ?.withPosterOverlay()
                    ?.withReleaseFilter()
                    ?: return@mapNotNull null
                if (section.items.isEmpty()) return@mapNotNull null
                val customTitle = preference?.customTitle.orEmpty()
                definition.cacheKey to section.copy(
                    title = customTitle.ifBlank { definition.titleFor(snapshot.showCatalogType) },
                )
            }
        if (entries.isNotEmpty() || currentDefinitions.isNotEmpty()) {
            lastPublishedEntries = entries
        }
        val sections = entries.map { (_, section) -> section }

        if (snapshot.heroEnabled && !heroSourcesResolved) {
            _uiState.value = HomeUiState(
                isLoading = isLoading,
                heroItems = _uiState.value.heroItems,
                sections = sections,
                errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
            )
            return
        }

        val catalogHeroPool = if (snapshot.heroEnabled) {
            heroPool(snapshot) { section -> section.withPosterOverlay().withReleaseFilter() }
        } else {
            emptyList()
        }
        lastPublishedCatalogHeroEmpty = snapshot.heroEnabled && catalogHeroPool.isEmpty()
        val selectedHeroItems = if (snapshot.heroEnabled) {
            selectHeroItems(
                pool = catalogHeroPool.ifEmpty { cachedCollectionHeroItems },
                staleKeys = staleHeroKeys,
                currentKey = currentHeroKey,
            )
        } else {
            emptyList()
        }
        val visibleHeroItems = _uiState.value.heroItems
        val heroItems = if (snapshot.heroEnabled) {
            if (
                keepVisibleHeroWhilePending &&
                visibleHeroItems.isNotEmpty() &&
                isHeroResolutionPending(isLoading)
            ) {
                visibleHeroItems
            } else {
                selectedHeroItems
            }
        } else {
            emptyList()
        }

        _uiState.value = HomeUiState(
            isLoading = isLoading,
            heroItems = heroItems,
            sections = sections,
            errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
        )
    }

    private fun heroSourceDefinitions(snapshot: HomeCatalogSettingsSnapshot): List<HomeCatalogDefinition> =
        currentDefinitions.filter { definition -> snapshot.preferences[definition.key]?.heroSourceEnabled != false }

    /**
     * Every title the hero can pick from: the first page of each hero source row (row pages appended
     * by scrolling are left out, so they never reshuffle it) plus the extra pages fetched for the hero.
     */
    private fun heroPool(
        snapshot: HomeCatalogSettingsSnapshot,
        prepare: (HomeCatalogSection) -> HomeCatalogSection,
    ): List<MetaPreview> {
        val extras = heroExtraItems
        return heroSourceDefinitions(snapshot)
            .mapNotNull { definition ->
                val section = cachedSections[definition.cacheKey] ?: return@mapNotNull null
                val extra = extras[definition.cacheKey].orEmpty()
                prepare(section.copy(items = section.items.take(HOME_CATALOG_PREVIEW_FETCH_LIMIT) + extra))
            }
            .flatMap { section -> section.items }
            .distinctBy { item -> item.stableKey() }
    }

    /**
     * Keeps the hero's current titles, each in its place, and puts titles it has not shown yet where
     * one is no longer in [pool] or is in [staleKeys]. Picks a whole new set when it has none.
     */
    private fun selectHeroItems(
        pool: List<MetaPreview>,
        staleKeys: List<String> = emptyList(),
        currentKey: String? = null,
    ): List<MetaPreview> {
        if (pool.isEmpty()) {
            heroKeys = emptyList()
            return emptyList()
        }
        val poolByKey = pool.associateBy { item -> item.stableKey() }
        if (heroKeys.isEmpty() || staleKeys.isNotEmpty() || !poolByKey.keys.containsAll(heroKeys)) {
            var freshKeys = poolByKey.keys.filter { key -> key !in shownHeroKeys }
            if (freshKeys.isEmpty()) {
                // Everything was shown already: start over, but not with the titles just shown.
                shownHeroKeys.clear()
                shownHeroKeys += heroKeys
                freshKeys = poolByKey.keys.filter { key -> key !in shownHeroKeys }
            }
            heroKeys = renewedHeroKeys(
                keys = heroKeys,
                poolKeys = poolByKey.keys,
                staleKeys = staleKeys,
                freshKeys = freshKeys.shuffled(Random(heroSeed)),
                currentKey = currentKey,
            )
            shownHeroKeys += heroKeys
        }
        return heroKeys.mapNotNull(poolByKey::get)
    }

    private fun resetHeroRotation() {
        heroAdvanceJob?.cancel()
        heroAdvanceJob = null
        heroSeed = Random.nextInt()
        heroKeys = emptyList()
        shownHeroKeys.clear()
        seenHeroKeys = emptySet()
        heroTitlesSinceRenewal = 0
        heroExtraItems = emptyMap()
        heroExtraNextSkip.clear()
    }

    /**
     * Called when the hero settles on the title at [index] of [visibleKeys]. Once half of the titles
     * were seen and passed, others take their place, so the hero never comes round to the same ones.
     */
    fun onHeroTitleShown(visibleKeys: List<String>, index: Int) {
        val currentKey = visibleKeys.getOrNull(index) ?: return
        if (heroKeys != visibleKeys) return
        seenHeroKeys = seenHeroKeys.intersect(visibleKeys.toSet()) + currentKey
        heroTitlesSinceRenewal++
        // Counted as well, so that a pool with nothing new is not asked again on every title.
        if (heroAdvanceJob?.isActive == true || heroTitlesSinceRenewal * 2 < visibleKeys.size) return
        val staleKeys = staleHeroKeys(visibleKeys, seenHeroKeys, index)
        if (staleKeys.isEmpty() || staleKeys.size * 2 < visibleKeys.size) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) return
        heroTitlesSinceRenewal = 0
        heroAdvanceJob = scope.launch {
            val pool = heroPool(snapshot) { it }.ifEmpty { cachedCollectionHeroItems }
            val unshown = pool.count { item -> item.stableKey() !in shownHeroKeys }
            if (unshown < staleKeys.size) fetchMoreHeroTitles(snapshot, restartWhenExhausted = unshown == 0)
            heroSeed = Random.nextInt()
            publishCurrentState(
                isLoading = _uiState.value.isLoading,
                requestKey = currentRequestKey,
                keepVisibleHeroWhilePending = false,
                staleHeroKeys = staleKeys,
                currentHeroKey = currentKey,
            )
        }
    }

    /**
     * Fetches the next page of every hero source row. When none has anything new and
     * [restartWhenExhausted] is set, fetches the rows' first pages again.
     */
    private suspend fun fetchMoreHeroTitles(
        snapshot: HomeCatalogSettingsSnapshot,
        restartWhenExhausted: Boolean,
    ): Unit = coroutineScope {
        val definitions = heroSourceDefinitions(snapshot)
            .filter { definition -> cachedSections[definition.cacheKey] != null }
        if (definitions.isEmpty()) return@coroutineScope
        val permits = Semaphore(HOME_CATALOG_MAX_CONCURRENT_FETCHES)
        val pages = definitions.map { definition ->
            async {
                permits.withPermit {
                    val cacheKey = definition.cacheKey
                    val section = cachedSections[cacheKey] ?: return@withPermit null
                    val skip = if (cacheKey in heroExtraNextSkip) heroExtraNextSkip[cacheKey] else section.nextSkip
                    if (skip == null) return@withPermit null
                    val page = runCatching {
                        withTimeoutOrNull(HOME_CATALOG_FETCH_TIMEOUT_MS) { definition.fetchNextPage(section.target, skip) }
                    }.getOrNull() ?: return@withPermit null
                    Triple(cacheKey, page, skip)
                }
            }
        }.awaitAll().filterNotNull()

        val extras = heroExtraItems.toMutableMap()
        var fetchedNew = false
        pages.forEach { (cacheKey, page, skip) ->
            val known = extras[cacheKey].orEmpty()
            val knownKeys = (cachedSections[cacheKey]?.items.orEmpty() + known).mapTo(HashSet()) { it.stableKey() }
            val newItems = page.items.filter { item -> knownKeys.add(item.stableKey()) }
            if (newItems.isNotEmpty()) fetchedNew = true
            extras[cacheKey] = known + newItems
            // A page with nothing new, or no next page, ends this row's extra pages.
            heroExtraNextSkip[cacheKey] = page.nextSkip?.takeIf { it > skip && newItems.isNotEmpty() }
        }
        heroExtraItems = extras
        if (fetchedNew || !restartWhenExhausted) return@coroutineScope

        // No row had anything new left: fetch the hero rows again from the start, past every cache.
        // The titles in the hero stay in the pool, or they would be replaced while in view.
        val visibleKeys = heroKeys.toSet()
        shownHeroKeys.clear()
        shownHeroKeys += visibleKeys
        heroExtraItems = heroExtraItems
            .mapValues { (_, items) -> items.filter { item -> item.stableKey() in visibleKeys } }
        heroExtraNextSkip.clear()
        definitions.map { definition ->
            async { permits.withPermit { refreshDefinition(definition, forceRefresh = true) } }
        }.awaitAll()
    }

    private fun isHeroResolutionPending(isLoading: Boolean): Boolean {
        if (isLoading || collectionHeroResolving) return true
        val refreshSignature = lastRefreshAddonSignature ?: return false
        val addons = AddonRepository.uiState.value.addons
        if (addons.enabledAddons().any { addon -> addon.manifest == null && addon.isRefreshing }) return true
        return refreshSignature != buildAddonCatalogRefreshSignature(addons)
    }

    private suspend fun HomeCatalogDefinition.toSection(forceRefresh: Boolean): HomeCatalogSection {
        serverConnectionId?.let { connectionId -> return toServerSection(connectionId) }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        val page = fetchCatalogPage(
            manifestUrl = manifestUrl,
            type = type,
            catalogId = catalogId,
            // A built-in catalog's page is short, so its row starts with all of it: cutting it off
            // would mean building the same page again as soon as the row is scrolled.
            maxItems = HOME_CATALOG_PREVIEW_FETCH_LIMIT.takeUnless { isBuiltInAio() },
            forceRefresh = forceRefresh,
        )
        val items = if (pattern.isNotBlank()) {
            page.items.withCustomPosterUrls(pattern)
        } else {
            page.items
        }
        if (items.isEmpty()) {
            return HomeCatalogSection(
                key = key,
                title = defaultTitle,
                subtitle = addonName,
                addonName = addonName,
                target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = type,
                    catalogId = catalogId,
                    supportsPagination = supportsPagination,
                ),
                items = emptyList(),
                availableItemCount = 0,
                hasMore = false,
            )
        }

        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = type,
                catalogId = catalogId,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
            nextSkip = initialHomeNextSkip(
                previewItemCount = page.items.size,
                page = page,
                supportsPagination = supportsPagination,
            ),
        )
    }

    private suspend fun HomeCatalogDefinition.toServerSection(connectionId: String): HomeCatalogSection {
        val target = CatalogTarget.Server(connectionId, catalogId, type)
        val page = ServerCatalog.page(target, skip = 0, limit = HOME_CATALOG_PREVIEW_FETCH_LIMIT)
        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = target,
            items = page.items,
            availableItemCount = page.rawItemCount,
            hasMore = page.nextSkip != null,
            nextSkip = page.nextSkip,
        )
    }

    private fun ensureCollectionHeroFallback(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
        refreshSources: Boolean,
        requestKey: String?,
    ) {
        if (!lastPublishedCatalogHeroEmpty) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) return
        val collections = enabledCollectionsForHero(snapshot)
        if (collections.isEmpty()) {
            cachedCollectionHeroItems = emptyList()
            collectionHeroRequestKey = null
            return
        }

        val nextRequestKey = collectionHeroRequestKey(
            collections = collections,
            addons = addons,
            snapshot = snapshot,
            requestKey = requestKey,
        )
        if (!refreshSources && collectionHeroRequestKey == nextRequestKey) return

        collectionHeroJob?.cancel()
        collectionHeroRequestKey = nextRequestKey
        cachedCollectionHeroItems = emptyList()
        collectionHeroResolving = true
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = requestKey,
        )

        collectionHeroJob = scope.launch {
            val sources = collectionHeroSources(collections)
            val sourceResults = sources.map { source ->
                async {
                    runCatching {
                        source.resolveCollectionHeroItems(
                            addons = addons,
                            forceRefresh = forceRefresh,
                        )
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            cachedCollectionHeroItems = roundRobinCollectionHeroItems(sourceResults)
                .distinctBy { item -> item.stableKey() }
            collectionHeroResolving = false
            publishCurrentState(
                isLoading = _uiState.value.isLoading,
                requestKey = requestKey,
            )
        }
    }

    private fun enabledCollectionsForHero(snapshot: HomeCatalogSettingsSnapshot): List<Collection> {
        val preferences = snapshot.preferences
        return CollectionRepository.collections.value
            .filter { collection ->
                collection.folders.isNotEmpty() &&
                    preferences["collection_${collection.id}"]?.enabled != false
            }
            .sortedBy { collection ->
                preferences["collection_${collection.id}"]?.order ?: Int.MAX_VALUE
            }
    }

    private fun collectionHeroSources(collections: List<Collection>): List<CollectionSource> =
        collections
            .flatMap { collection -> collection.folders }
            .flatMap { folder -> folder.resolvedSources }
            .take(HOME_COLLECTION_HERO_SOURCE_LIMIT)

    private suspend fun CollectionSource.resolveCollectionHeroItems(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
    ): List<MetaPreview> {
        val page = when {
            isTmdb -> TmdbCollectionSourceResolver.resolve(source = this, page = 1)
            isTrakt -> TraktPublicListSourceResolver.resolve(source = this, page = 1)
            else -> {
                val catalogSource = addonCatalogSource() ?: return emptyList()
                val resolvedCatalog = addons.findCollectionCatalog(catalogSource) ?: return emptyList()
                fetchCatalogPage(
                    manifestUrl = resolvedCatalog.addon.manifestUrl,
                    type = catalogSource.type,
                    catalogId = catalogSource.catalogId,
                    genre = catalogSource.genre,
                    maxItems = HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT,
                    forceRefresh = forceRefresh,
                )
            }
        }
        val items = page.items
        return if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
            items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        } else {
            items
        }
    }

    private fun roundRobinCollectionHeroItems(sourceResults: List<List<MetaPreview>>): List<MetaPreview> {
        val iterators = sourceResults.filter { it.isNotEmpty() }.map { it.iterator() }
        if (iterators.isEmpty()) return emptyList()
        val merged = mutableListOf<MetaPreview>()
        var hasMore = true
        while (hasMore && merged.size < HOME_COLLECTION_HERO_SOURCE_LIMIT * HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT) {
            hasMore = false
            iterators.forEach { iterator ->
                if (iterator.hasNext()) {
                    merged.add(iterator.next())
                    hasMore = true
                }
            }
        }
        return merged
    }

    private fun collectionHeroRequestKey(
        collections: List<Collection>,
        addons: List<ManagedAddon>,
        snapshot: HomeCatalogSettingsSnapshot,
        requestKey: String?,
    ): String = buildString {
        append(requestKey.orEmpty())
        append("|hideUnreleased=")
        append(snapshot.hideUnreleasedContent)
        append("|collections=")
        collections.forEach { collection ->
            val preference = snapshot.preferences["collection_${collection.id}"]
            append(collection.id)
            append(":")
            append(preference?.order ?: Int.MAX_VALUE)
            append(":")
            collection.folders.forEach { folder ->
                append(folder.id)
                append("[")
                folder.resolvedSources.forEach { source ->
                    append(collectionSourceKey(source))
                    append(",")
                }
                append("]")
            }
            append(";")
        }
        append("|addons=")
        addons.forEach { addon ->
            append(addon.manifest?.id.orEmpty())
            append(":")
            append(addon.manifestUrl)
            append(":")
            append(addon.manifest?.catalogs?.size ?: 0)
            append(";")
        }
    }

    private fun collectionSourceKey(source: CollectionSource): String =
        source.catalogRouteKey()
}

private const val HOME_HERO_ITEM_LIMIT = 20
/** A hero with fewer titles than this grows once there are more; a larger one keeps its size. */
private const val HOME_HERO_MIN_ITEMS = 8
/** How many titles behind the current one stay, so that swiping back finds them. */
private const val HOME_HERO_KEEP_BEHIND = 2
private const val HOME_COLLECTION_HERO_SOURCE_LIMIT = 12
private const val HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT = 18
private const val HOME_CATALOG_MAX_CONCURRENT_FETCHES = 6
private const val HOME_CATALOG_FETCH_TIMEOUT_MS = 30_000L
private const val HOME_CATALOG_PREVIEW_FETCH_LIMIT = 18
private const val HOME_CATALOG_PUBLISH_THROTTLE_MS = 200L
private const val HOME_SNAPSHOT_SAVE_DELAY_MS = 1_500L
/** How often the built-in AIOMetadata rows are checked against their refresh interval. */
private const val HOME_BUILT_IN_REFRESH_CHECK_MS = 10L * 60L * 1000L

/**
 * The titles of [keys] the hero can let go of on the title at [currentIndex]: those in [seenKeys]
 * except the current one and the ones just before it. The ones it would come round to first lead.
 */
internal fun staleHeroKeys(keys: List<String>, seenKeys: Set<String>, currentIndex: Int): List<String> {
    val keepBehind = if (keys.size < HOME_HERO_MIN_ITEMS) 0 else HOME_HERO_KEEP_BEHIND
    return (1 until keys.size - keepBehind)
        .map { ahead -> keys[(currentIndex + ahead) % keys.size] }
        .filter(seenKeys::contains)
}

/**
 * The hero's titles after replacing those of [keys] that left [poolKeys], then the [staleKeys], with
 * [freshKeys] for as long as there are any. Every other title keeps its place, so that the pages
 * around the current one do not change. A hero of only a few titles starts over from [currentKey]
 * with more of them instead.
 */
internal fun renewedHeroKeys(
    keys: List<String>,
    poolKeys: Set<String>,
    staleKeys: List<String>,
    freshKeys: List<String>,
    currentKey: String?,
): List<String> {
    if (keys.isEmpty()) return freshKeys.take(HOME_HERO_ITEM_LIMIT)
    if (keys.size < HOME_HERO_MIN_ITEMS && staleKeys.isNotEmpty() && freshKeys.isNotEmpty()) {
        val start = keys.indexOfFirst { key -> key == currentKey }.coerceAtLeast(0)
        val upcoming = (keys.drop(start) + keys.take(start)).filter { key -> key in poolKeys }
        return (upcoming - staleKeys.toSet() + freshKeys + staleKeys.filter(poolKeys::contains))
            .distinct()
            .take(HOME_HERO_ITEM_LIMIT)
    }
    val replacements = (keys.filter { key -> key !in poolKeys } + staleKeys).distinct().zip(freshKeys).toMap()
    return keys.mapNotNull { key -> replacements[key] ?: key.takeIf(poolKeys::contains) }
}

private fun prioritizeDefinitions(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): List<HomeCatalogDefinition> {
    val orderedDefinitions = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val (priority, remainder) = orderedDefinitions.partition { definition ->
        val preference = snapshot.preferences[definition.key]
        if (preference == null) {
            true
        } else {
            preference.enabled || (snapshot.heroEnabled && preference.heroSourceEnabled)
        }
    }
    return priority + remainder
}

/**
 * Where the first "load more" of a freshly fetched addon row should start. The preview fetch truncates
 * the first page, so when items were cut off the full first page is re-read (skip 0) before moving on.
 */
internal fun initialHomeNextSkip(
    previewItemCount: Int,
    page: CatalogPage,
    supportsPagination: Boolean,
): Int? = when {
    page.rawItemCount > previewItemCount -> 0
    supportsPagination -> page.nextSkip
    else -> null
}

/** Appends [page] to the row, skipping items it already shows, and advances its pagination cursor. */
internal fun HomeCatalogSection.appendCatalogPage(
    page: CatalogPage,
    requestedSkip: Int,
    supportsPagination: Boolean,
): HomeCatalogSection {
    val seenKeys = items.mapTo(HashSet()) { it.stableKey() }
    val newItems = page.items.filter { item -> seenKeys.add(item.stableKey()) }
    val pagination = nextCatalogPaginationState(
        supportsPagination = supportsPagination,
        requestedSkip = requestedSkip,
        page = page,
        loadedNewItems = newItems.isNotEmpty(),
        consecutiveDuplicatePages = consecutiveDuplicatePages,
    )
    return copy(
        items = items + newItems,
        nextSkip = pagination.nextSkip,
        consecutiveDuplicatePages = pagination.consecutiveDuplicatePages,
    )
}

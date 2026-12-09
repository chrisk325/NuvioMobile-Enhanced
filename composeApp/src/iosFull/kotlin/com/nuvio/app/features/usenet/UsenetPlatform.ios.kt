package com.nuvio.app.features.usenet

import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamItem
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.readByteArray
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.usenet_indexer_search_failed
import nuvio.composeapp.generated.resources.usenet_indexer_search_paused
import nuvio.composeapp.generated.resources.usenet_size_pack
import nuvio.composeapp.generated.resources.usenet_size_pack_share
import nuvio.composeapp.generated.resources.usenet_size_season
import nuvio.composeapp.generated.resources.usenet_size_season_share
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.dateWithTimeIntervalSince1970

/**
 * iOS Full links the engine as a library (NuvioUsenet.xcframework): its loopback server runs
 * inside the app. Sources and the indexer proxy are in the Keychain, the rest in user defaults.
 */
internal actual object UsenetPlatform {
    private val sourceStorage by lazy { SecretUsenetSourceStorage(KeychainUsenetSecretStore("$KEYCHAIN.sources")) }
    private val engineStorage by lazy {
        SecretUsenetEngineSettingsStorage(UserDefaultsUsenetPreferences("usenet_engine"), KeychainUsenetSecretStore("$KEYCHAIN.engine"))
    }
    private val indexerStateStorage by lazy { PreferencesNewznabStateStorage(UserDefaultsUsenetPreferences("usenet_indexers")) }
    private val unplayableStorage by lazy { PreferencesUnplayableReleaseStorage(UserDefaultsUsenetPreferences("usenet_unplayable")) }
    // Exists from the start, so screens can watch it before the stored list is first read.
    private val outcomeRevision = MutableStateFlow(0)
    private val unplayable by lazy { UnplayableReleases(unplayableStorage, outcomeRevision) }
    private val statsStorage by lazy { PreferencesUsenetStatsStorage(UserDefaultsUsenetPreferences("usenet_stats")) }
    private val sourceStats by lazy { UsenetSourceStats(statsStorage) }
    private val client by lazy { NewznabClient(indexerStateStorage, sourceStats,
        agent = { UsenetRepository.engineSettings().searchAgent },
        route = { IndexerRoute.of(UsenetRepository.engineSettings()) }) }
    private val tester by lazy { SuspendNntpProviderTester(UrlSessionNntpDialer) }
    private val tuner by lazy { SuspendNntpProviderTuner(tester, ::downloadTestArticles) }
    private val service by lazy {
        BuiltInUsenetService(client, unplayable = unplayable, labels = ::localizedLabels, stats = sourceStats,
            catalog = AppUsenetCatalogSource,
            sizeBadges = { withContext(Dispatchers.Main) { StreamBadgeSettingsRepository.showFileSizeBadgesSnapshot() } },
            remuxDb = { imdb, season, episode ->
                val settings = UsenetRepository.engineSettings()
                if (settings.remuxDb) RemuxDb.versions(settings.remuxDbUrl, imdb, season, episode) else emptyList()
            })
    }
    private val torznab by lazy { TorznabSearcher(service, client) }
    private val controller by lazy {
        UsenetEngineController(NativeUsenetEngineLauncher, engineHttp, { UsenetRepository.engineSettings() }, unplayable,
            sourceStats, UsenetStartupReports::save)
    }

    /** Control requests to the engine's loopback server only: never through a system proxy. */
    private val engineHttp by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 120_000
                requestTimeoutMillis = 150_000
            }
            engine {
                configureSession { connectionProxyDictionary = emptyMap<Any?, Any?>() }
            }
        }
    }

    /** The SABnzbd test NZB, for the tuner; only its message ids are kept. */
    private val testHttp by lazy {
        HttpClient(Darwin) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }
    }

    actual val isSupported: Boolean = true

    // The statistics learn the providers' server URLs, so engine reports, which name servers by URL, count for them.
    actual fun loadSources(profileId: Int): UsenetSourceConfiguration =
        sourceStorage.read(profileId).also { sourceStats.knowProviders(it.providers) }

    actual fun saveSources(profileId: Int, value: UsenetSourceConfiguration) {
        sourceStorage.update(profileId, value)
        sourceStats.knowProviders(value.providers)
    }

    actual fun removeProfile(profileId: Int) {
        sourceStorage.removeProfile(profileId)
    }

    actual fun clearAll() {
        sourceStorage.clear()
        indexerStateStorage.clear()
        unplayableStorage.clear()
        UsenetStartupReports.clear()
        statsStorage.clearAll()
    }

    actual fun loadEngineSettings(): UsenetConfiguration = engineStorage.read()

    actual fun saveEngineSettings(value: UsenetConfiguration) {
        engineStorage.update(value)
        controller.settingsChanged()
    }

    actual suspend fun testProvider(provider: UsenetProvider, allowPrivateNetwork: Boolean): UsenetProviderTestResult {
        if (runCatching { provider.validate() }.isFailure) return UsenetProviderTestResult.INVALID
        return tester.test(provider, allowPrivateNetwork)
    }

    actual suspend fun testIndexer(indexer: UsenetIndexer): Boolean = withContext(Dispatchers.IO) {
        try {
            indexer.validate()
            client.verify(indexer)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    actual suspend fun testIndexerProxy(proxy: IndexerProxy, indexer: UsenetIndexer): Boolean {
        // The indexer's front page: its scheme, host and port, without a login, path or key.
        val apiUrl = indexer.apiUrl.trim()
        if (apiUrl.toUsenetHttpUrlOrNull() == null) return false
        val origin = ORIGIN.find(apiUrl) ?: return false
        val root = origin.groupValues[1].lowercase() + origin.groupValues[2] + "/"
        return try {
            headThroughIndexerProxy(proxy, root, UsenetRepository.engineSettings().searchAgent)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A proxy this system cannot use (before iOS 17) cannot pass the test either.
            false
        }
    }

    actual suspend fun tuneProvider(
        provider: UsenetProvider,
        allowPrivateNetwork: Boolean,
        pipeline: Int,
        onProgress: (TuneProgress) -> Unit,
    ): TuneOutcome {
        if (runCatching { provider.validate() }.isFailure) return TuneOutcome.Failed(TuneFailure.CONNECT, UsenetProviderTestResult.INVALID)
        return tuner.tune(provider, allowPrivateNetwork, pipeline, onProgress)
    }

    actual val indexerStatusChanges: StateFlow<Int> get() = client.statusChanges

    actual fun indexerStatus(indexer: UsenetIndexer): UsenetIndexerStatus = client.status(indexer)

    actual fun search(
        config: UsenetSourceConfiguration,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        groupName: String,
        contentId: String?,
    ): Flow<UsenetSearchUpdate> {
        if (!config.ready) return emptyFlow()
        // The engine is likely needed soon: start it while the indexers answer.
        controller.prewarmForSources()
        return service.search(config, type, videoId, season, episode, groupName, BUILT_IN_USENET_GROUP_ID, contentId)
            .flowOn(Dispatchers.IO)
    }

    actual suspend fun searchTorznab(
        config: UsenetSourceConfiguration,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        contentId: String?,
    ): TorznabSearchResult? {
        if (!config.torznab.ready) return null
        return withContext(Dispatchers.IO) { torznab.search(config, type, videoId, season, episode, contentId) }
    }

    actual val outcomeChanges: StateFlow<Int> = outcomeRevision.asStateFlow()

    actual fun arrangeOutcomes(groups: List<AddonStreamGroup>, availableFirst: Boolean): List<AddonStreamGroup> {
        if (groups.none { isBuiltInUsenetGroup(it.addonId) }) return groups
        return BuiltInUsenetService.arrangeOutcomes(groups, unplayable::contains,
            unplayable::played, availableFirst, unplayable::sibling)
    }

    actual suspend fun prepare(stream: StreamItem, season: Int?, episode: Int?, profileId: Int): StreamItem {
        return try {
            controller.resolve(stream, season, episode, profileId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UsenetPreparationException) {
            val scope = when (e.scope) {
                UsenetPreparationException.Scope.SOURCE -> UsenetFailureScope.SOURCE
                UsenetPreparationException.Scope.PROVIDER -> UsenetFailureScope.PROVIDER
                UsenetPreparationException.Scope.ENGINE -> UsenetFailureScope.ENGINE
            }
            throw UsenetPlaybackException(e.message.orEmpty(), e.failure, scope, repair = e.repair)
        } catch (e: Exception) {
            throw UsenetPlaybackException(e.message ?: e::class.simpleName.orEmpty())
        }
    }

    actual fun repairKey(url: String): String? = controller.repairKey(url)

    actual suspend fun repairState(key: String): UsenetRepairProgress? = controller.repairState(key)

    actual fun release(url: String?) {
        controller.release(url)
    }

    actual fun restoredStream(nzbUrl: String, name: String, title: String?, size: Long?, publishedAt: Long?, series: Boolean): StreamItem? {
        val config = UsenetRepository.sources()
        val restored = BuiltInUsenetService.restoredStream(nzbUrl, name, title, size, publishedAt, config, series)
            ?.takeUnless(unplayable::contains) ?: return null
        // No search lists it: its download and playback count for the indexer its link names.
        UsenetKeptLinks.indexerOf(nzbUrl, config)?.let { indexer ->
            sourceStats.remember(listOfNotNull(restored.nzbUrl), indexer.id, if (series) ContentKind.SHOW else ContentKind.MOVIE)
        }
        return restored
    }

    actual fun prefetch(owner: Any, stream: StreamItem, season: Int?, episode: Int?, profileId: Int) {
        controller.prefetch(owner, stream, season, episode, profileId)
    }

    actual fun cancelPrefetch(owner: Any) {
        controller.cancelPrefetch(owner)
    }

    actual fun isEngineUrl(url: String?): Boolean = url != null && UsenetEngineUrls.isSession(url)

    actual fun onFirstFrame(url: String?) {
        if (url != null && UsenetEngineUrls.isSession(url)) controller.firstFrame(url)
    }

    actual fun markStartup(url: String, name: String) {
        if (UsenetEngineUrls.isSession(url)) controller.markStartup(url, name)
    }

    actual fun markStartupValue(url: String, name: String, value: Long) {
        if (UsenetEngineUrls.isSession(url)) controller.markStartupValue(url, name, value)
    }

    actual val lastStartupReport: StateFlow<String> get() = UsenetStartupReports.latest

    actual fun onPlaybackFailure(url: String?, failure: String?) {
        if (url != null && UsenetEngineUrls.isSession(url)) controller.playbackFailed(url, failure)
    }

    actual fun onAppForegrounded() {
        UsenetEngineController.appForeground = true
        if (UsenetRepository.isSupported && UsenetRepository.engineSettings().prewarmOnLaunch) controller.prewarm()
    }

    actual fun onAppBackgrounded() {
        UsenetEngineController.appForeground = false
        controller.onAppBackgrounded()
        // Counts held back from frequent saves are written before the app may be suspended.
        sourceStats.flush()
    }

    actual val statsRevision: StateFlow<Int> get() = sourceStats.revision

    actual fun stats(indexers: List<UsenetIndexer>, providers: List<UsenetProvider>): UsenetStatsSnapshot {
        sourceStats.load()
        sourceStats.flush()
        val period = sourceStats.period.value
        val content = sourceStats.content.value
        return UsenetStatsSnapshot(
            period = period,
            content = content,
            indexers = indexers.associate { indexer ->
                indexer.id to IndexerStatsUi(
                    sourceStats.indexer(indexer.id, period, content),
                    sourceStats.indexerToday(indexer.id, content),
                    sourceStats.indexerSince(indexer.id),
                )
            },
            providers = providers.associate { provider ->
                provider.id to ProviderStatsUi(sourceStats.provider(provider.id, period, content), sourceStats.providerSince(provider.id))
            },
        )
    }

    actual fun setStatsPeriod(period: StatsPeriod) {
        sourceStats.setPeriod(period)
    }

    actual fun setStatsContent(content: StatsContent) {
        sourceStats.setContent(content)
    }

    actual fun resetStats() {
        sourceStats.reset()
    }

    actual fun previewRanking(profile: StreamRankingProfile, samples: List<RankingSample>, mediaType: String): RankingPreview? {
        // Indexer names sort by their priority, as the indexers of real results do.
        val indexerOrder = UsenetRepository.sources().indexers.sortedBy { it.priority }
            .mapIndexed { index, indexer -> indexer.name.lowercase() to index }.toMap()
        return RankingPreviewer.preview(profile, samples, mediaType, indexerOrder)
    }

    actual fun dateTime(epochMs: Long): String {
        val formatter = NSDateFormatter()
        formatter.dateStyle = NSDateFormatterShortStyle
        formatter.timeStyle = NSDateFormatterMediumStyle
        return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
    }

    actual fun clockTime(epochMs: Long): String = usenetClockTime(epochMs)

    /** The test NZB's message ids, from SABnzbd's public speed-test NZB of about 1 GB. */
    private suspend fun downloadTestArticles(): List<String> = withContext(Dispatchers.IO) {
        testHttp.prepareGet(TEST_NZB_URL) { header(USER_AGENT, NUVIO_USER_AGENT) }.execute { response ->
            if (!response.status.isSuccess()) throw IOException("Test NZB: HTTP ${response.status.value}")
            val bytes = response.bodyAsChannel().readRemaining(MAX_NZB_BYTES + 1L).readByteArray()
            if (bytes.size > MAX_NZB_BYTES) throw IOException("Test NZB too large")
            TunePlan.messageIds(bytes.decodeToString())
        }
    }

    private suspend fun localizedLabels(): UsenetLabels = runCatching {
        UsenetLabels(
            indexerPaused = getString(Res.string.usenet_indexer_search_paused),
            indexerFailed = getString(Res.string.usenet_indexer_search_failed),
            sizeSeasonShare = getString(Res.string.usenet_size_season_share),
            sizePackShare = getString(Res.string.usenet_size_pack_share),
            sizeSeason = getString(Res.string.usenet_size_season),
            sizePack = getString(Res.string.usenet_size_pack),
        )
    }.getOrDefault(UsenetLabels())

    private const val KEYCHAIN = "com.nuvio.media.usenet"
    private const val TEST_NZB_URL = "https://sabnzbd.org/tests/test_download_1GB.nzb"
    private const val MAX_NZB_BYTES = 4 * 1024 * 1024
    /** The scheme and the host with its port, after any login. */
    private val ORIGIN = Regex("^(https?://)(?:[^@/?#]*@)?([^/?#@]+)", RegexOption.IGNORE_CASE)
}

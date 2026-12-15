package com.nuvio.app.features.usenet

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.CachedStreamLink
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.usenet_error_damaged_parts
import nuvio.composeapp.generated.resources.usenet_error_empty_release
import nuvio.composeapp.generated.resources.usenet_error_missing_parts
import nuvio.composeapp.generated.resources.usenet_error_provider_login
import nuvio.composeapp.generated.resources.usenet_error_provider_quota
import nuvio.composeapp.generated.resources.usenet_failed
import nuvio.composeapp.generated.resources.usenet_fallback_exhausted
import nuvio.composeapp.generated.resources.usenet_preparation_budget_exhausted
import nuvio.composeapp.generated.resources.usenet_preparation_timed_out
import nuvio.composeapp.generated.resources.usenet_reason_blank_content
import nuvio.composeapp.generated.resources.usenet_reason_hole_limit
import nuvio.composeapp.generated.resources.usenet_reason_invalid_article
import nuvio.composeapp.generated.resources.usenet_reason_missing_article
import nuvio.composeapp.generated.resources.usenet_reason_playback_failed
import nuvio.composeapp.generated.resources.usenet_reason_provider
import nuvio.composeapp.generated.resources.usenet_reason_provider_authentication
import nuvio.composeapp.generated.resources.usenet_reason_provider_quota
import nuvio.composeapp.generated.resources.usenet_reason_timed_out
import nuvio.composeapp.generated.resources.usenet_repair_checking
import nuvio.composeapp.generated.resources.usenet_repair_queued
import nuvio.composeapp.generated.resources.usenet_repair_reading
import nuvio.composeapp.generated.resources.usenet_repair_rebuilding
import nuvio.composeapp.generated.resources.usenet_repair_recovery
import nuvio.composeapp.generated.resources.usenet_trying_next
import nuvio.composeapp.generated.resources.usenet_trying_next_reason
import org.jetbrains.compose.resources.getString

/** What the stream screens and the player ask of Usenet playback. */
object UsenetPlayback {
    /** Increments when a release failed for good or played, so shown lists can be arranged again. */
    val outcomeChanges: StateFlow<Int> get() = UsenetPlatform.outcomeChanges

    /**
     * [groups] with the built-in groups' releases labelled and ordered again by how they last went,
     * across those groups; the same list when nothing changed.
     */
    fun arrangeOutcomes(groups: List<AddonStreamGroup>): List<AddonStreamGroup> {
        if (!UsenetRepository.isSupported || groups.none { isBuiltInUsenetGroup(it.addonId) && it.streams.isNotEmpty() }) {
            return groups
        }
        val availableFirst = UsenetRepository.sources().availableFirst
        val arranged = UsenetPlatform.arrangeOutcomes(groups, availableFirst)
        return if (arranged.size == groups.size && arranged.indices.all { arranged[it] === groups[it] }) groups else arranged
    }

    /** Labels and orders a built-in group by how its releases last went; other groups are returned as they are. */
    fun arrangeOutcomes(group: AddonStreamGroup): AddonStreamGroup =
        if (!isBuiltInUsenetGroup(group.addonId)) group else arrangeOutcomes(listOf(group)).firstOrNull() ?: group

    /**
     * Opens [stream] in the engine. The result plays from the engine's local URL, which lives as
     * long as its session: it is never kept for reuse.
     */
    suspend fun prepare(stream: StreamItem, season: Int?, episode: Int?): StreamItem {
        // A release whose missing articles the engine is rebuilding from PAR2 is waited for, while
        // [repairProgress] reports the repair, and opened again once it is done.
        repeat(MAX_REPAIR_WAITS) {
            try {
                return UsenetPlatform.prepare(stream, season, episode, ProfileRepository.activeProfileId)
            } catch (e: UsenetPlaybackException) {
                val key = e.repair?.takeIf { e.failure == UsenetRepairs.REPAIRING } ?: throw e
                awaitRepair(key)
            }
        }
        return UsenetPlatform.prepare(stream, season, episode, ProfileRepository.activeProfileId)
    }

    // Each repair rebuilds what was found missing and what it reads past, not every lost article
    // of the release, so an open that reaches more of the release can meet another one.
    private const val MAX_REPAIR_WAITS = 4
    private const val REPAIR_POLL_MS = 2_000L
    private const val REPAIR_LOG_TAG = "Usenet/Repair"
    private const val REPAIR_LOG_POLLS = 15
    private val repairing = MutableStateFlow<UsenetRepairProgress?>(null)

    /** The PAR2 repair playback is waiting for, while it waits; null otherwise. */
    val repairProgress: StateFlow<UsenetRepairProgress?> = repairing.asStateFlow()

    /**
     * Waits for the engine's PAR2 repair [key] to finish, reporting it in [repairProgress]. Returns
     * whether it rebuilt what was missing; false also when the engine has no such repair or stopped.
     */
    suspend fun awaitRepair(key: String): Boolean {
        try {
            repairing.value = UsenetRepairProgress.Waiting
            var unanswered = 0
            var logged = ""
            var loggedAt = 0
            var polls = 0
            while (unanswered < 3) {
                val state = UsenetPlatform.repairState(key)
                polls++
                if (state == null) unanswered++ else {
                    unanswered = 0
                    repairing.value = state
                    // Each change of step or stage, its end, and every 30 seconds meanwhile.
                    val line = state.logLine()
                    val heading = "${state.queued} ${state.stage} ${state.step} ${state.finished}"
                    if (!logged.startsWith(heading) || polls - loggedAt >= REPAIR_LOG_POLLS) {
                        InAppLogger.info(REPAIR_LOG_TAG, line)
                        logged = "$heading $line"
                        loggedAt = polls
                    }
                    if (state.finished) return state.ok
                }
                delay(REPAIR_POLL_MS)
            }
            InAppLogger.warn(REPAIR_LOG_TAG, "the engine no longer answers for the repair")
            return false
        } finally {
            repairing.value = null
        }
    }

    /** Whether the engine named a PAR2 repair for the session playing [url]. */
    fun hasRepair(url: String?): Boolean =
        url != null && UsenetPlatform.isEngineUrl(url) && UsenetPlatform.repairKey(url) != null

    /** The key of the PAR2 repair the session playing [url] would wait for, while that repair runs. */
    suspend fun unfinishedRepair(url: String?): String? {
        if (url == null || !UsenetPlatform.isEngineUrl(url)) return null
        val key = UsenetPlatform.repairKey(url) ?: return null
        return UsenetPlatform.repairState(key)?.takeIf { !it.finished }?.let { key }
    }

    /** What to show while playback waits for [progress]. */
    suspend fun repairMessage(progress: UsenetRepairProgress): String {
        val percent = ((progress.fraction ?: 0f) * 100).toInt().toString()
        val message = when {
            progress.queued -> getString(Res.string.usenet_repair_queued)
            progress.stage == "checking" -> getString(Res.string.usenet_repair_checking, percent)
            progress.stage == "recovery" -> getString(Res.string.usenet_repair_recovery, percent)
            progress.stage == "reading" -> getString(Res.string.usenet_repair_reading, percent)
            else -> getString(Res.string.usenet_repair_rebuilding, percent)
        }
        // What has come down so far, so a slow stage visibly moves.
        return if (progress.queued || progress.read <= 0) message else "$message · ${megabytes(progress.read)}"
    }

    private fun megabytes(bytes: Long): String {
        val tenths = (bytes * 10 + (1 shl 19)) / (1 shl 20)
        return "${tenths / 10}.${tenths % 10} MB"
    }

    /** Ends the session of [url] when the player that played it goes away. */
    fun release(url: String?) {
        if (UsenetPlatform.isEngineUrl(url)) UsenetPlatform.release(url)
    }

    fun isEngineUrl(url: String?): Boolean = UsenetPlatform.isEngineUrl(url)

    /**
     * Auto-play counts built-in Usenet among the installed addons, so Allowed addons and the
     * installed-addons scope apply to it as to them: its name while it searches, else none.
     */
    fun autoPlayAddonNames(): Set<String> =
        if (UsenetRepository.isSupported && UsenetRepository.sources().ready) setOf(BUILT_IN_USENET_GROUP_NAME) else emptySet()

    /**
     * Keeps the built-in release [listed] for Reuse Last Link under [contentKey]: its NZB without
     * the indexer key, never the engine link, which ends with its session. Addon releases are not
     * kept, since their providers come from the addon.
     */
    fun rememberForReuse(contentKey: String, listed: StreamItem, contentLanguage: String?) {
        if (!UsenetRepository.isSupported || !isBuiltInUsenetGroup(listed.addonId)) return
        val nzbUrl = listed.nzbUrl?.takeIf { it.isNotBlank() } ?: return
        StreamLinkCacheRepository.save(
            contentKey = contentKey,
            url = "",
            streamName = listed.streamLabel,
            addonName = listed.addonName,
            addonId = listed.addonId,
            videoSize = listed.behaviorHints.videoSize,
            bingeGroup = listed.behaviorHints.bingeGroup,
            contentLanguage = contentLanguage,
            nzbUrl = UsenetKeptLinks.withoutApiKeys(nzbUrl, UsenetRepository.sources()),
            releaseTitle = listed.title,
            publishedAt = listed.publishedAt,
            usenetSeason = listed.usenetSeason,
            usenetEpisode = listed.usenetEpisode,
        )
    }

    /** The release [cached] keeps, ready to open with today's sources; null when it cannot or failed since. */
    fun restoreForReuse(cached: CachedStreamLink, series: Boolean): StreamItem? {
        if (!UsenetRepository.isSupported) return null
        val nzbUrl = cached.nzbUrl?.takeIf { it.isNotBlank() } ?: return null
        return UsenetPlatform.restoredStream(nzbUrl, cached.streamName, cached.releaseTitle, cached.videoSize, cached.publishedAt, series)
            // Its file in a pack is picked by the numbering it was searched by, as when it was listed.
            ?.copy(usenetSeason = cached.usenetSeason, usenetEpisode = cached.usenetEpisode)
    }

    /**
     * With prefetching on, opens the first Usenet release of [streams] that is not marked
     * unavailable, so its Play starts from an open session. [owner] is the screen showing them.
     */
    fun prefetchFirst(owner: Any, streams: List<StreamItem>, season: Int?, episode: Int?) {
        if (!UsenetRepository.isSupported || !UsenetRepository.engineSettings().prefetchResults) return
        val first = streams.firstOrNull { it.needsUsenetPreparation && !isMarkedUnavailable(it) } ?: return
        UsenetPlatform.prefetch(owner, first, season, episode, ProfileRepository.activeProfileId)
    }

    /** The screen [owner] closed or chose something else: its prefetched session is not needed. */
    fun cancelPrefetch(owner: Any) {
        if (UsenetRepository.isSupported) UsenetPlatform.cancelPrefetch(owner)
    }

    private var firstFrameUrl: String? = null

    /** Playback of [url] started; each engine URL is reported once. */
    fun onFirstFrame(url: String?) {
        if (url == null || url == firstFrameUrl || !UsenetPlatform.isEngineUrl(url)) return
        firstFrameUrl = url
        UsenetPlatform.onFirstFrame(url)
    }

    private var failedForGoodUrl: String? = null

    /** The player reached startup step [name], such as "prepare", with [url]; ignored for other links. */
    fun markStartup(url: String?, name: String) {
        if (url != null && UsenetPlatform.isEngineUrl(url)) UsenetPlatform.markStartup(url, name)
    }

    /** A measured startup [value] in milliseconds for [url], such as the video decoder setup. */
    fun markStartupValue(url: String?, name: String, value: Long) {
        if (url != null && UsenetPlatform.isEngineUrl(url)) UsenetPlatform.markStartupValue(url, name, value)
    }

    /** The last startup's timings as JSON, for the diagnostics page; empty until one was measured. */
    val lastStartupReport: StateFlow<String> get() = UsenetPlatform.lastStartupReport

    fun onPlaybackFailure(url: String?, failure: String?) {
        // Waiting for a PAR2 repair is no failure: playback goes on once it is done.
        if (failure == UsenetRepairs.REPAIRING) return
        if (failure != null) failedForGoodUrl = url
        UsenetPlatform.onPlaybackFailure(url, failure)
    }

    /** The engine gave up on [url] and said why, so playing it again cannot help. */
    fun failedForGood(url: String?): Boolean = url != null && url == failedForGoodUrl

    /**
     * Automatic fallback for [selected], over the Usenet releases after it in [shown], the order
     * the user sees. It does nothing unless Automatic Usenet fallback is on.
     */
    internal suspend fun fallbackSession(selected: StreamItem, shown: List<StreamItem>): UsenetFallbackSession {
        val settings = UsenetRepository.engineSettings()
        return UsenetFallbackSession(
            selected = selected,
            orderedStreams = shown,
            maxAttempts = settings.fallbackMaxAttempts,
            isEnabled = { UsenetRepository.isSupported && UsenetRepository.engineSettings().fallbackEnabled },
            isUnplayable = ::isMarkedUnavailable,
            messages = fallbackMessages(),
        )
    }

    /**
     * Opens [stream], and when it fails, the following releases of [session] until one opens.
     * [onNextAttempt] receives the message to show before each following release. The opened
     * stream's session is handed to the player, so a release that fails there falls back too.
     * Throws when nothing opened, with the message to show.
     */
    internal suspend fun prepareWithFallback(
        session: UsenetFallbackSession,
        stream: StreamItem,
        season: Int?,
        episode: Int?,
        onNextAttempt: suspend (String) -> Unit,
    ): StreamItem {
        val prepared = try {
            session.prepareCandidate(stream) { prepare(stream, season, episode) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!session.canAdvance) throw error
            session.resolveNext { candidate, attempt ->
                onNextAttempt(nextReleaseMessage(attempt, session.lastFailureReason))
                prepare(candidate, season, episode)
            } ?: throw UsenetFallbackExhaustedException(exhaustedMessage(session))
        }
        session.resolved(prepared)
        UsenetFallbackHandoff.put(prepared.playableDirectUrl, session)
        return prepared
    }

    /** The fallback session the stream screen handed over with the engine URL [url], if any. */
    internal fun takeFallback(url: String?): UsenetFallbackSession? = UsenetFallbackHandoff.take(url)

    /** "Articles missing. Trying next release (attempt 2)...", without the reason when none is known. */
    suspend fun nextReleaseMessage(attempt: Int, reason: String?): String =
        if (reason.isNullOrBlank()) getString(Res.string.usenet_trying_next, attempt.toString())
        else getString(Res.string.usenet_trying_next_reason, reason.trimEnd('.', ' '), attempt.toString())

    /** No release of [session] opened: say so, with why the last one failed, else [otherwise]. */
    internal suspend fun exhaustedMessage(session: UsenetFallbackSession, otherwise: String? = null): String {
        val last = session.lastFailure?.let { failureMessage(it) }
            ?: getString(Res.string.usenet_preparation_budget_exhausted).takeIf { session.budgetExhausted }
            ?: otherwise
        return listOfNotNull(getString(Res.string.usenet_fallback_exhausted), last).joinToString("\n")
    }

    private suspend fun fallbackMessages() = UsenetFallbackMessages(
        budgetExhausted = getString(Res.string.usenet_preparation_budget_exhausted),
        timedOut = getString(Res.string.usenet_preparation_timed_out),
        playbackFailed = getString(Res.string.usenet_reason_playback_failed),
        tookTooLong = getString(Res.string.usenet_reason_timed_out),
        reasons = mapOf(
            "missing-article" to getString(Res.string.usenet_reason_missing_article),
            "hole-limit" to getString(Res.string.usenet_reason_hole_limit),
            "invalid-article" to getString(Res.string.usenet_reason_invalid_article),
            "provider-authentication" to getString(Res.string.usenet_reason_provider_authentication),
            "provider-quota" to getString(Res.string.usenet_reason_provider_quota),
            "provider" to getString(Res.string.usenet_reason_provider),
            "blank-content" to getString(Res.string.usenet_reason_blank_content),
        ),
    )

    /** A release whose articles were found missing or damaged with the current providers. */
    fun isMarkedUnavailable(stream: StreamItem): Boolean =
        stream.isUsenet && stream.badges.any { it.name == USENET_BADGE_UNAVAILABLE && it.isLabelBadge() }

    /** The failure kind the engine sent with a stream response (X-Usenet-Failure), if any. */
    fun failureKind(responseHeaders: Map<*, List<String>?>): String? =
        responseHeaders.entries.firstOrNull { (it.key as? String)?.equals("X-Usenet-Failure", ignoreCase = true) == true }
            ?.value?.firstOrNull { it.isNotBlank() }?.trim()

    /** Plain advice for an engine failure kind; null for other failures. */
    suspend fun failureExplanationText(kind: String?): String? = failureExplanation(kind)?.let { getString(it) }

    /** What to tell the user about a failed open; engine verdicts read as plain advice. */
    suspend fun failureMessage(error: Throwable): String {
        if (error is UsenetFallbackExhaustedException) return error.message.orEmpty()
        val failure = (error as? UsenetPlaybackException)?.failure
        failureExplanation(failure)?.let { return getString(it) }
        return getString(Res.string.usenet_failed, error.message.orEmpty().ifBlank { error::class.simpleName.orEmpty() })
    }

    private fun failureExplanation(kind: String?) = when (kind) {
        "missing-article", "hole-limit" -> Res.string.usenet_error_missing_parts
        "invalid-article" -> Res.string.usenet_error_damaged_parts
        "provider-authentication" -> Res.string.usenet_error_provider_login
        "provider-quota" -> Res.string.usenet_error_provider_quota
        "blank-content" -> Res.string.usenet_error_empty_release
        else -> null
    }
}

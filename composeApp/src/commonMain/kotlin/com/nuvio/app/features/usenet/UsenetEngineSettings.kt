package com.nuvio.app.features.usenet

import com.nuvio.app.core.network.AppUserAgentRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Device-local engine tuning; never contains provider credentials or NZB URLs. The indexer
 * proxy may carry a login, so storage keeps it encrypted, apart from the rest.
 */
@Serializable
data class UsenetConfiguration(
    val profile: String = PROFILE_BALANCED,
    val readAhead: Int = 0,
    val maxConnections: Int = 0,
    val prewarmOnLaunch: Boolean = false,
    val fastMkvStartup: Boolean = true,
    val fastNzbFetch: Boolean = true,
    val prefetchResults: Boolean = false,
    val cacheNzb: Boolean = true,
    val allowPrivateNetwork: Boolean = false,
    val holeFilling: Boolean = false,
    val maxMissingArticles: Int = 5,
    val maxConsecutiveMissing: Int = 2,
    /** Blank means the app-wide User-Agent, else [NUVIO_USER_AGENT]; only a User-Agent the user chose is stored. */
    val searchUserAgent: String = "",
    /** Blank means the app-wide User-Agent, else [NUVIO_USER_AGENT]; independent of the search User-Agent. */
    val downloadUserAgent: String = "",
    /** When a Usenet release fails to open or play, try the following Usenet releases. */
    val fallbackEnabled: Boolean = false,
    /** How many following releases automatic fallback tries for one selection. */
    val fallbackMaxAttempts: Int = 5,
    /** Blank for none; otherwise an [IndexerProxy] URL for indexer searches and NZB downloads. */
    val indexerProxy: String = "",
    /** Ask the engine to rebuild a release's missing articles from its PAR2 files, and keep them. */
    val par2Repair: Boolean = false,
    /** Look releases up on RemuxDB for what their files hold. */
    val remuxDb: Boolean = true,
    /** Blank for [RemuxDb.DEFAULT_URL]; otherwise an http(s) RemuxDB server. */
    val remuxDbUrl: String = "",
    /** A proxy is stored but could not be decrypted; indexer traffic waits until it is set again. */
    @Transient val proxyUnreadable: Boolean = false,
) {
    /** The proxy indexer traffic must use, or null to connect directly. */
    val proxy: IndexerProxy? get() = IndexerProxy.parse(indexerProxy)

    /** Sent by built-in indexer searches, capability checks and connection tests. */
    val searchAgent: String get() = searchUserAgent.trim().ifEmpty { AppUserAgentRepository.orDefault(NUVIO_USER_AGENT) }

    /** Sent by NZB downloads, unless an addon supplies its own User-Agent. */
    val downloadAgent: String get() = downloadUserAgent.trim().ifEmpty { AppUserAgentRepository.orDefault(NUVIO_USER_AGENT) }

    /** Within the ranges the engine accepts; saving Nuvio's own User-Agent keeps the automatic one. */
    fun sanitized(): UsenetConfiguration {
        fun customAgent(agent: String) = agent.trim().takeUnless { it == NUVIO_USER_AGENT }
            ?.takeIf(::isValidUserAgent).orEmpty()
        val missing = maxMissingArticles.coerceIn(1, 50)
        return copy(
            profile = profile.takeIf { it in PROFILES } ?: PROFILE_BALANCED,
            readAhead = readAhead.coerceIn(0, 512),
            maxConnections = maxConnections.coerceIn(0, 4096),
            maxMissingArticles = missing,
            maxConsecutiveMissing = maxConsecutiveMissing.coerceIn(1, minOf(10, missing)),
            searchUserAgent = customAgent(searchUserAgent),
            downloadUserAgent = customAgent(downloadUserAgent),
            fallbackMaxAttempts = fallbackMaxAttempts.coerceIn(1, 50),
            indexerProxy = IndexerProxy.parse(indexerProxy)?.url().orEmpty(),
            remuxDbUrl = remuxDbUrl.trim().trimEnd('/').takeIf(::isValidRemuxDbUrl)
                ?.takeUnless { it == RemuxDb.DEFAULT_URL }.orEmpty(),
            // Setting a proxy, or clearing it, replaces the one that could not be read.
            proxyUnreadable = proxyUnreadable && indexerProxy.isBlank(),
        )
    }

    companion object {
        const val PROFILE_LOW_MEMORY = "low-memory"
        const val PROFILE_BALANCED = "balanced"
        const val PROFILE_THROUGHPUT = "throughput"
        val PROFILES = listOf(PROFILE_LOW_MEMORY, PROFILE_BALANCED, PROFILE_THROUGHPUT)
    }
}

/** A RemuxDB server: blank for the default, else an http(s) URL with no query or fragment. */
internal fun isValidRemuxDbUrl(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return true
    if (trimmed.length > 512 || trimmed.any { it.isWhitespace() } || '?' in trimmed || '#' in trimmed) return false
    val scheme = trimmed.substringBefore("://", "").lowercase()
    val authority = trimmed.substringAfter("://", "").substringBefore('/').substringAfterLast('@')
    val host = if (authority.startsWith("[")) authority.substringBefore(']').removePrefix("[") else authority.substringBefore(':')
    return scheme in setOf("http", "https") && host.isNotEmpty()
}

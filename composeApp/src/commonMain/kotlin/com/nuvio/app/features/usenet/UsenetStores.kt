package com.nuvio.app.features.usenet

import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.json.Json

/*
 * Storage for platforms that keep secrets in a system store (the iOS Keychain) and the rest in
 * plain preferences (the user defaults). Android keeps its own: SharedPreferences, with the
 * sources sealed under the Android keystore.
 */

/** Plain strings under names, in one preferences file of their own. */
internal interface UsenetPreferences {
    fun get(key: String): String?
    /** Throws when the value could not be written. */
    fun put(key: String, value: String)
    fun remove(key: String)
    fun clear()
}

/** Secrets under names, in a store only this app on this device can read. */
internal interface UsenetSecretStore {
    /** Null when there is none; throws when the store cannot be read. */
    fun get(key: String): String?
    /** Throws when the value could not be stored. */
    fun put(key: String, value: String)
    fun remove(key: String)
    fun clear()
}

/** Profile-local sources, in the secret store. Never part of profile or cloud sync. */
internal class SecretUsenetSourceStorage(private val store: UsenetSecretStore) {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    // Screens read the sources on the main thread: each profile is read once.
    private val read = HashMap<Int, UsenetSourceConfiguration>()

    fun read(profileId: Int): UsenetSourceConfiguration = synchronized(lock) {
        read[profileId]?.let { return@synchronized it }
        val stored = store.get(key(profileId)) ?: return@synchronized UsenetSourceConfiguration()
        // Do not silently overwrite credentials if the store returns something unreadable.
        json.decodeFromString(UsenetSourceConfiguration.serializer(), stored).also { read[profileId] = it }
    }

    fun update(profileId: Int, value: UsenetSourceConfiguration) = synchronized(lock) {
        value.validate()
        store.put(key(profileId), json.encodeToString(UsenetSourceConfiguration.serializer(), value))
        read[profileId] = value
    }

    fun removeProfile(profileId: Int) = synchronized(lock) {
        // Dropped first: a failed removal must not leave removed credentials readable here.
        read.remove(profileId)
        store.remove(key(profileId))
    }

    fun clear() = synchronized(lock) {
        read.clear()
        store.clear()
    }

    private fun key(profileId: Int) = "profile_$profileId"
}

/**
 * Device-local engine tuning, shared by profiles; never holds NZB URLs. The indexer proxy,
 * which may carry a login, is kept apart in the secret store like the sources' credentials.
 */
internal class SecretUsenetEngineSettingsStorage(
    private val preferences: UsenetPreferences,
    private val secrets: UsenetSecretStore,
) {
    private val lock = SynchronizedObject()
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cached: UsenetConfiguration? = null

    // Read on every search and session: read once.
    fun read(): UsenetConfiguration = cached ?: synchronized(lock) {
        cached ?: run {
            val settings = preferences.get(KEY)
                ?.let { runCatching { json.decodeFromString(UsenetConfiguration.serializer(), it) }.getOrNull() }
                ?: UsenetConfiguration()
            // A proxy that can no longer be read must not quietly turn into a direct connection:
            // indexer traffic stops until it is set again.
            val stored = preferences.get(PROXY_SET) != null
            val proxy = if (stored) runCatching { secrets.get(PROXY_KEY) }.getOrNull() else null
            settings.copy(indexerProxy = proxy.orEmpty(), proxyUnreadable = stored && proxy == null)
                .sanitized().also { cached = it }
        }
    }

    fun update(value: UsenetConfiguration) = synchronized(lock) {
        val clean = value.sanitized()
        // Another setting changed while the stored proxy is unreadable: it stays, and so does the stop.
        if (!clean.proxyUnreadable) {
            if (clean.indexerProxy.isEmpty()) {
                secrets.remove(PROXY_KEY)
                preferences.remove(PROXY_SET)
            } else {
                secrets.put(PROXY_KEY, clean.indexerProxy)
                preferences.put(PROXY_SET, "1")
            }
        }
        preferences.put(KEY, json.encodeToString(UsenetConfiguration.serializer(), clean.copy(indexerProxy = "")))
        cached = clean
    }

    fun clear() = synchronized(lock) {
        cached = null
        preferences.clear()
        secrets.remove(PROXY_KEY)
    }

    private companion object {
        const val KEY = "configuration"
        const val PROXY_KEY = "indexer_proxy"
        /** Set while a proxy is stored: a missing secret then means it could not be read. */
        const val PROXY_SET = "indexer_proxy_set"
    }
}

/** [NewznabIndexerStates]' storage in plain preferences: it holds no credentials. */
internal class PreferencesNewznabStateStorage(private val preferences: UsenetPreferences) : NewznabStateStorage {
    override fun load(): String? = preferences.get(KEY)
    override fun save(value: String) = preferences.put(KEY, value)
    @Volatile override var generation = 0
        private set

    fun clear() {
        preferences.clear()
        generation += 1
    }

    private companion object { const val KEY = "indexers" }
}

/** [UnplayableReleases]' storage in plain preferences: it holds hashes only. */
internal class PreferencesUnplayableReleaseStorage(private val preferences: UsenetPreferences) : UnplayableReleaseStorage {
    override fun load(): String? = preferences.get(KEY)
    override fun save(value: String) = preferences.put(KEY, value)
    @Volatile override var generation = 0
        private set

    fun clear() {
        preferences.clear()
        generation += 1
    }

    private companion object { const val KEY = "releases" }
}

/** [UsenetSourceStats]' storage in plain preferences: counts by source id only. */
internal class PreferencesUsenetStatsStorage(private val preferences: UsenetPreferences) : UsenetStatsStorage {
    override fun load(): String? = preferences.get(KEY)
    override fun save(value: String) = preferences.put(KEY, value)
    override fun clear() = preferences.remove(KEY)
    override fun loadPreference(name: String): String? = preferences.get(name)
    override fun savePreference(name: String, value: String) = preferences.put(name, value)
    @Volatile override var generation = 0
        private set

    /** An account reset: the counts and the chosen filters go. */
    fun clearAll() {
        preferences.clear()
        generation += 1
    }

    private companion object { const val KEY = "stats" }
}

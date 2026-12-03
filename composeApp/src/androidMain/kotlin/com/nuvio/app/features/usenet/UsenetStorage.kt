package com.nuvio.app.features.usenet

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json

/** Profile-local sources. Keystore ciphertext is never part of profile or cloud sync. */
internal class UsenetSourceStorage(context: Context) {
    private val preferences = context.getSharedPreferences("usenet_sources", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    // Decrypting takes a keystore round trip and screens read the sources on the main thread:
    // each profile is decrypted once, and every later read is this copy.
    private val decrypted = HashMap<Int, UsenetSourceConfiguration>()

    @Synchronized
    fun read(profileId: Int): UsenetSourceConfiguration {
        decrypted[profileId]?.let { return it }
        val encrypted = preferences.getString(key(profileId), null) ?: return UsenetSourceConfiguration()
        // Do not silently overwrite credentials if the device keystore becomes unavailable.
        return json.decodeFromString<UsenetSourceConfiguration>(UsenetKeystore.open(encrypted, key(profileId)))
            .also { decrypted[profileId] = it }
    }

    @Synchronized
    fun update(profileId: Int, value: UsenetSourceConfiguration) {
        value.validate()
        val sealed = UsenetKeystore.seal(json.encodeToString(UsenetSourceConfiguration.serializer(), value), key(profileId))
        check(preferences.edit().putString(key(profileId), sealed).commit()) {
            "Could not save Usenet sources"
        }
        decrypted[profileId] = value
    }

    @Synchronized
    fun removeProfile(profileId: Int) {
        // Dropped first: a failed write must not leave removed credentials readable.
        decrypted.remove(profileId)
        preferences.edit().remove(key(profileId)).commit()
    }

    @Synchronized
    fun clear() {
        decrypted.clear()
        preferences.edit().clear().commit()
    }

    private fun key(profileId: Int) = "profile_$profileId"
}

/** AES-GCM under a key that never leaves the Android keystore; [context] is bound as associated data. */
internal object UsenetKeystore {
    private const val KEY_ALIAS = "nuvio_usenet_sources_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun seal(plain: String, context: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD(context.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    fun open(sealed: String, context: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD(context.toByteArray())
        return cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
    }

    @Synchronized
    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }
}

/**
 * Device-local engine tuning, shared by profiles; never holds NZB URLs. The indexer proxy,
 * which may carry a login, is kept apart under the keystore like the sources' credentials.
 */
internal class UsenetEngineSettingsStorage(context: Context) {
    private val preferences = context.getSharedPreferences("usenet_performance", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cached: UsenetConfiguration? = null

    // Read on every search and session: decrypted once.
    @Synchronized
    fun read(): UsenetConfiguration = cached ?: run {
        val settings = preferences.getString(KEY, null)
            ?.let { runCatching { json.decodeFromString(UsenetConfiguration.serializer(), it) }.getOrNull() }
            ?: UsenetConfiguration()
        // A proxy that can no longer be read (the keystore lost its key) must not quietly
        // turn into a direct connection: indexer traffic stops until it is set again.
        val stored = preferences.getString(PROXY_KEY, null)
        val proxy = stored?.let { runCatching { UsenetKeystore.open(it, PROXY_KEY) }.getOrNull() }
        settings.copy(indexerProxy = proxy.orEmpty(), proxyUnreadable = stored != null && proxy == null)
            .sanitized().also { cached = it }
    }

    @Synchronized
    fun update(value: UsenetConfiguration) {
        val clean = value.sanitized()
        val editor = preferences.edit()
            .putString(KEY, json.encodeToString(UsenetConfiguration.serializer(), clean.copy(indexerProxy = "")))
        // Another setting changed while the stored proxy is unreadable: it stays, and so does the stop.
        if (!clean.proxyUnreadable) {
            if (clean.indexerProxy.isEmpty()) editor.remove(PROXY_KEY)
            else editor.putString(PROXY_KEY, UsenetKeystore.seal(clean.indexerProxy, PROXY_KEY))
        }
        check(editor.commit()) { "Could not save Usenet settings" }
        cached = clean
    }

    @Synchronized
    fun clear() {
        cached = null
        preferences.edit().clear().commit()
    }

    private companion object {
        const val KEY = "configuration"
        const val PROXY_KEY = "indexer_proxy"
    }
}

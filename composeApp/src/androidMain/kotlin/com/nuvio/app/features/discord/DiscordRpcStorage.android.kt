package com.nuvio.app.features.discord

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal actual object DiscordRpcStorage {
    private const val preferencesName = "nuvio_discord_rpc"
    private const val settingsKey = "settings_payload"
    private const val userKey = "user_payload"
    private const val credentialsKey = "oauth_credentials"
    private const val pendingLoginKey = "oauth_pending_login"
    private const val legacyTokenKey = "token"
    private const val keyAlias = "com.nuvio.media.discord.token.v1"

    private var preferences: SharedPreferences? = null
    private val lock = Any()

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun loadSettingsPayload(): String? =
        preferences?.getString(settingsKey, null)

    actual fun saveSettingsPayload(payload: String) {
        preferences
            ?.edit()
            ?.putString(settingsKey, payload)
            ?.apply()
    }

    actual fun loadUserPayload(): String? =
        preferences?.getString(userKey, null)

    actual fun saveUserPayload(payload: String?) {
        val editor = preferences?.edit() ?: return
        if (payload == null) editor.remove(userKey) else editor.putString(userKey, payload)
        editor.apply()
    }

    actual fun loadCredentialsPayload(): String? = loadSecret(credentialsKey)

    actual fun saveCredentialsPayload(payload: String?) = saveSecret(credentialsKey, payload)

    actual fun loadPendingLoginPayload(): String? = loadSecret(pendingLoginKey)

    actual fun savePendingLoginPayload(payload: String?) = saveSecret(pendingLoginKey, payload)

    actual fun removeLegacyToken(): Boolean {
        val prefs = preferences ?: return false
        if (!prefs.contains(legacyTokenKey)) return false
        prefs.edit().remove(legacyTokenKey).commit()
        return true
    }

    private fun loadSecret(key: String): String? = synchronized(lock) {
        val prefs = preferences ?: return@synchronized null
        val value = prefs.getString(key, null) ?: return@synchronized null
        try {
            val parts = value.split('.', limit = 2)
            require(parts.size == 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
            cipher.updateAAD("$keyAlias:$key".toByteArray(Charsets.UTF_8))
            cipher.doFinal(decode(parts[1])).toString(Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(key).commit()
            null
        }
    }

    private fun saveSecret(key: String, value: String?) {
        synchronized(lock) {
            val prefs = preferences ?: return
            val editor = prefs.edit()
            if (value.isNullOrBlank()) {
                editor.remove(key)
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey())
                cipher.updateAAD("$keyAlias:$key".toByteArray(Charsets.UTF_8))
                val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
                editor.putString(key, "${encode(cipher.iv)}.${encode(encrypted)}")
            }
            editor.commit()
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private fun encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
}

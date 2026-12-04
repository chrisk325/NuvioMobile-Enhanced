@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.usenet

import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.NSUserDefaults
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * Plain strings in the app's user defaults, under "[prefix]." so each store is cleared apart.
 * Never credentials: those are in [KeychainUsenetSecretStore].
 */
internal class UserDefaultsUsenetPreferences(private val prefix: String) : UsenetPreferences {
    private val defaults: NSUserDefaults get() = NSUserDefaults.standardUserDefaults

    private fun name(key: String) = "$prefix.$key"

    override fun get(key: String): String? = defaults.stringForKey(name(key))

    override fun put(key: String, value: String) = defaults.setObject(value, forKey = name(key))

    override fun remove(key: String) = defaults.removeObjectForKey(name(key))

    override fun clear() {
        val start = "$prefix."
        defaults.dictionaryRepresentation().keys
            .mapNotNull { it as? String }
            .filter { it.startsWith(start) }
            .forEach { defaults.removeObjectForKey(it) }
    }
}

/**
 * Secrets in the Keychain as generic passwords of [service], readable on this device only and
 * only after its first unlock: never in a backup restored to another device.
 */
internal class KeychainUsenetSecretStore(private val service: String) : UsenetSecretStore {

    override fun get(key: String): String? = query(key) { query ->
        CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
        memScoped {
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status == errSecItemNotFound) return@memScoped null
            check(status == errSecSuccess) { "Unable to read Usenet credentials (OSStatus $status)" }
            val data: CFDataRef = result.value?.reinterpret() ?: return@memScoped null
            try {
                val length = CFDataGetLength(data).toInt()
                if (length == 0) return@memScoped ""
                val bytes = CFDataGetBytePtr(data) ?: error("Unable to read Usenet credentials")
                ByteArray(length) { bytes[it].toByte() }.decodeToString()
            } finally {
                CFRelease(data)
            }
        }
    }

    override fun put(key: String, value: String) = query(key) { query ->
        val bytes = value.encodeToByteArray().toUByteArray()
        // An empty value is stored as one: refTo needs an element, and the length says 0.
        val data = (if (bytes.isEmpty()) CFDataCreate(null, null, 0L) else CFDataCreate(null, bytes.refTo(0), bytes.size.toLong()))
            ?: error("Unable to encode Usenet credentials")
        val attributes = dictionary()
        try {
            CFDictionarySetValue(attributes, kSecValueData, data)
            val update = SecItemUpdate(query, attributes)
            if (update == errSecItemNotFound) {
                CFDictionarySetValue(query, kSecValueData, data)
                CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                val added = SecItemAdd(query, null)
                check(added == errSecSuccess) { "Unable to save Usenet credentials (OSStatus $added)" }
            } else {
                check(update == errSecSuccess) { "Unable to update Usenet credentials (OSStatus $update)" }
            }
        } finally {
            CFRelease(attributes)
            CFRelease(data)
        }
    }

    override fun remove(key: String) = query(key) { checkDelete(SecItemDelete(it)) }

    override fun clear() = query(null) { checkDelete(SecItemDelete(it)) }

    private fun checkDelete(status: Int) {
        check(status == errSecSuccess || status == errSecItemNotFound) { "Unable to remove Usenet credentials (OSStatus $status)" }
    }

    private fun dictionary(): CFMutableDictionaryRef =
        CFDictionaryCreateMutable(null, 0L, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
            ?: error("Unable to create credential query")

    private inline fun <T> query(key: String?, block: (CFMutableDictionaryRef) -> T): T {
        val serviceName = CFStringCreateWithCString(null, service, kCFStringEncodingUTF8)
            ?: error("Unable to encode credential service")
        val account = key?.let { CFStringCreateWithCString(null, it, kCFStringEncodingUTF8) ?: error("Unable to encode credential name") }
        val query = dictionary()
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, serviceName)
            account?.let { CFDictionarySetValue(query, kSecAttrAccount, it) }
            return block(query)
        } finally {
            CFRelease(query)
            account?.let { CFRelease(it) }
            CFRelease(serviceName)
        }
    }
}

/**
 * The last Usenet startup's timings, kept on this device for the diagnostics page: elapsed marks
 * and the engine's own report, in NuvioTV's format. No link, release name or provider detail.
 */
internal object UsenetStartupReports {
    private val lock = SynchronizedObject()
    private val preferences = UserDefaultsUsenetPreferences("usenet_startup_diagnostics")
    private const val KEY = "lastReport"
    private val state = MutableStateFlow(preferences.get(KEY).orEmpty())
    val latest: StateFlow<String> = state.asStateFlow()

    fun save(report: String) = synchronized(lock) {
        state.value = report
        preferences.put(KEY, report)
    }

    fun clear() = synchronized(lock) {
        state.value = ""
        preferences.remove(KEY)
    }
}

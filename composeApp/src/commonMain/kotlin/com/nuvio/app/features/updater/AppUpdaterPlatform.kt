package com.nuvio.app.features.updater

expect object AppUpdaterPlatform {
    val isSupported: Boolean
    val isDebugBuild: Boolean

    fun getSupportedAbis(): List<String>

    fun getIgnoredTag(): String?

    fun setIgnoredTag(tag: String?)

    fun getUpdateChannel(): String?

    fun setUpdateChannel(channel: String)

    fun getWhatsNewCache(): String?

    fun setWhatsNewCache(payload: String?)

    fun deleteDownloadedApk(path: String)

    suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String>

    fun canRequestPackageInstalls(): Boolean

    fun openUnknownSourcesSettings()

    suspend fun installDownloadedApk(path: String): Result<Unit>

    /** Whether [optimizeInstall] can work on this device. */
    fun canOptimizeInstall(): Boolean

    /** Whether the system has compiled this install with its profile, so nothing is left to gain. */
    suspend fun isInstallOptimized(): Boolean

    /** Installs this version over itself, for the system to compile it. The app closes once that starts. */
    suspend fun optimizeInstall(): Result<Unit>
}

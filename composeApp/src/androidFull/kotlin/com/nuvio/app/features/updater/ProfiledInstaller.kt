package com.nuvio.app.features.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/**
 * Installs APKs of this app together with their ART profile, for the system to compile the app while it is
 * installed. Handed to the installer screen on its own, an APK runs uncompiled until the device next optimizes
 * its apps in the background, which it only does when idle and charging.
 */
internal object ProfiledInstaller {
    private const val TAG = "ProfiledInstaller"

    /** Install sessions accept dex metadata from Android 9. */
    private val supported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    /** Whether [reinstall] can work here: for an app that is one APK. */
    fun canReinstall(context: Context): Boolean =
        supported && context.applicationInfo.splitSourceDirs.isNullOrEmpty()

    /** Starts installing [apkFile] as an update. False if it cannot be done with a profile here. */
    fun installUpdate(context: Context, apkFile: File): Boolean {
        if (!supported) return false
        return runCatching {
            val profile = UpdateDexMetadata.extract(apkFile, Build.VERSION.SDK_INT, File(context.cacheDir, "update.dm"))
                ?: return false
            commit(context, apkFile, profile, fallback = apkFile)
        }.onFailure { Log.w(TAG, "Could not install the update with its profile", it) }.isSuccess
    }

    /**
     * Installs the version that is running over itself. An app cannot ask the system to compile it, but an install
     * that comes with a profile is compiled. The app's data stays.
     */
    fun reinstall(context: Context) {
        val apkFile = File(context.applicationInfo.sourceDir)
        val profile = checkNotNull(
            UpdateDexMetadata.extract(apkFile, Build.VERSION.SDK_INT, File(context.cacheDir, "optimize.dm")),
        ) { "This build has no profile for API ${Build.VERSION.SDK_INT}" }
        // Nothing to fall back on: without the profile a second install would change nothing.
        commit(context, apkFile, profile, fallback = null)
    }

    /** Hands the APK to the system installer screen. */
    fun launchSystemInstaller(context: Context, apkFile: File) {
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(apkUri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun commit(context: Context, apkFile: File, profile: File, fallback: File?) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Sessions default to internal-only, which the system rejects for an app moved to adopted storage.
            setInstallLocation(PackageInfo.INSTALL_LOCATION_AUTO)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.write("base.apk", apkFile)
                session.write("base.dm", profile)
                session.commit(AppInstallResultReceiver.sender(context, sessionId, fallback))
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        } finally {
            profile.delete()
        }
    }

    private fun PackageInstaller.Session.write(name: String, file: File) {
        file.inputStream().use { input ->
            openWrite(name, 0, file.length()).use { output ->
                input.copyTo(output)
                fsync(output)
            }
        }
    }
}

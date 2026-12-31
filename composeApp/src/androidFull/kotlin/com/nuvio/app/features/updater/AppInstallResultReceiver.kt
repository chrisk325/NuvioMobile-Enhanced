package com.nuvio.app.features.updater

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import android.widget.Toast
import java.io.File
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_advanced_optimize_failed
import org.jetbrains.compose.resources.getString

/**
 * Receives what became of an install session of [ProfiledInstaller]. The system's confirmation is shown to the
 * user, who asked for the install; an update that then fails goes to the system installer screen instead. One the
 * user declined is left alone.
 */
class AppInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val fallback = intent.getStringExtra(EXTRA_FALLBACK)?.let(::File)
        Log.i(TAG, "Install status=$status message=${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = confirmation(intent) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
                    Log.w(TAG, "Install confirmation screen unavailable", it)
                    val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
                    fail(context, fallback)
                }
            }
            else -> fail(context, fallback)
        }
    }

    private fun fail(context: Context, fallback: File?) {
        if (fallback == null) {
            val message = runBlocking { getString(Res.string.settings_advanced_optimize_failed) }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        } else if (fallback.exists()) {
            runCatching { ProfiledInstaller.launchSystemInstaller(context, fallback) }
                .onFailure { Log.w(TAG, "System installer unavailable", it) }
        }
    }

    private fun confirmation(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }

    companion object {
        private const val TAG = "AppInstallResult"
        private const val EXTRA_FALLBACK = "com.nuvio.app.updater.FALLBACK_APK"

        /** [fallback] is the APK for the system installer screen should the session fail, if there is one. */
        internal fun sender(context: Context, sessionId: Int, fallback: File?): IntentSender {
            val intent = Intent(context, AppInstallResultReceiver::class.java)
                .putExtra(EXTRA_FALLBACK, fallback?.absolutePath)
            // The installer adds the status extras, so the intent has to stay mutable.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
                .intentSender
        }
    }
}

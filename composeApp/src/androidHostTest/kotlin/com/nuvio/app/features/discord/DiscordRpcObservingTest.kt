package com.nuvio.app.features.discord

import android.app.Application
import android.os.Looper
import com.nuvio.app.features.player.PlayerSettingsStorage
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DiscordRpcObservingTest {
    /** Runs on the repository's background threads, where an exception takes the whole app down. */
    @Test
    fun watchingTheAppDoesNotCrash() {
        val context = RuntimeEnvironment.getApplication()
        PlayerSettingsStorage.initialize(context)
        DiscordRpcStorage.initialize(context)
        val crashes = CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> crashes += error }
        try {
            DiscordRpcRepository.startObserving()
            repeat(20) {
                Thread.sleep(50)
                shadowOf(Looper.getMainLooper()).idle()
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertEquals(emptyList(), crashes.toList())
    }
}

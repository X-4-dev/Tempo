package com.cappielloantonio.tempo.service

import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ExecutionException

/**
 * K7 (emulator): with the playback service unresolvable (disabled, or mid-update), building the
 * session token threw on the main thread and crashed the app. The connection fails instead, which
 * PlayerConnection says once and retries on the next ask.
 */
@RunWith(AndroidJUnit4::class)
class MediaManagerConnectTest {
    @Test
    fun aServiceThatCantBeResolvedGivesAFailedConnectionNotACrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val missing = ComponentName(context, "com.cappielloantonio.tempo.service.NoSuchService")

        val future = MediaManager.buildBrowser(context, missing)

        assertTrue(future.isDone)
        val failed = try { future.get(); false } catch (e: ExecutionException) { true }
        assertTrue(failed)
    }
}

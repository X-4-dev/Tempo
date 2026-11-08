package com.cappielloantonio.tempo.util

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.Executor

/** The download service starts at launch only for downloads still to do (code health ST-2). */
@RunWith(AndroidJUnit4::class)
class DownloadServiceStartTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val database = StandaloneDatabaseProvider(context)
    private val folder = File(context.cacheDir, "download-start-test").apply { deleteRecursively(); mkdirs() }
    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null

    @After
    fun tearDown() {
        manager?.release()
        cache?.release()
        folder.deleteRecursively()
        database.close()
    }

    private fun manager(): DownloadManager {
        cache = SimpleCache(folder, NoOpCacheEvictor(), database)
        return DownloadManager(context, database, cache!!, DefaultHttpDataSource.Factory(), Executor { }).also {
            // Held: nothing downloads in the test
            it.pauseDownloads()
            manager = it
        }
    }

    private fun stored(id: String, state: Int) {
        val request = DownloadRequest.Builder(id, Uri.parse("http://localhost/$id")).build()
        DefaultDownloadIndex(database).putDownload(Download(request, state, 0, 0, 0, Download.STOP_REASON_NONE,
            if (state == Download.STATE_FAILED) Download.FAILURE_REASON_UNKNOWN else Download.FAILURE_REASON_NONE))
    }

    private fun startsAfterReading(manager: DownloadManager): Int {
        var starts = 0
        DownloadUtil.startIfPending(manager) { starts++ }
        eventually("the manager read its downloads") {
            shadowOf(Looper.getMainLooper()).idle()
            manager.isInitialized
        }
        shadowOf(Looper.getMainLooper()).idle()
        return starts
    }

    @Test
    fun noDownloadsStartNoService() {
        assertEquals(0, startsAfterReading(manager()))
    }

    @Test
    fun onlyFinishedDownloadsStartNoService() {
        stored("done", Download.STATE_COMPLETED)
        stored("broken", Download.STATE_FAILED)
        assertEquals(0, startsAfterReading(manager()))
    }

    @Test
    fun aQueuedDownloadStartsTheServiceOnce() {
        stored("done", Download.STATE_COMPLETED)
        stored("waiting", Download.STATE_QUEUED)
        assertEquals(1, startsAfterReading(manager()))
    }

    // ---- Android 15's daily foreground limit (v1 review PB-7, BUILD-1) ------------------------------

    @Test
    fun whenTheDailyForegroundTimeRunsOutTheServiceHoldsTheDownloadsAndStops() {
        val manager = manager().also { it.resumeDownloads() }
        org.mockito.Mockito.mockStatic(DownloadUtil::class.java, org.mockito.Mockito.CALLS_REAL_METHODS).use { util ->
            util.`when`<DownloadManager> { DownloadUtil.getDownloadManager(org.mockito.ArgumentMatchers.any()) }.thenReturn(manager)
            val service = org.robolectric.Robolectric.buildService(com.cappielloantonio.tempo.service.DownloaderService::class.java).create().get()

            service.onTimeout(1, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(true, manager.downloadsPaused)
            assertEquals(true, shadowOf(service).isStoppedBySelf)
        }
        DownloadUtil.resetHoldsForTesting()
    }

    @Test
    fun downloadsHeldForTheDailyLimitRunAgainWhenTheAppIsOpened() {
        val manager = manager().also { it.resumeDownloads() }
        var started = 0
        try {
            DownloadUtil.holdForTimeout(manager)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(true, manager.downloadsPaused)

            assertEquals(true, DownloadUtil.resumeAfterTimeout(manager) { started++ })
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(false, manager.downloadsPaused)
            assertEquals(1, started)

            // Once: the next opening has nothing to resume
            assertEquals(false, DownloadUtil.resumeAfterTimeout(manager) { started++ })
            assertEquals(1, started)
        } finally {
            DownloadUtil.resetHoldsForTesting()
        }
    }

    @Test
    fun openingTheAppAfterTheDailyLimitLeavesALocationSwitchsHoldInPlace() {
        val manager = manager().also { it.resumeDownloads() }
        var started = 0
        try {
            DownloadUtil.holdUntilRestart(manager, false)
            DownloadUtil.holdForTimeout(manager)

            assertEquals(false, DownloadUtil.resumeAfterTimeout(manager) { started++ })
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(true, manager.downloadsPaused)
            assertEquals(0, started)
        } finally {
            DownloadUtil.resetHoldsForTesting()
        }
    }

    @Test
    fun switchingBackWhileHeldForTheDailyLimitKeepsThemHeld() {
        val manager = manager().also { it.resumeDownloads() }
        try {
            DownloadUtil.holdForTimeout(manager)
            DownloadUtil.holdUntilRestart(manager, true)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(true, manager.downloadsPaused)
        } finally {
            DownloadUtil.resetHoldsForTesting()
        }
    }

    // ---- A download-location switch (v1 review UTIL-2) -------------------------------------------

    @Test
    fun afterASwitchDownloadsWaitForTheRestartThatMovesTheCache() {
        // The cache stays on the old folder for the process: new downloads were written there and
        // lost on the next start
        val manager = manager().also { it.resumeDownloads() }

        DownloadUtil.holdUntilRestart(manager, false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, manager.downloadsPaused)

        // Switching back before a restart: the folder in use again, so they run
        DownloadUtil.holdUntilRestart(manager, true)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, manager.downloadsPaused)
        DownloadUtil.resetHoldsForTesting()
    }

    // Emulator, 2026-11-08: Media3's DownloadService.onCreate resumes the manager the first time the
    // service is made in a process, so a download started after a switch ran into the old folder
    @Test
    fun theDownloadServiceStartingAfterASwitchKeepsTheHold() {
        val manager = manager().also { it.resumeDownloads() }
        firstServiceInThisProcess()
        org.mockito.Mockito.mockStatic(DownloadUtil::class.java, org.mockito.Mockito.CALLS_REAL_METHODS).use { util ->
            util.`when`<DownloadManager> { DownloadUtil.getDownloadManager(org.mockito.ArgumentMatchers.any()) }.thenReturn(manager)
            try {
                DownloadUtil.holdUntilRestart(manager, false)

                org.robolectric.Robolectric.buildService(com.cappielloantonio.tempo.service.DownloaderService::class.java).create()
                shadowOf(Looper.getMainLooper()).idle()

                assertEquals(true, manager.downloadsPaused)
            } finally {
                DownloadUtil.resetHoldsForTesting()
                firstServiceInThisProcess()
            }
        }
    }

    @Test
    fun theDownloadServiceStartingAfterTheDailyLimitKeepsTheHold() {
        val manager = manager().also { it.resumeDownloads() }
        firstServiceInThisProcess()
        org.mockito.Mockito.mockStatic(DownloadUtil::class.java, org.mockito.Mockito.CALLS_REAL_METHODS).use { util ->
            util.`when`<DownloadManager> { DownloadUtil.getDownloadManager(org.mockito.ArgumentMatchers.any()) }.thenReturn(manager)
            try {
                DownloadUtil.holdForTimeout(manager)

                org.robolectric.Robolectric.buildService(com.cappielloantonio.tempo.service.DownloaderService::class.java).create()
                shadowOf(Looper.getMainLooper()).idle()

                assertEquals(true, manager.downloadsPaused)
            } finally {
                DownloadUtil.resetHoldsForTesting()
                firstServiceInThisProcess()
            }
        }
    }

    // Media3 keeps one helper per service class for the process and resumes the manager only when it
    // makes that helper: forgotten, the next create is the first again
    private fun firstServiceInThisProcess() {
        val helpers = androidx.media3.exoplayer.offline.DownloadService::class.java.getDeclaredField("downloadManagerHelpers")
        helpers.isAccessible = true
        (helpers.get(null) as MutableMap<*, *>).clear()
    }
}

package com.cappielloantonio.tempo.util

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.cappielloantonio.tempo.service.DownloaderManager
import com.cappielloantonio.tempo.testing.AppRule
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What the main thread reads from DownloadUtil while the io lane holds its lock, opening the
 * download and streaming caches at start-up (v1 review PB-8): the streaming cache setting and a
 * tracker already built answer at once, without waiting for the lock.
 */
@OptIn(markerClass = [UnstableApi::class])
class DownloadUtilLockTest {
    @get:Rule
    val app = AppRule()

    private val released = CountDownLatch(1)

    @Before
    fun setUp() = DownloadUtil.resetForTesting()

    @After
    fun tearDown() {
        released.countDown()
        DownloadUtil.resetForTesting()
    }

    /** Another thread holds DownloadUtil's lock, as the io lane does while it builds a cache, for [ms]. */
    private fun lockHeldFor(ms: Long) {
        val held = CountDownLatch(1)
        Thread {
            synchronized(DownloadUtil::class.java) {
                held.countDown()
                released.await(ms, TimeUnit.MILLISECONDS)
            }
        }.start()
        assertTrue(held.await(5, TimeUnit.SECONDS))
    }

    private fun millisFor(read: () -> Unit): Long {
        val start = System.nanoTime()
        read()
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
    }

    @Test
    fun theStreamingCacheSettingDoesntWaitForTheLock() {
        app.prefs.edit().putString("streaming_cache_size", "256").apply()
        lockHeldFor(3000)
        var on = false
        val ms = millisFor { on = DownloadUtil.isStreamingCacheOn() }
        assertTrue(on)
        assertTrue("waited $ms ms", ms < 1000)
    }

    @Test
    fun aTrackerAlreadyBuiltIsHandedOutWithoutTheLock() {
        val tracker = mock(DownloaderManager::class.java)
        DownloadUtil.setTrackerForTesting(tracker)
        lockHeldFor(3000)
        var got: DownloaderManager? = null
        val ms = millisFor { got = DownloadUtil.getDownloadTracker(null) }
        assertSame(tracker, got)
        assertSame(tracker, DownloadUtil.trackerIfBuilt())
        assertTrue("waited $ms ms", ms < 1000)
    }

    @Test
    fun noTrackerYetIsNull() {
        assertNull(DownloadUtil.trackerIfBuilt())
    }
}

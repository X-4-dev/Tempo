package com.cappielloantonio.tempo.service

import android.content.Context
import android.os.Looper
import androidx.media3.session.MediaBrowser
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.function.Function

/**
 * PERF-3 (ST-3): browsers wait for the app's first frame before connecting, so the playback
 * service isn't made before it; the futures are handed out at once and complete once connected.
 */
@RunWith(AndroidJUnit4::class)
class BrowserGateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val original = MediaManager.realConnector
    private val built = mutableListOf<SettableFuture<MediaBrowser>>()

    @Before
    fun setUp() {
        MediaManager.realConnector = Function<Context, ListenableFuture<MediaBrowser>> { SettableFuture.create<MediaBrowser>().also { built += it } }
        MediaManager.holdConnectsForTesting(true)
    }

    @After
    fun tearDown() {
        MediaManager.realConnector = original
        MediaManager.holdConnectsForTesting(false)
    }

    @Test
    fun aBrowserAskedForBeforeTheFirstFrameConnectsAfterIt() {
        val future = MediaManager.connectBrowser(context)
        assertTrue(built.isEmpty())

        MediaManager.firstFrameDrawn()

        assertEquals(1, built.size)
        val browser = mock(MediaBrowser::class.java)
        built[0].set(browser)
        assertSame(browser, future.get())
    }

    @Test
    fun afterTheFirstFrameBrowsersConnectAtOnce() {
        MediaManager.firstFrameDrawn()
        val future = MediaManager.connectBrowser(context)
        assertEquals(1, built.size)
        assertSame(built[0], future)
    }

    @Test
    fun aBrowserReleasedBeforeTheFirstFrameNeverConnects() {
        val future = MediaManager.connectBrowser(context)
        MediaBrowser.releaseFuture(future)

        MediaManager.firstFrameDrawn()

        assertTrue(built.isEmpty())
    }

    @Test
    fun aBrowserReleasedWhileConnectingCancelsTheConnection() {
        val future = MediaManager.connectBrowser(context)
        MediaManager.firstFrameDrawn()
        MediaBrowser.releaseFuture(future)
        assertTrue(built[0].isCancelled)
    }

    @Test
    fun withoutAFrameTheyConnectAfterAWhile() {
        // No activity draws (a start for the generators alone): they don't wait for good
        val future = MediaManager.connectBrowser(context)
        assertFalse(future.isDone)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MediaManager.CONNECT_WAIT_MS))
        assertEquals(1, built.size)
    }
}

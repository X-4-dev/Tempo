package com.cappielloantonio.tempo.ui.activity.base

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/**
 * UI-4: one browser per activity, shared by its screens, released when the activity stops; a
 * screen's listeners come off it when the screen stops.
 */
@RunWith(AndroidJUnit4::class)
class PlayerConnectionTest {
    private lateinit var media: MockedStatic<MediaManager>
    private val connected = mutableListOf<SettableFuture<MediaBrowser>>()

    @Before
    fun setUp() {
        media = mockStatic(MediaManager::class.java)
        media.`when`<ListenableFuture<MediaBrowser>> { MediaManager.connectBrowser(any()) }
            .thenAnswer { SettableFuture.create<MediaBrowser>().also { connected += it } }
    }

    @After
    fun tearDown() {
        media.close()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** A lifecycle the test moves by hand, standing in for a screen. */
    private class Screen : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun everyScreenOfAStartedActivityGetsTheSameBrowser() {
        val activity = Robolectric.buildActivity(ThemedActivity::class.java).setup().get()

        val first = PlayerConnection.of(activity).browser()
        val second = PlayerConnection.of(activity).browser()

        assertSame(first, second)
        assertEquals(1, connected.size)
        media.verify { MediaManager.browserOpened(first) }
    }

    @Test
    fun stoppingTheActivityReleasesItsBrowserAndStartingAgainConnectsANewOne() {
        val controller = Robolectric.buildActivity(ThemedActivity::class.java).setup()
        val before = PlayerConnection.of(controller.get()).browser()

        controller.pause().stop()
        media.verify { MediaManager.release(before) }
        media.verify { MediaManager.browserClosed(before) }

        controller.start()
        val after = PlayerConnection.of(controller.get()).browser()
        assertNotSame(before, after)
        assertEquals(2, connected.size)
    }

    @Test
    fun aDestroyedActivityIsForgotten() {
        val controller = Robolectric.buildActivity(ThemedActivity::class.java).setup()
        PlayerConnection.of(controller.get()).browser()
        val open = PlayerConnection.openConnectionsForTesting()

        controller.pause().stop().destroy()

        assertEquals(open - 1, PlayerConnection.openConnectionsForTesting())
    }

    @Test
    fun aScreensListenerIsAddedOnceConnectedAndTakenOffWhenTheScreenStops() {
        val screen = Screen().apply { registry.currentState = Lifecycle.State.STARTED }
        val future = SettableFuture.create<MediaBrowser>()
        val browser = mock(MediaBrowser::class.java)
        val listener = object : Player.Listener {}
        var seen: MediaBrowser? = null

        PlayerConnection.listen(screen, future) { seen = it; listener }
        verify(browser, never()).addListener(any())

        future.set(browser)
        assertSame(browser, seen)
        verify(browser).addListener(listener)

        screen.registry.currentState = Lifecycle.State.CREATED
        verify(browser).removeListener(listener)
    }

    // K15 (emulator): a screen asks from its onStart, when its lifecycle is still CREATED (ON_START
    // comes after onStart returns). With the shared browser already connected the listener was
    // dropped, so the queue page and the cover never followed track changes.
    @Test
    fun aScreenThatAsksFromItsOnStartWithTheBrowserConnectedGetsItsListener() {
        val screen = Screen().apply { registry.currentState = Lifecycle.State.CREATED }
        val browser = mock(MediaBrowser::class.java)
        val future = SettableFuture.create<MediaBrowser>().apply { set(browser) }
        val listener = object : Player.Listener {}

        PlayerConnection.listen(screen, future) { listener }
        screen.registry.currentState = Lifecycle.State.STARTED
        verify(browser).addListener(listener)

        screen.registry.currentState = Lifecycle.State.CREATED
        verify(browser).removeListener(listener)
    }

    @Test
    fun aScreenStartedAgainAddsOnlyTheListenerItAsksForThen() {
        val screen = Screen().apply { registry.currentState = Lifecycle.State.CREATED }
        val browser = mock(MediaBrowser::class.java)
        val future = SettableFuture.create<MediaBrowser>().apply { set(browser) }
        var asked = 0

        PlayerConnection.listen(screen, future) { asked++; object : Player.Listener {} }
        screen.registry.currentState = Lifecycle.State.STARTED
        screen.registry.currentState = Lifecycle.State.CREATED
        screen.registry.currentState = Lifecycle.State.STARTED

        // The second start asks again itself (its own listen); the first ask's listener stays off
        assertEquals(1, asked)
        verify(browser).addListener(any())
    }

    @Test
    fun aScreenStoppedBeforeTheBrowserConnectsAddsNothing() {
        val screen = Screen().apply { registry.currentState = Lifecycle.State.STARTED }
        val future = SettableFuture.create<MediaBrowser>()
        val browser = mock(MediaBrowser::class.java)
        var ran = false

        PlayerConnection.listen(screen, future) { ran = true; object : Player.Listener {} }
        screen.registry.currentState = Lifecycle.State.CREATED
        future.set(browser)

        assertEquals(false, ran)
        verify(browser, never()).addListener(any())
    }

    @Test
    fun aFailedConnectionIsSaidAndTheNextAskConnectsAgain() {
        val activity = Robolectric.buildActivity(ThemedActivity::class.java).setup().get()
        val failed = PlayerConnection.of(activity).browser()

        connected[0].setException(IllegalStateException("no service"))
        idle()

        assertEquals(ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.player_connection_failed),
            ShadowToast.getTextOfLatestToast())
        val retried = PlayerConnection.of(activity).browser()
        assertNotSame(failed, retried)
        assertEquals(2, connected.size)
    }

    @Test
    fun connectedIsNullUntilTheBrowserIsThereAndAfterItIsReleased() {
        val future = SettableFuture.create<MediaBrowser>()
        assertNull(PlayerConnection.connected(future))
        val browser = mock(MediaBrowser::class.java)
        future.set(browser)
        assertSame(browser, PlayerConnection.connected(future))

        val released = SettableFuture.create<MediaBrowser>().apply { cancel(false) }
        assertNull(PlayerConnection.connected(released))
    }
}

package com.cappielloantonio.tempo.ui.activity

import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.NetworkUtil
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app starting (Robolectric, the real MainActivity): where it lands, signed in or not. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class MainActivityTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    @Test
    fun signedOutTheAppOpensOnTheLoginPage() {
        screen.launch()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals(View.GONE, screen.activity.bind.bottomNavigation.visibility)
    }

    @Test
    fun signedInTheAppOpensOnHomeAndAsksTheServer() {
        screen.signedIn().launch()

        assertEquals(R.id.homeFragment, screen.destination)
        assertEquals(View.VISIBLE, screen.activity.bind.bottomNavigation.visibility)
        assertTrue("pinged at start", screen.server.count("ping") >= 1)
        assertTrue("OpenSubsonic extensions asked for", screen.server.count("getOpenSubsonicExtensions") >= 1)
    }

    // Library's album and artist samples come from the local copy (plan Task 3.7): its prefetch on
    // Home's first frame no longer asks the server for random albums
    @Test
    fun theLibraryPrefetchAsksTheServerForNoAlbumSample() {
        // Robolectric's network has no internet capability, and the prefetch skips itself offline
        mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
            network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
            screen.signedIn().launch()
            screen.idle()
        }

        assertEquals(0, screen.server.calls("getAlbumList2").count { it.arg<String>(0) == "random" })
    }

    // The prefetch waits for the library's state, which loads just after start-up: a synced library
    // still has its samples loaded behind Home
    @Test
    fun aSyncedLibrarysSamplesArePrefetchedAtStartUp() {
        val library = com.cappielloantonio.tempo.testing.InMemoryLibrary()
        try {
            library.seed { (1..12).forEach { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a$it", name = "Album $it")) } }
            mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
                network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
                screen.signedIn().launch()
                library.idle()
                screen.idle()
            }

            val viewModel = androidx.lifecycle.ViewModelProvider(screen.activity).get(com.cappielloantonio.tempo.viewmodel.LibraryViewModel::class.java)
            // Already there: asking now would only start the read
            assertEquals("Library samples 10 of the 12", 10, viewModel.getAlbumSample(screen.activity).value?.size)
        } finally {
            library.close()
        }
    }
}

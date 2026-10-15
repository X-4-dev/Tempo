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

    @Test
    fun theLibraryIsLoadedInTheBackgroundAsSoonAsHomeDraws() {
        // Robolectric's network has no internet capability, and the prefetch skips itself offline
        mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
            network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
            screen.signedIn().launch()
            screen.idle()
        }

        // No fixed wait: the background lane holds it behind Home's own requests
        val samples = screen.server.calls("getAlbumList2").filter { it.arg<String>(0) == "random" }
        assertEquals(1, samples.size)
        assertTrue(samples.single().isSentInBackground)
    }
}

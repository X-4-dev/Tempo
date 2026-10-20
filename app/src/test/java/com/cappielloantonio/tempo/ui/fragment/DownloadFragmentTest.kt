package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The Downloads page in the running app (Robolectric, MainActivity). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DownloadFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    // An empty Downloads page was a dead end (UI refresh §5.4)
    @Test
    fun anEmptyDownloadsPageOffersAlbums() {
        screen.open(R.id.downloadFragment)
        screen.idle()
        val browse = screen.page.requireView().findViewById<View>(R.id.empty_download_browse_button)

        assertEquals(View.VISIBLE, screen.page.requireView().findViewById<View>(R.id.empty_download_layout).visibility)
        assertEquals(View.VISIBLE, browse.visibility)

        browse.performClick()
        screen.idle()

        assertEquals(R.id.albumCatalogueFragment, screen.destination)
    }
}

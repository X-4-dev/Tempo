package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.MainScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Home is the Music page alone, under the toolbar (no podcast or radio tabs). */
@RunWith(AndroidJUnit4::class)
class HomeFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        screen.idle()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun musicPages() = screen.page<HomeFragment>().childFragmentManager.fragments.filterIsInstance<HomeTabMusicFragment>()

    @Test
    fun homeShowsTheMusicPageInItsContainer() {
        val music = musicPages().single()

        assertSame(music, screen.page<HomeFragment>().childFragmentManager.findFragmentById(R.id.home_music_container))
    }

    @Test
    fun aRotationKeepsOneMusicPage() {
        screen.recreate()

        assertEquals(1, musicPages().size)
    }

    @Test
    fun theLibraryLineKeepsItsSpaceWithOneLibrary() {
        val line = screen.page<HomeFragment>().requireView().findViewById<TextView>(R.id.toolbar_music_library_text_view)

        assertEquals(View.INVISIBLE, line.visibility)
    }
}

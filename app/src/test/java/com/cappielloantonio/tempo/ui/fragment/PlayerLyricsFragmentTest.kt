package com.cappielloantonio.tempo.ui.fragment

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaBrowser
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Line
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics
import com.cappielloantonio.tempo.testing.FakeMediaBrowser
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.testing.ThemedActivity
import com.cappielloantonio.tempo.viewmodel.PlayerBottomSheetViewModel
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.android.controller.ActivityController

/**
 * The synced-lyrics ticker (v1 review FRAG-2) runs only while the lyrics page is the one on screen.
 * Every resume added another lyrics observer, and one of them started the 250 ms loop when a song's
 * synced lyrics arrived while the page was only started (the player collapsed, the cover page
 * showing). Only onPause stopped the loop, so it then woke the main thread for as long as music
 * played, and held the fragment and its activity after they were gone.
 */
@RunWith(AndroidJUnit4::class)
class PlayerLyricsFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screens: Screens
    private lateinit var media: MockedStatic<MediaManager>
    private val player = FakeMediaBrowser()
    private lateinit var host: ActivityController<ThemedActivity>
    private lateinit var page: PlayerLyricsFragment

    @Before
    fun setUp() {
        screens = Screens()
        media = mockStatic(MediaManager::class.java)
        media.`when`<ListenableFuture<MediaBrowser>> { MediaManager.connectBrowser(any()) }.thenReturn(player.future)
        host = screens.activity()
        page = PlayerLyricsFragment()
        host.get().supportFragmentManager.beginTransaction().add(android.R.id.content, page).commitNow()
        screens.idle()
    }

    @After
    fun tearDown() {
        media.close()
        screens.close()
    }

    private fun lyrics(synced: Boolean) = LyricsList().apply {
        structuredLyrics = listOf(StructuredLyrics().apply {
            this.synced = synced
            line = listOf(Line().apply { start = 0; value = "One" }, Line().apply { start = 5000; value = "Two" })
        })
    }

    /** What the view model publishes for the playing song. */
    @Suppress("UNCHECKED_CAST")
    private fun songHas(lyrics: LyricsList?) {
        val model = ViewModelProvider(host.get())[PlayerBottomSheetViewModel::class.java]
        val field = PlayerBottomSheetViewModel::class.java.getDeclaredField("lyricsListLiveData").apply { isAccessible = true }
        (field.get(model) as MutableLiveData<LyricsList?>).value = lyrics
        screens.idle()
    }

    /** The pager shows the cover instead: the lyrics page stays started, not resumed. */
    private fun pageAside() {
        host.get().supportFragmentManager.beginTransaction().setMaxLifecycle(page, Lifecycle.State.STARTED).commitNow()
        screens.idle()
    }

    private fun pageShown() {
        host.get().supportFragmentManager.beginTransaction().setMaxLifecycle(page, Lifecycle.State.RESUMED).commitNow()
        screens.idle()
    }

    @Test
    fun syncedLyricsTickWhileThePageIsShown() {
        songHas(lyrics(synced = true))

        assertTrue(page.isTicking())
    }

    @Test
    fun plainLyricsDontTick() {
        songHas(lyrics(synced = false))

        assertFalse(page.isTicking())
    }

    @Test
    fun theNextSongsSyncedLyricsDontTickWhileThePageIsAside() {
        // Open the lyrics, collapse the player, the next song (synced lyrics) starts
        pageShown()
        pageAside()
        pageShown()
        pageAside()

        songHas(lyrics(synced = true))

        assertFalse(page.isTicking())
    }

    @Test
    fun comingBackToThePageTicksForTheSongsSyncedLyrics() {
        pageAside()
        songHas(lyrics(synced = true))

        pageShown()

        assertTrue(page.isTicking())
    }

    @Test
    fun leavingThePageStopsTheTicker() {
        songHas(lyrics(synced = true))

        host.get().supportFragmentManager.beginTransaction().remove(page).commitNow()
        screens.idle()

        assertFalse(page.isTicking())
    }

    @Test
    fun lyricsGoneStopTheTicker() {
        songHas(lyrics(synced = true))

        songHas(null)

        assertFalse(page.isTicking())
    }
}

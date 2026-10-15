package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Songs
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.never

/**
 * A genre page in the running app (Robolectric, MainActivity): Shuffle plays a song at once from
 * the first ones loaded, and the rest follow once the page has them all, as Instant Mix does.
 */
@RunWith(AndroidJUnit4::class)
class SongListPageFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, Genre().apply { genre = "Jazz" })
        })
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun toolbarTitle() = screen.activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).title?.toString().orEmpty()

    // The rule itself (when the title moves up) is pinned in HeaderScrollTest: under Robolectric
    // the app bar reports no offset at rest, so these two check the page's wiring only
    @Test
    fun whileTheHeaderShowsTheToolbarHasNoTitle() {
        screen.idle()

        assertEquals("", toolbarTitle())
    }

    @Test
    fun onceTheHeaderScrollsAwayTheToolbarNamesThePage() {
        screen.activity.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.app_bar_layout).setExpanded(false, false)
        screen.idle()

        assertEquals("Jazz", toolbarTitle())
    }

    private fun songs(count: Int, from: Int = 1) = (from until from + count).map { Child(id = "s$it").apply { title = "Song $it" } }

    // The genre page's own requests (Home's Discovery asks for random songs too)
    private fun genreCalls() = screen.server.calls("getRandomSongs").filter { runCatching { it.arg<String?>(3) }.getOrNull() == "Jazz" }

    private fun answerRandomSongs(index: Int, songs: List<Child>) {
        genreCalls()[index].reply { it.randomSongs = Songs().apply { this.songs = songs } }
        screen.idle()
    }

    private fun tapShuffle() {
        screen.activity.findViewById<android.view.View>(R.id.song_list_shuffle_image_view).performClick()
        screen.idle()
    }

    private fun startedWith(): Child {
        val seed = ArgumentCaptor.forClass(Child::class.java)
        screen.media.verify { MediaManager.startMix(any(), seed.capture()) }
        return seed.value
    }

    private fun addedAfter(seedId: String): List<String> {
        @Suppress("UNCHECKED_CAST")
        val added = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        screen.media.verify { MediaManager.addToMix(any(), org.mockito.ArgumentMatchers.eq(seedId), added.capture()) }
        return added.value.map { it.id }
    }

    @Test
    fun shufflePlaysOneOfTheFirstSongsAtOnceThenTheRestOnceTheyArrive() {
        val first = songs(25)
        answerRandomSongs(0, first)

        tapShuffle()

        val seed = startedWith()
        assertTrue(seed.id in first.map { it.id })
        screen.media.verify({ MediaManager.addToMix(any(), anyString(), anyList()) }, never())

        answerRandomSongs(1, songs(475, from = 26))

        val rest = addedAfter(seed.id)
        assertEquals(499, rest.size)
        assertFalse(seed.id in rest)
        assertEquals((1..500).map { "s$it" }.toSet() - seed.id, rest.toSet())
        screen.media.verify({ MediaManager.startQueue(any(), anyList(), org.mockito.ArgumentMatchers.anyInt()) }, never())
    }

    @Test
    fun shuffleOnceEverythingIsLoadedQueuesTheRestAtOnce() {
        answerRandomSongs(0, songs(25))
        answerRandomSongs(1, songs(475, from = 26))

        tapShuffle()

        val seed = startedWith()
        assertEquals(499, addedAfter(seed.id).size)
    }

    @Test
    fun aFailedBackfillStillQueuesTheOtherFirstSongs() {
        answerRandomSongs(0, songs(25))
        tapShuffle()
        val seed = startedWith()

        genreCalls()[1].fail()
        screen.idle()

        assertEquals(24, addedAfter(seed.id).size)
    }
}

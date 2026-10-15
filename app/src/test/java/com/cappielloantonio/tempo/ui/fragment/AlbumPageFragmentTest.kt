package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.robolectric.fakes.RoboMenuItem

/**
 * An album's page in the running app (Robolectric, MainActivity): what it shows once its one
 * getAlbum answers, and what Play, Shuffle, a song and the menu send to the player.
 */
@RunWith(AndroidJUnit4::class)
class AlbumPageFragmentTest {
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

    private val tracks = (1..3).map { n ->
        Child("s$n").apply { title = "Track $n"; artist = "Miles Davis"; album = "Kind of Blue"; track = n; discNumber = 1; duration = 300 }
    }

    private fun openAlbum(year: Int = 1959, genre: String? = null) {
        val album = AlbumID3().apply { id = "al-1"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "ar-1"; this.year = year }
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
        screen.server.last("getAlbum").reply {
            it.album = AlbumWithSongsID3().apply {
                id = "al-1"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "ar-1"; this.year = year
                songCount = 3; duration = 900; songs = tracks; this.genre = genre
            }
        }
        screen.idle()
    }

    private fun text(id: Int) = screen.activity.findViewById<TextView>(id).text.toString()

    private fun songList(): RecyclerView = screen.activity.findViewById(R.id.song_recycler_view)

    /** The songs and start position of the one startQueue the page sent. */
    private fun queued(): Pair<List<String>, Int> {
        @Suppress("UNCHECKED_CAST")
        val songs = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        val start = ArgumentCaptor.forClass(Int::class.java)
        screen.media.verify { MediaManager.startQueue(any(), songs.capture(), start.capture()) }
        return songs.value.map { it.id } to start.value
    }

    @Test
    fun thePageAsksForTheAlbumOnceAndShowsIt() {
        openAlbum()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals(1, screen.server.count("getAlbum"))
        assertEquals("al-1", screen.server.only("getAlbum").arg<String>(0))
        assertEquals("Kind of Blue", text(R.id.album_name_label))
        assertEquals("Miles Davis", text(R.id.album_artist_label))
        assertEquals("1959", text(R.id.album_release_year_label))
        assertEquals(3, songList().adapter!!.itemCount)
    }

    @Test
    fun anAlbumWithoutAYearHidesIt() {
        openAlbum(year = 0)

        assertEquals(View.GONE, screen.activity.findViewById<View>(R.id.album_release_year_label).visibility)
    }

    // Album, artist, then year and genre together: three lines under the cover, not four
    @Test
    fun theYearAndGenreShareOneLine() {
        openAlbum(year = 1959, genre = "Jazz")

        assertEquals("1959 • Jazz", text(R.id.album_release_year_label))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.album_release_year_label).visibility)
    }

    @Test
    fun withoutAYearTheGenreStandsAlone() {
        openAlbum(year = 0, genre = "Jazz")

        assertEquals("Jazz", text(R.id.album_release_year_label))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.album_release_year_label).visibility)
    }

    @Test
    fun playStartsTheAlbumFromItsFirstSong() {
        openAlbum()

        screen.activity.findViewById<View>(R.id.album_page_play_button).performClick()
        screen.idle()

        assertEquals(listOf("s1", "s2", "s3") to 0, queued())
    }

    @Test
    fun shuffleStartsAllOfTheAlbumsSongs() {
        openAlbum()

        screen.activity.findViewById<View>(R.id.album_page_shuffle_button).performClick()
        screen.idle()

        val (songs, start) = queued()
        assertEquals(setOf("s1", "s2", "s3"), songs.toSet())
        assertEquals(3, songs.size)
        assertEquals(0, start)
    }

    @Test
    fun tappingASongStartsTheAlbumThere() {
        openAlbum()
        val list = songList()
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(5000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 5000)

        list.findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        screen.idle()

        assertEquals(listOf("s1", "s2", "s3") to 1, queued())
    }

    @Test
    fun playNextAndAddToQueueSendTheAlbum() {
        openAlbum()
        val page = screen.page<AlbumPageFragment>()

        page.onOptionsItemSelected(RoboMenuItem(R.id.action_play_next))
        screen.media.verify { MediaManager.enqueue(any(), eq(tracks), eq(true)) }

        page.onOptionsItemSelected(RoboMenuItem(R.id.action_add_to_queue))
        screen.media.verify { MediaManager.enqueue(any(), eq(tracks), eq(false)) }
    }

    @Test
    fun beforeTheSongsArriveTheMenuSendsNothing() {
        val album = AlbumID3().apply { id = "al-1"; name = "Kind of Blue" }
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })

        screen.page<AlbumPageFragment>().onOptionsItemSelected(RoboMenuItem(R.id.action_play_next))

        screen.media.verify({ MediaManager.enqueue(any(), any<List<Child>>(), anyBoolean()) }, org.mockito.Mockito.never())
        screen.media.verify({ MediaManager.startQueue(any(), any<List<Child>>(), anyInt()) }, org.mockito.Mockito.never())
    }

    private fun toolbarTitle() = screen.activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.anim_toolbar).title?.toString().orEmpty()

    @Test
    fun whileTheHeaderShowsTheToolbarDoesNotRepeatTheAlbumsName() {
        openAlbum()

        assertEquals("", toolbarTitle())
    }

    @Test
    fun onceTheHeaderScrollsAwayTheToolbarNamesTheAlbum() {
        openAlbum()

        screen.activity.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.app_bar_layout).setExpanded(false, false)
        screen.idle()

        assertEquals("Kind of Blue", toolbarTitle())
    }
}

package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.ArtistAlbumsViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.robolectric.annotation.SQLiteMode

/** An artist's albums page, the artist browser's second level (UI refresh §3d). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistAlbumsFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    private val years = listOf(1955, 1956, 1957, 1959, 1960, 1961, 1963, 1964, 1965)

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    /** Kenny Dorham's nine albums, 1955 to 1965, three songs each. */
    private fun dorham(albumYears: List<Int> = years) = library.seed {
        artist(ArtistRow(id = "kd", name = "Kenny Dorham", sortName = "kenny dorham", albumCount = albumYears.size))
        albumYears.forEachIndexed { i, year ->
            album(AlbumRow(id = "al$i", name = "Album $year", sortName = "album $year", albumArtistId = "kd", albumArtist = "Kenny Dorham", maxYear = year))
            (1..3).forEach { song(SongRow(id = "s$i-$it", albumId = "al$i", title = "Song $i-$it", track = it)) }
        }
    }

    private fun open() {
        val artist = ArtistID3().apply { id = "kd"; name = "Kenny Dorham" }
        screen.open(R.id.artistAlbumsFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, artist) })
        library.idle()
        screen.idle()
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun text(id: Int) = (view(id) as TextView).text.toString()

    private fun grid(): RecyclerView = (view(R.id.artist_albums_recycler_view) as RecyclerView).apply {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(8000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 8000)
    }

    /** The song started at once (as Instant Mix starts its seed). */
    private fun started(): String {
        val first = ArgumentCaptor.forClass(Child::class.java)
        val source = ArgumentCaptor.forClass(com.cappielloantonio.tempo.model.QueueSource::class.java)
        screen.media.verify { MediaManager.startMix(any(), first.capture(), source.capture()) }
        startedSource = source.value
        return first.value.id
    }

    private var startedSource: com.cappielloantonio.tempo.model.QueueSource? = null

    /** The songs added after it once the rest are read. */
    private fun added(firstId: String): List<String> {
        @Suppress("UNCHECKED_CAST")
        val songs = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        screen.media.verify { MediaManager.addToMix(any(), org.mockito.ArgumentMatchers.eq(firstId), songs.capture()) }
        return songs.value.map { it.id }
    }

    /** Oldest album first, each in track order. */
    private val everySong = years.indices.flatMap { i -> (1..3).map { "s$i-$it" } }

    @Test
    fun theHeaderSumsUpTheArtist() {
        dorham()
        open()

        assertEquals("Kenny Dorham", text(R.id.artist_albums_name))
        assertEquals("9 albums · 1955–1965", text(R.id.artist_albums_summary))
    }

    @Test
    fun oneAlbumIsSingular() {
        dorham(listOf(1961))
        open()

        assertEquals("1 album · 1961", text(R.id.artist_albums_summary))
    }

    @Test
    fun noYearsLeavesJustTheCount() {
        dorham(listOf(0))
        open()

        assertEquals("1 album", text(R.id.artist_albums_summary))
    }

    @Test
    fun theYearsText() {
        fun rows(vararg y: Int) = y.map { AlbumRow(id = "a$it", maxYear = it) }
        assertEquals("1955–1965", ArtistAlbumsViewModel.years(rows(1961, 1955, 0, 1965)))
        assertEquals("1961", ArtistAlbumsViewModel.years(rows(1961, 1961)))
        assertEquals("", ArtistAlbumsViewModel.years(rows(0)))
    }

    @Test
    fun albumsAreNewestFirst() {
        dorham()
        open()

        val list = grid()
        val titles = (0 until list.adapter!!.itemCount).map {
            list.findViewHolderForAdapterPosition(it)!!.itemView.findViewById<TextView>(R.id.album_name_label).text.toString()
        }
        assertEquals(years.reversed().map { "Album $it" }, titles)
        val firstYear = list.findViewHolderForAdapterPosition(0)!!.itemView.findViewById<TextView>(R.id.artist_name_label).text.toString()
        assertEquals("1965", firstYear)
    }

    // Reading every song of a big artist first left a silent pause: the first song starts at
    // once, as Instant Mix starts its seed, and the rest follow
    @Test
    fun playStartsTheFirstSongAtOnce() {
        dorham()
        open()
        library.holdReads()

        view(R.id.artist_albums_play_button).performClick()
        library.runHeldRead()
        screen.idle()

        assertEquals("s0-1", started())
        screen.media.verify({ MediaManager.addToMix(any(), any(), org.mockito.ArgumentMatchers.anyList()) }, org.mockito.Mockito.never())
    }

    @Test
    fun playAddsTheRestInOrder() {
        dorham()
        open()

        view(R.id.artist_albums_play_button).performClick()
        library.idle()
        screen.idle()

        assertEquals("s0-1", started())
        assertEquals(everySong.drop(1), added("s0-1"))
        assertEquals(com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.ARTIST, "kd", "Kenny Dorham"), startedSource)
    }

    @Test
    fun shuffleStartsAnySongThenTheRestShuffled() {
        dorham()
        open()

        view(R.id.artist_albums_shuffle_button).performClick()
        library.idle()
        screen.idle()

        val first = started()
        val rest = added(first)
        assertTrue(first in everySong)
        assertEquals((everySong - first).sorted(), rest.sorted())
        assertNotEquals(everySong - first, rest)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.ARTIST_SHUFFLE, "kd", "Kenny Dorham: shuffle"), startedSource)
    }

    @Test
    fun aCoverOpensTheAlbum() {
        dorham()
        open()

        grid().findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        screen.idle()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals("al8", screen.page.requireArguments().getParcelable<AlbumID3>(Constants.ALBUM_OBJECT)!!.id)
    }

    @Test
    fun theArtistPageLinkOpensIt() {
        dorham()
        open()

        view(R.id.artist_albums_artist_page_button).performClick()
        screen.idle()

        assertEquals(R.id.artistPageFragment, screen.destination)
        assertEquals("kd", screen.page.requireArguments().getParcelable<ArtistID3>(Constants.ARTIST_OBJECT)!!.id)
    }
}

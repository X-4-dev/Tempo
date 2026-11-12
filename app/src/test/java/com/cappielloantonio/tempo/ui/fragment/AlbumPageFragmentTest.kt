package com.cappielloantonio.tempo.ui.fragment

import com.cappielloantonio.tempo.model.QueueSource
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
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.cappielloantonio.tempo.testing.eventually
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.robolectric.annotation.SQLiteMode
import org.robolectric.fakes.RoboMenuItem

/**
 * An album's page in the running app (Robolectric, MainActivity): what it shows from the local copy,
 * and what Play, Shuffle, a song and the menu send to the player.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AlbumPageFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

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

    private val trackIds = listOf("s1", "s2", "s3")

    /** Opens the synced album: the page draws the local copy (plan deviation 23). */
    private fun openAlbum(year: Int = 1959, genre: String? = null, genres: List<String> = emptyList(), ratings: Map<String, Int> = emptyMap()) {
        library.seed {
            artist(ArtistRow(id = "ar-1", name = "Miles Davis", sortName = "miles davis"))
            genres.forEach { genre("g-$it", it) }
            album(AlbumRow(id = "al-1", name = "Kind of Blue", albumArtist = "Miles Davis", albumArtistId = "ar-1", maxYear = year,
                songCount = 3, duration = 900, genre = genre), genres = genres.map { "g-$it" })
            (1..3).forEach { n ->
                song(SongRow(id = "s$n", albumId = "al-1", title = "Track $n", artist = "Miles Davis", album = "Kind of Blue", track = n, disc = 1, duration = 300))
            }
            ratings.forEach { (id, stars) -> facts(id) { rating = stars } }
        }
        val album = AlbumID3().apply { id = "al-1"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "ar-1"; this.year = year }
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
        library.idle()
        screen.idle()
    }

    private fun text(id: Int) = screen.activity.findViewById<TextView>(id).text.toString()

    private fun songList(): RecyclerView = screen.activity.findViewById(R.id.song_recycler_view)

    /** The songs and start position of the one startQueue the page sent. */
    /** What the last startQueue said it was playing. */
    private var queuedSource: QueueSource? = null

    private fun queued(): Pair<List<String>, Int> {
        @Suppress("UNCHECKED_CAST")
        val songs = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        val start = ArgumentCaptor.forClass(Int::class.java)
        val source = ArgumentCaptor.forClass(QueueSource::class.java)
        screen.media.verify { MediaManager.startQueue(any(), songs.capture(), start.capture(), source.capture()) }
        queuedSource = source.value
        return songs.value.map { it.id } to start.value
    }

    @Test
    fun thePageShowsTheLocalAlbumAndAsksOnceForItsUserFields() {
        openAlbum()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals("al-1", screen.server.only("getAlbum").arg<String>(0))
        assertTrue(screen.server.only("getAlbum").isSentInBackground)
        assertEquals("Kind of Blue", text(R.id.album_name_label))
        assertEquals("Miles Davis", text(R.id.album_artist_label))
        assertEquals("1959", text(R.id.album_release_year_label))
        assertEquals(3, songList().adapter!!.itemCount)
    }

    // Emulator pass 2026-10-17, finding 6: each album emission (the one passed in, the local one, the
    // one with the server's user fields) made a new song list and added another songs observer
    @Test
    fun theServersUserFieldsKeepTheSongList() {
        openAlbum()
        val adapter = songList().adapter!!
        var publishes = 0
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { publishes++ }
            override fun onItemRangeChanged(start: Int, count: Int) { publishes++ }
            override fun onItemRangeChanged(start: Int, count: Int, payload: Any?) { publishes++ }
        })

        screen.server.only("getAlbum").reply {
            it.album = AlbumWithSongsID3().apply {
                id = "al-1"; name = "Kind of Blue"; artist = "Miles Davis"; userRating = 4
                songs = trackIds.map { id -> Child(id = id, title = "Track ${id.last()}", userRating = 5) }
            }
        }
        library.idle()
        screen.idle()

        assertSame("the same list", adapter, songList().adapter)
        assertEquals(3, adapter.itemCount)
        assertEquals("one publish of the rated songs, not one per observer", 1, publishes)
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

        assertEquals("1959 · Jazz", text(R.id.album_release_year_label))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.album_release_year_label).visibility)
    }

    @Test
    fun withoutAYearTheGenreStandsAlone() {
        openAlbum(year = 0, genre = "Jazz")

        assertEquals("Jazz", text(R.id.album_release_year_label))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.album_release_year_label).visibility)
    }

    // Owner's request 2026-10-19, raised to five 2026-10-22: the album's genres, its own genre first
    @Test
    fun upToFiveGenresShowTheAlbumsOwnFirst() {
        openAlbum(year = 1959, genre = "Jazz", genres = listOf("Soul", "Jazz", "Rock", "Funk", "Blues", "Pop"))

        assertEquals("1959 · Jazz, Blues, Funk, Pop, Rock", text(R.id.album_release_year_label))
    }

    @Test
    fun genresWithoutTheAlbumsOwnShowByName() {
        openAlbum(year = 0, genre = null, genres = listOf("Soul", "Blues"))

        assertEquals("Blues, Soul", text(R.id.album_release_year_label))
    }

    @Test
    fun playStartsTheAlbumFromItsFirstSong() {
        openAlbum()

        screen.activity.findViewById<View>(R.id.album_page_play_button).performClick()
        screen.idle()

        assertEquals(listOf("s1", "s2", "s3") to 0, queued())
        // A second tap on the same album reuses its queue
        assertEquals(QueueSource(QueueSource.Type.ALBUM, "al-1", "Kind of Blue"), queuedSource)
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

    // Owner, 2026-11-12: an album played goes through "Skip low-rated songs" too, by the ratings the
    // local copy holds; a tapped song plays whatever its rating
    private fun openAlbumWithTheSecondTrackRatedOne() {
        screen.store.edit().putInt("min_star_rating", 3).apply()
        openAlbum(ratings = mapOf("s2" to 1))
    }

    @Test
    fun playLeavesOutTheSongsUnderTheMinimumRating() {
        openAlbumWithTheSecondTrackRatedOne()

        screen.activity.findViewById<View>(R.id.album_page_play_button).performClick()
        screen.idle()

        assertEquals(listOf("s1", "s3") to 0, queued())
    }

    @Test
    fun shuffleLeavesOutTheSongsUnderTheMinimumRating() {
        openAlbumWithTheSecondTrackRatedOne()

        screen.activity.findViewById<View>(R.id.album_page_shuffle_button).performClick()
        screen.idle()

        assertEquals(setOf("s1", "s3"), queued().first.toSet())
    }

    @Test
    fun aTappedSongPlaysWhateverItsRatingAndTheOthersGoThroughTheMinimum() {
        openAlbumWithTheSecondTrackRatedOne()
        val list = songList()
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(5000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 5000)

        list.findViewHolderForAdapterPosition(2)!!.itemView.performClick()
        screen.idle()
        assertEquals(listOf("s1", "s3") to 1, queued())
    }

    @Test
    fun aTappedSongUnderTheMinimumStillPlays() {
        openAlbumWithTheSecondTrackRatedOne()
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

        screen.activity.onMenuItemSelected(android.view.Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.action_play_next))
        screen.media.verify { MediaManager.enqueue(any(), org.mockito.ArgumentMatchers.argThat<List<Child>> { it.map { song -> song.id } == trackIds }, eq(true)) }

        screen.activity.onMenuItemSelected(android.view.Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.action_add_to_queue))
        screen.media.verify { MediaManager.enqueue(any(), org.mockito.ArgumentMatchers.argThat<List<Child>> { it.map { song -> song.id } == trackIds }, eq(false)) }
    }

    // Owner's report 2026-10-19: laid out before its songs came, the list kept its empty height (its
    // padding, about three rows) and the rest of the page stayed blank: rows added as inserted
    // ranges don't make a list of fixed size measure again
    @Test
    fun songsThatArriveAfterThePageIsDrawnFillIt() {
        library.seed {
            album(AlbumRow(id = "al-1", name = "Kind of Blue", maxYear = 1959, songCount = 20))
            (1..20).forEach { n -> song(SongRow(id = "s$n", albumId = "al-1", title = "Track $n", track = n, disc = 1, duration = 300)) }
        }
        library.holdReads()
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "al-1"; name = "Kind of Blue" }) })
        screen.idle()
        val list = songList()
        val empty = list.paddingTop + list.paddingBottom
        assertEquals("drawn empty first", empty, list.height)

        library.runHeldRead()
        // The adapter's filter answers through the main thread
        eventually("the list grows past its empty height") { screen.idle(); list.height > empty }

        assertTrue("the list grew past its empty height (${list.height}px)", list.height > empty)
    }

    @Test
    fun beforeTheSongsArriveTheMenuSendsNothing() {
        val album = AlbumID3().apply { id = "al-1"; name = "Kind of Blue" }
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })

        screen.activity.onMenuItemSelected(android.view.Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.action_play_next))

        screen.media.verify({ MediaManager.enqueue(any(), any<List<Child>>(), anyBoolean()) }, org.mockito.Mockito.never())
        screen.media.verify({ MediaManager.startQueue(any(), any<List<Child>>(), anyInt(), any()) }, org.mockito.Mockito.never())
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

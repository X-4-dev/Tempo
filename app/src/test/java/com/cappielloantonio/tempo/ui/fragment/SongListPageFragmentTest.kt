package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.cappielloantonio.tempo.testing.eventually
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.never
import org.robolectric.annotation.SQLiteMode

/**
 * A genre page in the running app (Robolectric, MainActivity), drawn from the local copy: Shuffle
 * plays a song at once from the first ones loaded, and the rest follow once the page has them all,
 * as Instant Mix does. And the decade page Flashback opens.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SongListPageFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
        // Jazz: 30 songs, s1 to s30, on three albums
        library.seed {
            genre("g-jazz", "Jazz")
            (1..3).forEach { album(AlbumRow(id = "al$it", name = "Album $it"), genres = listOf("g-jazz")) }
            (1..30).forEach { song(SongRow(id = "s$it", albumId = "al${(it + 9) / 10}", title = "Song $it"), genres = listOf("g-jazz")) }
        }
        // The page's reads wait, so a test can tap Shuffle between the first songs and the rest
        library.holdReads()
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, Genre().apply { genre = "Jazz" })
        })
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private fun toolbarTitle() = screen.activity.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).title?.toString().orEmpty()

    // The page's name is in the bar from the start, and stays there scrolled (2026-10-30)
    @Test
    fun theToolbarNamesThePageAtRest() {
        screen.idle()

        assertEquals("Jazz", toolbarTitle())
    }

    @Test
    fun theToolbarStillNamesThePageOnceTheHeaderScrollsAway() {
        screen.activity.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.app_bar_layout).setExpanded(false, false)
        screen.idle()

        assertEquals("Jazz", toolbarTitle())
    }

    private fun allSongs() = (1..30).map { "s$it" }.toSet()

    /** The genre's first page: its 30 songs, in one read. */
    private fun runPageRead() = library.runHeldRead()

    private fun tapShuffle() {
        screen.activity.findViewById<android.view.View>(R.id.song_list_shuffle_image_view).performClick()
        screen.idle()
    }

    private fun startedWith(): Child {
        val seed = ArgumentCaptor.forClass(Child::class.java)
        val source = ArgumentCaptor.forClass(com.cappielloantonio.tempo.model.QueueSource::class.java)
        screen.media.verify { MediaManager.startMix(any(), seed.capture(), source.capture()) }
        startedSource = source.value
        return seed.value
    }

    private var startedSource: com.cappielloantonio.tempo.model.QueueSource? = null

    @Test
    fun aDecadesShuffleNamesItsDecade() {
        while (library.heldReads > 0) runPageRead()
        library.seed {
            album(AlbumRow(id = "y1994", name = "Y1994", maxYear = 1994))
            song(SongRow(id = "y1994-1", albumId = "y1994", title = "From 1994"))
        }
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR)
            putInt("year_object", 1990)
        })
        while (library.heldReads > 0) runPageRead()

        tapShuffle()
        startedWith()

        assertEquals("decade:1990", startedSource!!.id)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource.Type.SONG_LIST, startedSource!!.type)
    }

    @Test
    fun aGenresShuffleNamesItsGenre() {
        runPageRead()

        tapShuffle()
        startedWith()

        assertEquals(com.cappielloantonio.tempo.model.QueueSource.Type.GENRE, startedSource!!.type)
    }

    private fun addedAfter(seedId: String): List<String> {
        @Suppress("UNCHECKED_CAST")
        val added = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Child>>
        screen.media.verify { MediaManager.addToMix(any(), org.mockito.ArgumentMatchers.eq(seedId), added.capture()) }
        return added.value.map { it.id }
    }

    @Test
    fun shufflePlaysOneSongThenQueuesTheRestOfThePage() {
        runPageRead()

        tapShuffle()

        val seed = startedWith()
        assertTrue(seed.id in allSongs())
        // The first page came in one read: the rest is queued at once
        val rest = addedAfter(seed.id)
        assertEquals(29, rest.size)
        assertEquals(allSongs() - seed.id, rest.toSet())
        screen.media.verify({ MediaManager.startQueue(any(), anyList(), org.mockito.ArgumentMatchers.anyInt(), any()) }, never())
        // No genre request: the songs came from the local copy (Home's own Discover asks without one)
        assertTrue(screen.server.calls("getRandomSongs").none { runCatching { it.arg<String?>(3) }.getOrNull() == "Jazz" })
    }

    // Flashback's decade row opens this page with these arguments (YearAdapter)
    @Test
    fun aFlashbackDecadeOpensLocalSongs() {
        while (library.heldReads > 0) runPageRead()
        library.seed {
            (1995..2012).forEach { y ->
                album(AlbumRow(id = "y$y", name = "Y$y", maxYear = y))
                song(SongRow(id = "y$y-1", albumId = "y$y", title = "From $y"))
            }
        }
        val homeRequests = screen.server.methods().size
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR)
            putInt("year_object", 2000)
        })
        while (library.heldReads > 0) runPageRead()

        val list = screen.activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.song_list_recycler_view)
        assertEquals(10, list.adapter!!.itemCount)
        val pageRequests = screen.server.methods().drop(homeRequests)
        assertTrue(pageRequests.toString(), pageRequests.none { it in setOf("getAlbumList2", "getAlbum", "getRandomSongs") })
    }

    // ---- Long press on the title: a new batch (owner's request 2026-10-19) ---------------------

    private fun songList() = screen.activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.song_list_recycler_view)

    private fun longPressTitle() {
        assertTrue(screen.activity.findViewById<android.view.View>(R.id.toolbar).performLongClick())
        screen.idle()
        while (library.heldReads > 0) runPageRead()
    }

    @Test
    fun longPressingAGenresTitleLoadsANewBatch() {
        runPageRead()
        assertEquals(30, songList().adapter!!.itemCount)

        library.seed {
            album(AlbumRow(id = "al4", name = "Album 4"), genres = listOf("g-jazz"))
            (31..40).forEach { song(SongRow(id = "s$it", albumId = "al4", title = "Song $it"), genres = listOf("g-jazz")) }
        }
        longPressTitle()

        // The new list is diffed off the main thread (UI-A7): waited for, not read at once
        eventually("the new batch of 40") { screen.idle(); songList().adapter!!.itemCount == 40 }
    }

    // Emulator pass 2026-10-19: scrolled at the long press, the page kept its place on an old row
    // wherever the new batch put it (and, near the end, loaded the next page at once)
    @Test
    fun aNewBatchShowsFromTheTop() {
        library.seed {
            album(AlbumRow(id = "al4", name = "Album 4"), genres = listOf("g-jazz"))
            (31..80).forEach { song(SongRow(id = "s$it", albumId = "al4", title = "Song $it"), genres = listOf("g-jazz")) }
        }
        runPageRead()
        val layout = songList().layoutManager as androidx.recyclerview.widget.LinearLayoutManager
        layout.scrollToPositionWithOffset(40, 0)
        screen.idle()
        assertEquals(40, layout.findFirstVisibleItemPosition())

        longPressTitle()
        eventually("the new batch shows from the top") { screen.idle(); layout.findFirstVisibleItemPosition() == 0 }

        assertEquals(0, layout.findFirstVisibleItemPosition())
    }

    @Test
    fun longPressingADecadesTitleLoadsANewBatch() {
        while (library.heldReads > 0) runPageRead()
        library.seed {
            (2000..2009).forEach { y ->
                album(AlbumRow(id = "y$y", name = "Y$y", maxYear = y))
                song(SongRow(id = "y$y-1", albumId = "y$y", title = "From $y"))
            }
        }
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR)
            putInt("year_object", 2000)
        })
        while (library.heldReads > 0) runPageRead()
        assertEquals(10, songList().adapter!!.itemCount)

        library.seed {
            album(AlbumRow(id = "y2005b", name = "Y2005b", maxYear = 2005))
            song(SongRow(id = "y2005b-1", albumId = "y2005b", title = "Also from 2005"))
        }
        longPressTitle()

        eventually("the new batch of 11") { screen.idle(); songList().adapter!!.itemCount == 11 }
    }

    // ---- VM-1 (v1 review): Shuffle shuffled the page's own list in place -----------------------

    // With no sort picked the adapter shows the view model's list itself, so after Shuffle the rows
    // on screen, what a tap plays and what a rotation shows no longer matched each other
    @Test
    fun shuffleOnAnArtistsTopSongsLeavesThePageInItsOrder() {
        while (library.heldReads > 0) runPageRead()
        val top = (1..20).map { "t$it" }
        library.seed {
            artist(com.cappielloantonio.tempo.library.db.ArtistRow(id = "miles", name = "Miles Davis"))
            album(AlbumRow(id = "kob", name = "Kind of Blue"))
            top.forEach { song(SongRow(id = it, albumId = "kob", artistId = "miles", title = "Track $it")) }
            artistData("miles", topSongs = top)
        }
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_ARTIST, Constants.MEDIA_BY_ARTIST)
            putParcelable(Constants.ARTIST_OBJECT, com.cappielloantonio.tempo.subsonic.models.ArtistID3().apply { id = "miles"; name = "Miles Davis" })
        })
        while (library.heldReads > 0) runPageRead()
        screen.idle()
        val adapter = songList().adapter as com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter
        assertEquals(top, adapter.items.map { it.id })

        tapShuffle()

        assertEquals("the rows on screen", top, adapter.items.map { it.id })
        val viewModel = androidx.lifecycle.ViewModelProvider(screen.page<androidx.fragment.app.Fragment>())
            .get(com.cappielloantonio.tempo.viewmodel.SongListPageViewModel::class.java)
        assertEquals("the page's list", top, viewModel.songList.value!!.map { it.id })
    }
}

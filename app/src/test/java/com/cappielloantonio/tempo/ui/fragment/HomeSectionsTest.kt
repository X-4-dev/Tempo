package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.viewpager2.widget.ViewPager2
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.helper.recyclerview.FittedColumnsLayoutManager
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.subsonic.models.AlbumID3 as Album
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.adapter.AlbumAdapter
import com.cappielloantonio.tempo.ui.adapter.AlbumHorizontalAdapter
import com.cappielloantonio.tempo.ui.adapter.ArtistAdapter
import com.cappielloantonio.tempo.ui.adapter.ArtistHorizontalAdapter
import com.cappielloantonio.tempo.ui.adapter.DiscoverSongAdapter
import com.cappielloantonio.tempo.ui.adapter.PlaylistHorizontalAdapter
import com.cappielloantonio.tempo.ui.adapter.SimilarTrackAdapter
import com.cappielloantonio.tempo.ui.adapter.SongHorizontalAdapter
import com.cappielloantonio.tempo.ui.adapter.YearAdapter
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import java.time.Year

/**
 * How each of Home's sections is set up (its list, adapter, layout and snap), pinned before the
 * sections became a table (code health UI-B6), and that a tap in each album carousel opens that
 * carousel's album (the carousels may share their rows' views).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class HomeSectionsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary
    private val thisYear = Year.now().value

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        try {
            library.close()
        } finally {
            screen.close()
        }
    }

    private fun list(id: Int): RecyclerView = screen.activity.findViewById(id)

    private fun RecyclerView.layOut() = apply {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 2000)
    }

    /** How a list is laid out: "row" (horizontal), "column" (vertical), "grid", "columns" (fitted). */
    private fun shape(list: RecyclerView): String = when (val manager = list.layoutManager) {
        is FittedColumnsLayoutManager -> "columns"
        is GridLayoutManager -> "grid ${if (manager.orientation == RecyclerView.HORIZONTAL) "across" else "down"}"
        is LinearLayoutManager -> if (manager.orientation == RecyclerView.HORIZONTAL) "row" else "column"
        else -> "none"
    }

    private fun snaps(list: RecyclerView) = list.onFlingListener != null

    @Test
    fun eachSectionIsSetUpAsBefore() {
        screen.launch()

        data class Shown(val adapter: Class<*>, val shape: String, val fixed: Boolean, val snaps: Boolean)
        val expected = mapOf(
            R.id.similar_tracks_recycler_view to Shown(SimilarTrackAdapter::class.java, "row", true, true),
            R.id.best_of_artist_recycler_view to Shown(ArtistAdapter::class.java, "row", true, true),
            R.id.radio_artist_recycler_view to Shown(ArtistAdapter::class.java, "row", true, true),
            R.id.new_releases_recycler_view to Shown(AlbumAdapter::class.java, "row", true, true),
            R.id.most_played_albums_recycler_view to Shown(AlbumAdapter::class.java, "row", true, true),
            R.id.recently_played_albums_recycler_view to Shown(AlbumAdapter::class.java, "row", true, true),
            R.id.recently_added_albums_recycler_view to Shown(AlbumAdapter::class.java, "row", true, true),
            R.id.years_recycler_view to Shown(YearAdapter::class.java, "columns", true, true),
            R.id.pinned_playlists_recycler_view to Shown(PlaylistHorizontalAdapter::class.java, "column", true, false),
            // The paged grids get their layout when their items come (theStarredAlbumsGridPagesSideways)
            R.id.top_songs_recycler_view to Shown(SongHorizontalAdapter::class.java, "none", true, true),
            R.id.starred_tracks_recycler_view to Shown(SongHorizontalAdapter::class.java, "none", true, true),
            R.id.starred_albums_recycler_view to Shown(AlbumHorizontalAdapter::class.java, "none", true, true),
            R.id.starred_artists_recycler_view to Shown(ArtistHorizontalAdapter::class.java, "none", true, true),
        )
        val shown = expected.keys.associateWith { id ->
            val list = list(id)
            Shown(list.adapter!!.javaClass, shape(list), list.hasFixedSize(), snaps(list))
        }

        assertEquals(expected, shown)
        // The paged grids page sideways in rows of five (their layout is set when items come)
        listOf(R.id.top_songs_recycler_view, R.id.starred_tracks_recycler_view, R.id.starred_albums_recycler_view, R.id.starred_artists_recycler_view)
            .forEach { assertTrue("$it has its dots", list(it).itemDecorationCount > 0) }
        assertTrue(screen.activity.findViewById<ViewPager2>(R.id.discover_song_view_pager).adapter is DiscoverSongAdapter)
    }

    private fun album(id: String, name: String) = Album().apply { this.id = id; this.name = name; artist = "Someone" }

    @Test
    fun theStarredAlbumsGridPagesSidewaysInARowPerAlbumUpToFive() {
        library.seed {
            (1..3).forEach { album(AlbumRow(id = "st-$it", name = "Starred $it", albumArtist = "Someone")) }
        }
        screen.launch()
        screen.server.calls("getStarred2").forEach { call ->
            call.reply { it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2().apply { albums = (1..3).map { album("st-$it", "Starred $it") } } }
        }
        library.idle()
        screen.idle()

        val grid = list(R.id.starred_albums_recycler_view).layoutManager as GridLayoutManager
        assertEquals("grid across", shape(list(R.id.starred_albums_recycler_view)))
        assertEquals(3, grid.spanCount)
    }

    /**
     * Three of the album carousels at once, each with its own albums; a tap opens that carousel's
     * album. (Their shared pool moving a row between them is BindingListAdapterTest's.)
     */
    @Test
    fun aTapInEachAlbumCarouselOpensItsOwnAlbum() {
        library.seed {
            album(AlbumRow(id = "new-1", name = "Fresh", albumArtist = "Someone", maxYear = thisYear, createdAt = 1L))
            album(AlbumRow(id = "old-1", name = "Old", albumArtist = "Someone", maxYear = thisYear - 20, createdAt = 2L))
            album(AlbumRow(id = "freq-1", name = "Frequent", albumArtist = "Someone", maxYear = thisYear - 10))
            album(AlbumRow(id = "rec-1", name = "Recent", albumArtist = "Someone", maxYear = thisYear - 10))
        }
        screen.launch()
        screen.server.calls("getAlbumList2").forEach { call ->
            val answer = when (call.arg<String>(0)) {
                "frequent" -> listOf(album("freq-1", "Frequent"))
                "recent" -> listOf(album("rec-1", "Recent"))
                else -> null
            }
            if (answer != null) call.reply { it.albumList2 = AlbumList2().apply { albums = answer } }
        }
        library.idle()
        screen.idle()

        val opened = mutableMapOf<Int, String?>()
        for (id in listOf(R.id.new_releases_recycler_view, R.id.most_played_albums_recycler_view, R.id.recently_played_albums_recycler_view)) {
            val row = list(id).layOut().findViewHolderForAdapterPosition(0)
            assertNotNull("a row in $id", row)
            row!!.itemView.performClick()
            screen.idle()
            assertEquals(R.id.albumPageFragment, screen.destination)
            opened[id] = screen.page.requireArguments().getParcelable<AlbumID3>(Constants.ALBUM_OBJECT)!!.id
            screen.activity.onBackPressedDispatcher.onBackPressed()
            screen.idle()
        }

        assertEquals(mapOf(
            R.id.new_releases_recycler_view to "new-1",
            R.id.most_played_albums_recycler_view to "freq-1",
            R.id.recently_played_albums_recycler_view to "rec-1",
        ), opened)
    }
}

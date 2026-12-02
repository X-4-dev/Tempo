package com.cappielloantonio.tempo.ui.adapter

import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.search.RecentItem
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockStatic
import org.robolectric.Shadows.shadowOf
import java.util.Date

/**
 * What the emulator's K8 (each sort orders the list, an album list's own order comes back) and K19
 * (a tap, a long press and the ⋮ on each kind of row) checked, in the JVM. The JVM can't press a real
 * finger on these; it does call what the row's view would.
 */
@RunWith(AndroidJUnit4::class)
class ListRowsTest {
    private lateinit var screens: Screens
    private val calls = mutableListOf<String>()
    private val click = object : ClickCallback {
        override fun onArtistClick(bundle: Bundle) { calls += "artist" }
        override fun onArtistLongClick(bundle: Bundle) { calls += "artist menu" }
        override fun onGenreLongClick(bundle: Bundle) { calls += "genre menu" }
        override fun onPlaylistClick(bundle: Bundle) { calls += "playlist" }
        override fun onPlaylistLongClick(bundle: Bundle) { calls += "playlist menu" }
        override fun onShareClick(bundle: Bundle) { calls += "share" }
        override fun onShareLongClick(bundle: Bundle) { calls += "share menu" }
    }

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun firstRow(adapter: RecyclerView.Adapter<*>): View = with(screens) {
        settle()
        list(adapter).row<RecyclerView.ViewHolder>(0).itemView
    }

    // ---- K8: sorts -----------------------------------------------------------------------------

    private fun album(name: String, artist: String, year: Int, starred: Long?) = AlbumID3().apply {
        id = name
        this.name = name
        this.artist = artist
        this.year = year
        this.starred = starred?.let(::Date)
    }

    private val ranked = listOf(album("B", "Zoe", 1990, 2), album("C", "Abe", 2010, 3), album("A", "Mia", 2000, 1))

    private fun AlbumHorizontalAdapter.names() = (0 until itemCount).map { getItem(it).name }

    @Test
    fun anAlbumListSortsAndItsOwnOrderComesBack() {
        val adapter = AlbumHorizontalAdapter(click).apply { setItems(ranked) }

        adapter.sort(Constants.ALBUM_ORDER_BY_NAME)
        assertEquals(listOf("A", "B", "C"), adapter.names())
        adapter.sort(Constants.ALBUM_ORDER_BY_ARTIST)
        assertEquals(listOf("C", "A", "B"), adapter.names())
        adapter.sort(Constants.ALBUM_ORDER_BY_YEAR)
        assertEquals(listOf("B", "A", "C"), adapter.names())
        adapter.sort(Constants.ALBUM_ORDER_BY_MOST_RECENTLY_STARRED)
        assertEquals(listOf("C", "B", "A"), adapter.names())
        adapter.sort(Constants.ALBUM_ORDER_BY_LEAST_RECENTLY_STARRED)
        assertEquals(listOf("A", "B", "C"), adapter.names())

        adapter.sort(AlbumHorizontalAdapter.ORDER_AS_LISTED)
        assertEquals(listOf("B", "C", "A"), adapter.names())
    }

    @Test
    fun anAlbumListsOwnOrderIsntChangedByASort() {
        val adapter = AlbumHorizontalAdapter(click).apply { setItems(ranked) }

        adapter.sort(Constants.ALBUM_ORDER_BY_NAME)
        adapter.sort(Constants.ALBUM_ORDER_BY_YEAR)
        adapter.sort(AlbumHorizontalAdapter.ORDER_AS_LISTED)
        adapter.sort(Constants.ALBUM_ORDER_BY_NAME)
        adapter.sort(AlbumHorizontalAdapter.ORDER_AS_LISTED)

        assertEquals(listOf("B", "C", "A"), adapter.names())
    }

    private fun artist(name: String, starred: Long?) = ArtistID3().apply {
        id = name
        this.name = name
        this.starred = starred?.let(::Date)
    }

    // getItems() stays the order they came in, for the search: the rows are what's sorted
    private fun ArtistHorizontalAdapter.shown() = (0 until itemCount).map { getItem(it).name }

    @Test
    fun anArtistListSorts() {
        val adapter = ArtistHorizontalAdapter(click).apply { setItems(listOf(artist("B", 2), artist("C", 3), artist("A", 1))) }
        settle()

        adapter.sort(Constants.ARTIST_ORDER_BY_NAME)
        settle()
        assertEquals(listOf("A", "B", "C"), adapter.shown())
        adapter.sort(Constants.ARTIST_ORDER_BY_MOST_RECENTLY_STARRED)
        settle()
        assertEquals(listOf("C", "B", "A"), adapter.shown())
        adapter.sort(Constants.ARTIST_ORDER_BY_LEAST_RECENTLY_STARRED)
        settle()
        assertEquals(listOf("A", "B", "C"), adapter.shown())
    }

    private fun playlist(name: String) = Playlist(name).apply { this.name = name }

    @Test
    fun thePlaylistCatalogueSorts() {
        val all = listOf(playlist("B"), playlist("C"), playlist("A"))
        val adapter = PlaylistHorizontalAdapter(click).apply { setItems(all) }
        settle()

        adapter.sort(Constants.PLAYLIST_ORDER_BY_NAME)
        settle()
        assertEquals(listOf("A", "B", "C"), adapter.items.map { it.name })

        adapter.sort(Constants.PLAYLIST_ORDER_BY_RANDOM)
        settle()
        assertEquals("nothing lost or repeated", listOf("A", "B", "C"), adapter.items.mapNotNull { it.name }.sorted())
    }

    // ---- v1 review COMP-6: a chosen sort outlives a refresh --------------------------------------
    // The list emits again (a playlist renamed from its ⋮, a refetch) while the Sort button still
    // names the order chosen: the rows went back to the server's order

    @Test
    fun aRefreshedPlaylistCatalogueKeepsTheChosenOrder() {
        val adapter = PlaylistHorizontalAdapter(click).apply { setItems(listOf(playlist("B"), playlist("C"), playlist("A"))) }
        settle()
        adapter.sort(Constants.PLAYLIST_ORDER_BY_NAME)
        settle()

        adapter.setItems(listOf(playlist("D"), playlist("B"), playlist("A2"), playlist("C")))
        settle()

        assertEquals(listOf("A2", "B", "C", "D"), adapter.items.map { it.name })
    }

    @Test
    fun aRefreshedShuffleKeepsItsPlacesWithNewRowsLast() {
        val adapter = PlaylistHorizontalAdapter(click).apply { setItems((1..20).map { playlist("P$it") }) }
        settle()
        adapter.sort(Constants.PLAYLIST_ORDER_BY_RANDOM)
        settle()
        val shuffled = adapter.items.map { it.name }

        // P7 deleted, P21 added: the others keep their shuffled places
        adapter.setItems((1..21).filter { it != 7 }.map { playlist("P$it") })
        settle()

        assertEquals(shuffled.filter { it != "P7" } + "P21", adapter.items.map { it.name })
    }

    @Test
    fun aRefreshedArtistListKeepsTheChosenOrder() {
        val adapter = ArtistHorizontalAdapter(click).apply { setItems(listOf(artist("B", 2), artist("C", 3), artist("A", 1))) }
        settle()
        adapter.sort(Constants.ARTIST_ORDER_BY_MOST_RECENTLY_STARRED)
        settle()

        adapter.setItems(listOf(artist("A", 1), artist("D", 4), artist("B", 2)))
        settle()

        assertEquals(listOf("D", "B", "A"), adapter.shown())
        // The order they came in stays the search's
        assertEquals(listOf("A", "D", "B"), adapter.items.map { it.name })
    }

    @Test
    fun aRefreshedGenreCatalogueKeepsTheChosenOrder() {
        fun genre(name: String) = Genre().apply { genre = name }
        val adapter = GenreCatalogueAdapter(click).apply { setItems(listOf(genre("Soul"), genre("Jazz"))) }
        adapter.sort(Constants.GENRE_ORDER_BY_NAME)

        adapter.setItems(listOf(genre("Soul"), genre("Blues"), genre("Jazz")))
        settle()

        assertEquals(listOf("Blues", "Jazz", "Soul"), (0 until adapter.itemCount).map { adapter.getItem(it).genre })
    }

    @Test
    fun aRefreshedAlbumListKeepsTheChosenOrderUntilItsOwnIsChosenAgain() {
        val adapter = AlbumHorizontalAdapter(click).apply { setItems(ranked) }
        adapter.sort(Constants.ALBUM_ORDER_BY_YEAR)

        adapter.setItems(ranked + album("D", "Ann", 1980, 4))
        assertEquals(listOf("D", "B", "A", "C"), adapter.names())

        adapter.sort(AlbumHorizontalAdapter.ORDER_AS_LISTED)
        adapter.setItems(ranked)
        assertEquals(listOf("B", "C", "A"), adapter.names())
    }

    // ---- UI-B1: the lists dragged in place ------------------------------------------------------

    private fun sector(id: String, shown: Boolean = true) = HomeSector(id, "Section $id", shown, 0)

    @Test
    fun aDraggedRowMoves() {
        val adapter = HomeSectorHorizontalAdapter().apply { setItems(listOf(sector("a"), sector("b"), sector("c"))) }

        adapter.moveItem(0, 1)

        assertEquals(listOf("b", "a", "c"), adapter.items.map { it.id })
    }

    @Test
    fun aRowDraggedPastSeveralMovesAcrossThem() {
        // As notifyItemMoved draws it: a swap left the rows it passed drawn out of order, and nothing
        // redraws them, the list set on the drop being the same list
        val adapter = HomeSectorHorizontalAdapter().apply { setItems(listOf(sector("a"), sector("b"), sector("c"), sector("d"))) }

        adapter.moveItem(0, 2)

        assertEquals(listOf("b", "c", "a", "d"), adapter.items.map { it.id })
    }

    @Test
    fun aRowWithNoPositionDoesntMove() {
        // A row being laid out again has no position
        val adapter = HomeSectorHorizontalAdapter().apply { setItems(listOf(sector("a"), sector("b"))) }

        adapter.moveItem(-1, 1)
        adapter.moveItem(0, 2)

        assertEquals(listOf("a", "b"), adapter.items.map { it.id })
    }

    @Test
    fun tickingASectionChangesTheOneInTheList() {
        val shown = sector("a")
        val row = firstRow(HomeSectorHorizontalAdapter().apply { setItems(listOf(shown)) })

        row.findViewById<View>(R.id.home_sector_title_check_box).performClick()

        assertEquals(false, shown.isVisible)
    }

    @Test
    fun aPlaylistEditorRowShowsItsSong() {
        val row = firstRow(PlaylistDialogSongHorizontalAdapter().apply { setItems(listOf(Child("s1", title = "A song", artist = "Someone"))) })

        assertEquals("A song", row.findViewById<android.widget.TextView>(R.id.playlist_dialog_song_title_text_view).text.toString())
        assertEquals("Someone", row.findViewById<android.widget.TextView>(R.id.playlist_dialog_album_artist_text_view).text.toString())
    }

    // ---- UI-A5: the player queue's emissions ---------------------------------------------------

    @Test
    fun theSameQueueAgainRedrawsNoSong() {
        mockStatic(MediaManager::class.java).use {
            val adapter = PlayerSongQueueAdapter(click).apply { setItems(listOf(Child("s1", title = "One"), Child("s2", title = "Two"))) }
            val whole = mutableListOf<String>()
            adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
                override fun onChanged() { whole += "everything" }
            })

            adapter.setItems(listOf(Child("s1", title = "One"), Child("s2", title = "Two")))

            assertEquals(emptyList<String>(), whole)
        }
    }

    // ---- K19: taps, long presses and the ⋮ -----------------------------------------------------

    @Test
    fun aPlaylistRowsTapLongPressAndMoreButton() {
        val row = firstRow(PlaylistHorizontalAdapter(click).apply { setItems(listOf(playlist("P"))) })

        row.performClick()
        row.performLongClick()
        row.findViewById<View>(R.id.playlist_more_button).performClick()

        assertEquals(listOf("playlist", "playlist menu", "playlist menu"), calls)
    }

    @Test
    fun anArtistRowsTapLongPressAndMoreButton() {
        val row = firstRow(ArtistHorizontalAdapter(click).apply { setItems(listOf(artist("A", null))) })

        row.performClick()
        row.performLongClick()
        row.findViewById<View>(R.id.artist_more_button).performClick()

        assertEquals(listOf("artist", "artist menu", "artist menu"), calls)
    }

    @Test
    fun aShareRowsTapLongPressAndMoreButton() {
        val share = Share().apply { id = "sh-1"; description = "Shared" }
        val row = firstRow(ShareHorizontalAdapter(click).apply { setItems(listOf(share)) })

        row.performClick()
        row.performLongClick()
        row.findViewById<View>(R.id.share_button).performClick()

        assertEquals(listOf("share", "share menu", "share menu"), calls)
    }

    @Test
    fun aGenresLongPressOpensItsMenu() {
        val row = firstRow(GenreCatalogueAdapter(click).apply { setItems(listOf(Genre().apply { genre = "Jazz" })) })

        row.performLongClick()

        assertEquals(listOf("genre menu"), calls)
    }

    @Test
    fun aChooserRowNamesTheOwnerOfAnotherUsersPlaylistOnly() {
        // An admin may add to another user's: two users' playlists may share a name
        com.cappielloantonio.tempo.util.Preferences.setUser("Me")
        try {
            fun count(owner: String?) = firstRow(PlaylistDialogHorizontalAdapter(click).apply { setItems(listOf(playlist("P").apply { this.owner = owner })) })
                .findViewById<android.widget.TextView>(R.id.playlist_dialog_count_text_view).text.toString()

            assertTrue(count("anna").endsWith(" · by anna"))
            assertFalse(count("me").contains("by"))
            assertFalse(count(null).contains("by"))
        } finally {
            com.cappielloantonio.tempo.util.Preferences.setUser(null)
        }
    }

    @Test
    fun aRowInThePlaylistChooserPicksThePlaylist() {
        val row = firstRow(PlaylistDialogHorizontalAdapter(click).apply { setItems(listOf(playlist("P"))) })

        row.performClick()

        assertEquals(listOf("playlist"), calls)
    }

    // A diff rebind doesn't recycle the row, so it must not keep the cover of the share before (v1 review COMP-9)
    @Test
    fun aShareWithNoEntriesDoesntKeepTheCoverBefore() = with(screens) {
        val adapter = ShareHorizontalAdapter(click).apply { setItems(listOf(Share().apply { id = "sh-1"; description = "Shared" })) }
        settle()
        val list = list(adapter)
        list.itemAnimator = null
        val cover = list.row<RecyclerView.ViewHolder>(0).itemView.findViewById<android.widget.ImageView>(R.id.share_cover_image_view)
        val before = android.graphics.drawable.ColorDrawable(android.graphics.Color.RED)
        cover.setImageDrawable(before)

        adapter.notifyItemChanged(0)
        list.layOut()
        settle()

        org.junit.Assert.assertNotSame(before, list.row<RecyclerView.ViewHolder>(0).itemView.findViewById<android.widget.ImageView>(R.id.share_cover_image_view).drawable)
    }

    // A pooled row that showed a recent search's icon must show the next cover untinted (v1 review COMP-8)
    @Test
    fun aRecentRowDropsTheIconTintForACover() = with(screens) {
        val activity = activity().get()
        val page = androidx.fragment.app.Fragment()
        activity.supportFragmentManager.beginTransaction().add(page, "page").commitNow()
        val binders = com.cappielloantonio.tempo.ui.search.SearchRowBinders(page, org.mockito.Mockito.mock(com.cappielloantonio.tempo.viewmodel.SearchViewModel::class.java), org.mockito.Mockito.mock(com.cappielloantonio.tempo.ui.search.SearchRowBinders.Actions::class.java))
        val view = android.view.LayoutInflater.from(activity).inflate(R.layout.item_search_recent, android.widget.FrameLayout(activity), false)
        val cover = view.findViewById<android.widget.ImageView>(R.id.search_recent_cover)

        binders.recent(RecentItem(RecentItem.Kind.QUERY, "q", "tango")).bind.accept(view)
        org.junit.Assert.assertNotNull(cover.imageTintList)
        binders.recent(RecentItem(RecentItem.Kind.ARTIST, "ar-1", "Astor", null, "cover-1")).bind.accept(view)

        org.junit.Assert.assertNull(cover.imageTintList)
    }

    // ViewPager2 reuses a page that left the screen: it must zoom again from the start (v1 review COMP-12)
    @Test
    fun aDiscoverPageThatLeavesStartsItsZoomAgain() = with(screens) {
        val adapter = DiscoverSongAdapter(click).apply { setItems(listOf(Child(id = "s-1"))) }
        settle()
        val holder = list(adapter).row<BindingListAdapter.Holder<com.cappielloantonio.tempo.databinding.ItemHomeDiscoverSongBinding>>(0)
        holder.item.discoverSongCoverImageView.scaleX = 1.4f
        holder.item.discoverSongCoverImageView.scaleY = 1.4f

        adapter.onViewDetachedFromWindow(holder)

        assertEquals(1f, holder.item.discoverSongCoverImageView.scaleX)
        assertEquals(1f, holder.item.discoverSongCoverImageView.scaleY)
    }
}

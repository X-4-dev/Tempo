package com.cappielloantonio.tempo.ui.fragment

import com.cappielloantonio.tempo.model.QueueSource
import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.glide.CoverPriority
import com.bumptech.glide.Priority
import com.cappielloantonio.tempo.model.HomeSector
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPopupMenu

/**
 * Home's music tab in the running app (Robolectric, MainActivity): sections filled by their
 * answers (or from the play history), hidden when empty, and what their taps play or open.
 */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class HomeTabMusicFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private var library: com.cappielloantonio.tempo.testing.InMemoryLibrary? = null

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        // The songs the play history and the starred answers below name are synced: the sections the
        // server ranks show only synced items (plan deviation 22)
        library = com.cappielloantonio.tempo.testing.InMemoryLibrary().apply {
            stored(songs = listOf("a", "b", "last month", "old", "once", "this week", "three weeks ago", "thrice", "twice", "s1", "s2"))
        }
    }

    @After
    fun tearDown() {
        library?.close()
        screen.close()
    }

    /** A synced library for Home's library sections (plan deviation 16), seeded before launch. */
    private fun synced(block: com.cappielloantonio.tempo.testing.InMemoryLibrary.Seed.() -> Unit) {
        library!!.seed(block)
    }

    private fun view(id: Int): View = screen.activity.findViewById(id)

    private fun list(id: Int): RecyclerView = (view(id) as RecyclerView).apply {
        measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(5000, View.MeasureSpec.EXACTLY))
        layout(0, 0, 1080, 5000)
    }

    private fun RecyclerView.titles(): List<String> = (0 until adapter!!.itemCount).map {
        findViewHolderForAdapterPosition(it)!!.itemView.findViewById<TextView>(R.id.search_result_song_title_text_view).text.toString()
    }

    private fun song(id: String) = Child(id).apply { title = "Song $id"; artist = "Someone"; duration = 200 }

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

    // ---- Loading order ---------------------------------------------------------------------------

    @Test
    fun sectionsAskTheServerInTheOrderTheyAreArranged() {
        // The sections the server ranks; the library sections read the local copy, and so does Last
        // played once a listening check has run (before it, it asks the local copy first, so it comes later)
        Preferences.setHomeSectorList(listOf(
            HomeSector(Constants.HOME_SECTOR_MOST_PLAYED, "Most played", true, 0),
            HomeSector(Constants.HOME_SECTOR_LAST_PLAYED, "Last played", true, 1),
        ))
        screen.launch()
        screen.idle()

        assertEquals(listOf("frequent", "recent"), screen.server.calls("getAlbumList2").map { it.arg<String>(0) }.take(2))
    }

    // Shares refreshes itself each time Home resumes, and used to whether shown or not
    @Test
    fun anUntickedSharesSectionIsNotRefreshedOnResume() {
        screen.store.edit().putBoolean("share", true).apply()
        Preferences.setHomeSectorList(listOf(
            HomeSector(Constants.HOME_SECTOR_MOST_PLAYED, "Most played", true, 0),
            HomeSector(Constants.HOME_SECTOR_SHARED, "Shares", false, 1),
        ))
        screen.launch()
        screen.idleFor(500)

        assertEquals(0, screen.server.count("getShares"))
    }

    @Test
    fun aSharesSectionShownIsRefreshedOnResume() {
        screen.store.edit().putBoolean("share", true).apply()
        screen.launch()
        screen.idleFor(500)

        assertTrue(screen.server.count("getShares") >= 1)
    }

    @Test
    fun aSectionUntickedInTheRearrangementAsksNothing() {
        Preferences.setHomeSectorList(listOf(
            HomeSector(Constants.HOME_SECTOR_MOST_PLAYED, "Most played", true, 0),
            HomeSector(Constants.HOME_SECTOR_LAST_PLAYED, "Last played", false, 1),
        ))
        screen.launch()

        val asked = screen.server.calls("getAlbumList2").map { it.arg<String>(0) }
        assertTrue("frequent" in asked)
        assertTrue("recent" !in asked)
    }

    @Test
    fun theFirstTwoSectionsCoversLoadFirst() {
        Preferences.setHomeSectorList(listOf(
            HomeSector(Constants.HOME_SECTOR_RECENTLY_ADDED, "Recently added", true, 0),
            HomeSector(Constants.HOME_SECTOR_MOST_PLAYED, "Most played", false, 1),
            HomeSector(Constants.HOME_SECTOR_MADE_FOR_YOU, "Made for you", true, 2),
            HomeSector(Constants.HOME_SECTOR_LAST_PLAYED, "Last played", true, 3),
        ))
        screen.launch()

        // The hidden section doesn't count: the first two on screen are Recently added and Made for you
        assertEquals(Priority.HIGH, CoverPriority.of((view(R.id.recently_added_albums_recycler_view) as RecyclerView).adapter))
        assertEquals(Priority.HIGH, CoverPriority.of((view(R.id.similar_tracks_recycler_view) as RecyclerView).adapter))
        assertEquals(Priority.NORMAL, CoverPriority.of((view(R.id.recently_played_albums_recycler_view) as RecyclerView).adapter))
    }

    // ---- Your top songs ------------------------------------------------------------------------

    private fun played(id: String, daysAgo: Int) = Chronology(id).apply {
        title = "Song $id"; artist = "Someone"; server = "srv-1"; timestamp = System.currentTimeMillis() - daysAgo * 86_400_000L
    }

    @Test
    fun topSongsAreThisWeeksMostPlayed() {
        listOf(played("once", 1), played("thrice", 2), played("thrice", 3), played("thrice", 4), played("twice", 1), played("twice", 5), played("last month", 20))
            .forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()

        assertEquals(View.VISIBLE, view(R.id.home_grid_tracks_sector).visibility)
        assertEquals(listOf("Song thrice", "Song twice", "Song once"), list(R.id.top_songs_recycler_view).titles())
    }

    @Test
    fun homesTopSongsFromHistoryShowOnlySyncedSongs() {
        listOf(played("not synced", 1), played("not synced", 2), played("once", 1))
            .forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()

        assertEquals(listOf("Song once"), list(R.id.top_songs_recycler_view).titles())
    }

    @Test
    fun withNoPlaysThisWeekTopSongsAreHidden() {
        screen.database.db.chronologyDao().insert(played("old", 30))
        screen.launch()

        assertEquals(View.GONE, view(R.id.home_grid_tracks_sector).visibility)
    }

    @Test
    fun tappingATopSongPlaysTheListFromIt() {
        listOf(played("a", 1), played("a", 2), played("b", 1)).forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()

        list(R.id.top_songs_recycler_view).findViewHolderForAdapterPosition(1)!!.itemView.performClick()
        screen.idle()

        assertEquals(listOf("a", "b") to 1, queued())
        assertEquals(QueueSource(QueueSource.Type.SONG_LIST, "top_songs", screen.activity.getString(R.string.home_title_top_songs)), queuedSource)
    }

    @Test
    fun theMenuSwitchesTopSongsToLastMonth() {
        listOf(played("this week", 1), played("three weeks ago", 21), played("three weeks ago", 22)).forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()
        assertEquals(listOf("Song this week"), list(R.id.top_songs_recycler_view).titles())

        view(R.id.grid_tracks_pre_text_view).performClick()
        val menu = ShadowPopupMenu.getLatestPopupMenu()
        shadowOf(menu).onMenuItemClickListener.onMenuItemClick(menu.menu.findItem(R.id.menu_last_month_name))
        screen.idle()

        assertEquals(screen.activity.getString(R.string.home_title_last_month), (view(R.id.grid_tracks_pre_text_view) as TextView).text.toString())
        assertEquals(listOf("Song three weeks ago", "Song this week"), list(R.id.top_songs_recycler_view).titles())
    }

    // ---- Discovery -----------------------------------------------------------------------------

    @Test
    fun shuffleAllPlaysAHundredRandomSongs() {
        synced {
            album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al", name = "Al"))
            (1..150).forEach { song(com.cappielloantonio.tempo.library.db.SongRow(id = "r$it", albumId = "al", title = "Song r$it")) }
        }
        screen.launch()

        view(R.id.discovery_text_view_clickable).performClick()
        screen.idle()

        val (songs, start) = queued()
        assertEquals(100, songs.size)
        assertEquals(0, start)
        assertEquals(0, screen.server.count("getRandomSongs"))
    }

    // ---- New releases --------------------------------------------------------------------------

    private val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)

    private fun syncedAlbums(vararg names: String, year: Int = thisYear) = synced {
        names.forEachIndexed { i, n -> album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al-$n", name = n, albumArtist = "Someone", maxYear = year, createdAt = i + 1L)) }
    }

    @Test
    fun newReleasesShowThisYearsAlbumsAndSeeAllOpensTheList() {
        syncedAlbums("Fresh", "Newer")
        screen.launch()

        assertEquals(View.VISIBLE, view(R.id.home_new_releases_sector).visibility)
        assertEquals(2, (view(R.id.new_releases_recycler_view) as RecyclerView).adapter!!.itemCount)

        view(R.id.new_releases_text_view_clickable).performClick()
        screen.idle()

        assertEquals(R.id.albumListPageFragment, screen.destination)
        assertEquals(Constants.ALBUM_NEW_RELEASES, screen.page.requireArguments().getString(Constants.ALBUM_NEW_RELEASES))
    }

    // ---- Long press on a title refreshes its section (owner's request 2026-10-19) ---------------

    private fun longPress(id: Int) {
        assertTrue(view(id).performLongClick())
        library!!.idle()
        screen.idle()
    }

    @Test
    fun longPressingNewReleasesShowsAlbumsSyncedSince() {
        syncedAlbums("Fresh")
        screen.launch()
        assertEquals(1, (view(R.id.new_releases_recycler_view) as RecyclerView).adapter!!.itemCount)

        synced { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al-Newer", name = "Newer", albumArtist = "Someone", maxYear = thisYear, createdAt = 5L)) }
        longPress(R.id.new_releases_text_view_refreshable)

        assertEquals(2, (view(R.id.new_releases_recycler_view) as RecyclerView).adapter!!.itemCount)
    }

    @Test
    fun longPressingFlashbackShowsDecadesSyncedSince() {
        syncedAlbums("Nineties", year = 1995)
        screen.launch()
        assertEquals(1, (view(R.id.years_recycler_view) as RecyclerView).adapter!!.itemCount)

        synced { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al-Seventies", name = "Seventies", albumArtist = "Someone", maxYear = 1975, createdAt = 5L)) }
        longPress(R.id.flashback_text_view_refreshable)

        // The 1970s and 1990s: only decades with music, so no empty 1980s
        assertEquals(2, (view(R.id.years_recycler_view) as RecyclerView).adapter!!.itemCount)
    }

    @Test
    fun longPressingTopSongsShowsSongsSyncedSince() {
        listOf(played("late", 1), played("late", 3), played("once", 2)).forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()
        assertEquals(listOf("Song once"), list(R.id.top_songs_recycler_view).titles())

        library!!.stored(songs = listOf("late"))
        longPress(R.id.grid_tracks_text_view)

        assertEquals(listOf("Song late", "Song once"), list(R.id.top_songs_recycler_view).titles())
    }

    @Test
    fun longPressingTopSongsKeepsThePeriodChosen() {
        listOf(played("this week", 1), played("three weeks ago", 21), played("three weeks ago", 22)).forEach(screen.database.db.chronologyDao()::insert)
        screen.launch()
        view(R.id.grid_tracks_pre_text_view).performClick()
        val menu = ShadowPopupMenu.getLatestPopupMenu()
        shadowOf(menu).onMenuItemClickListener.onMenuItemClick(menu.menu.findItem(R.id.menu_last_month_name))
        screen.idle()

        longPress(R.id.grid_tracks_text_view)

        assertEquals(listOf("Song three weeks ago", "Song this week"), list(R.id.top_songs_recycler_view).titles())
    }

    @Test
    fun longPressingPinnedPlaylistsAsksTheServerAgain() {
        screen.launch()
        // Answered: one still on its way is joined, but an answer is kept for 30 s
        screen.server.last("getPlaylists").reply { }
        screen.idle()
        val asked = screen.server.count("getPlaylists")

        longPress(R.id.pinned_playlists_text_view)

        assertEquals(asked + 1, screen.server.count("getPlaylists"))
    }

    // New releases were song-style rows with a ⋮ button; they are album covers now, as Recently added (UI refresh §5.2)
    @Test
    fun newReleasesAreAlbumCovers() {
        syncedAlbums("Fresh", "Newer")
        screen.launch()

        val releases = list(R.id.new_releases_recycler_view)
        assertTrue(releases.adapter is com.cappielloantonio.tempo.ui.adapter.AlbumAdapter)
        val first = releases.findViewHolderForAdapterPosition(0)!!.itemView
        assertNotNull(first.findViewById<View>(R.id.album_cover_image_view))
        assertNull(first.findViewById<View>(R.id.album_more_button))
    }

    @Test
    fun noNewReleasesHidesTheSection() {
        syncedAlbums("Old", year = thisYear - 3)
        screen.launch()

        assertEquals(View.GONE, view(R.id.home_new_releases_sector).visibility)
    }

    // ---- Starred -------------------------------------------------------------------------------

    @Test
    fun starredSectionsShowWhatIsStarredAndHideTheRest() {
        screen.launch()
        screen.server.last("getStarred2").reply { it.starred2 = Starred2().apply { songs = listOf(song("s1"), song("s2")) } }
        screen.idle()

        assertEquals(View.VISIBLE, view(R.id.starred_tracks_sector).visibility)
        assertEquals(View.GONE, view(R.id.starred_albums_sector).visibility)
        assertEquals(View.GONE, view(R.id.starred_artists_sector).visibility)
        assertTrue(list(R.id.starred_tracks_recycler_view).titles().containsAll(listOf("Song s1", "Song s2")))
    }

    @Test
    fun seeAllOnStarredTracksOpensTheStarredSongs() {
        screen.launch()
        screen.server.last("getStarred2").reply { it.starred2 = Starred2().apply { songs = listOf(song("s1")) } }
        screen.idle()

        view(R.id.starred_tracks_text_view_clickable).performClick()
        screen.idle()

        assertEquals(R.id.songListPageFragment, screen.destination)
        assertEquals(Constants.MEDIA_STARRED, screen.page.requireArguments().getString(Constants.MEDIA_STARRED))
    }

    private fun dp(value: Int) = Math.round(value * screen.activity.resources.displayMetrics.density)

    @Test
    fun withNoPlayerHomeEndsJustAboveTheBottomBar() {
        // It kept room for the mini-player too, a gap under Reorganize (owner, 2026-10-22)
        screen.launch()
        screen.idleFor(200)

        assertEquals(dp(80 + 16), view(R.id.home_linear_layout_container).paddingBottom)
    }

    @Test
    fun theMiniPlayerPushesTheEndOfHomeUp() {
        screen.queued("Afrodisia")
        screen.launch()
        screen.idleFor(1_000)

        assertEquals(dp(136 + 16), view(R.id.home_linear_layout_container).paddingBottom)
    }
}

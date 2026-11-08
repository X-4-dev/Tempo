package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import android.os.Looper
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.database.dao.DownloadDao
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.search.RecentItem
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.search.SearchSpec
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.Status
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode
import java.time.Duration

/** The unified search page's state: typing, kinds, scopes, pages, counts and the recent list. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var prefs: FakePreferences
    private lateinit var database: FakeDatabase
    private var library: InMemoryLibrary? = null
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        prefs = FakePreferences.installOn(server.app)
        database = FakeDatabase()
        viewModel = SearchViewModel(mock(Application::class.java), androidx.lifecycle.SavedStateHandle())
    }

    @After
    fun tearDown() {
        library?.close()
        database.close()
        server.close()
        FreshProcess.reset()
    }

    private fun library(ready: Set<Stage> = Stage.values().toSet(), songs: Int = 3): InMemoryLibrary {
        val lib = InMemoryLibrary(ready)
        lib.seed {
            artist(ArtistRow(id = "queen", name = "Queen", sortName = "queen"))
            album(AlbumRow(id = "q2", name = "Queen II", sortName = "queen ii", albumArtistId = "queen"))
            repeat(songs) { song(SongRow(id = "s$it", albumId = "q2", title = "Queen song %03d".format(it), sortTitle = "queen song %03d".format(it), artistId = "queen")) }
        }
        // Searches wait until the test runs them
        lib.holdReads()
        library = lib
        return lib
    }

    private fun runSearches() {
        val lib = library!!
        while (lib.heldReads > 0) lib.runHeldRead()
    }

    private fun afterTyping() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SearchViewModel.TYPING_DELAY_MS))

    private fun statuses(): MutableList<Status> = mutableListOf<Status>().also { list -> viewModel.status.observeForever { list += it } }

    @Test
    fun nothingTypedShowsTheStartPage() {
        library()
        viewModel.start(null, null, null)
        runSearches()

        assertEquals(Status.START, viewModel.status.value)
        assertNull(viewModel.results.value)
    }

    @Test
    fun typingSearchesOnceItPauses() {
        library()
        viewModel.start(null, null, null)
        runSearches()
        val seen = statuses()

        viewModel.setText("q")
        viewModel.setText("qu")
        viewModel.setText("queen")
        assertEquals("nothing searched while typing", 0, library!!.heldReads)
        afterTyping()
        assertEquals("one search for the three keys", 1, library!!.heldReads)
        runSearches()

        assertEquals(Status.RESULTS, viewModel.status.value)
        val overview = viewModel.results.value!!.overview!!
        assertEquals("queen", (overview.top as ArtistID3).id)
        assertEquals(3, overview.songs.total)
        assertEquals(listOf(Status.START, Status.SEARCHING, Status.RESULTS), seen)
    }

    @Test
    fun theSearchKeyAndARecentSearchSearchAtOnceAndAreRemembered() {
        library()
        viewModel.start(null, null, null)

        viewModel.searchNow("queen")
        runSearches()

        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(listOf(RecentItem.query("queen")), viewModel.recents.value)
    }

    @Test
    fun aNewerSearchReplacesOneStillWaiting() {
        library()
        viewModel.start(null, null, null)
        val seen = statuses()

        viewModel.searchNow("song 001")
        viewModel.searchNow("queen ii")
        runSearches()

        assertEquals("q2", (viewModel.results.value!!.overview!!.top as AlbumID3).id)
        assertEquals("the first search never answered", listOf(Status.START, Status.SEARCHING, Status.SEARCHING, Status.RESULTS), seen)
    }

    @Test
    fun songsWithoutWordsOrFiltersAskForThemInsteadOfListingEverySong() {
        library()
        viewModel.start(null, SearchType.SONGS, null)
        runSearches()
        assertEquals(Status.HINT, viewModel.status.value)

        viewModel.setFilters(SearchFilters(genres = setOf("None")))
        runSearches()
        assertEquals(Status.NO_RESULTS, viewModel.status.value)
    }

    @Test
    fun beforeTheLibraryIsSyncedTheSearchSaysSo() {
        library(ready = setOf(Stage.ARTISTS))
        viewModel.start(null, null, null)
        // The start page's recent list
        runSearches()

        viewModel.searchNow("queen")

        assertEquals(Status.NOT_SYNCED, viewModel.status.value)
        assertEquals(0, library!!.heldReads)
    }

    @Test
    fun aSearchThatCannotBeReadSaysSo() {
        library().db.openHelper.writableDatabase.execSQL("DROP TABLE artist_fts")
        viewModel.start(null, null, null)

        viewModel.searchNow("queen")
        runSearches()

        assertEquals(Status.FAILED, viewModel.status.value)
    }

    @Test
    fun oneKindIsReadAPageAtATime() {
        library(songs = SearchViewModel.PAGE + 5)
        viewModel.start(null, SearchType.SONGS, null)
        viewModel.searchNow("queen")
        runSearches()

        val first = viewModel.results.value!!
        assertEquals(SearchViewModel.PAGE, first.items.size)
        assertEquals(SearchViewModel.PAGE + 5, first.total)

        viewModel.loadMore()
        viewModel.loadMore()
        runSearches()

        val all = viewModel.results.value!!
        assertEquals("one page added, not two", SearchViewModel.PAGE + 5, all.items.size)
        assertEquals("s0", (all.items.first() as Child).id)
        assertEquals(false, all.hasMore())
    }

    @Test
    fun aPageForAnOlderSearchIsDropped() {
        library(songs = SearchViewModel.PAGE + 5)
        viewModel.start(null, SearchType.SONGS, null)
        viewModel.searchNow("queen")
        runSearches()

        viewModel.loadMore()
        viewModel.searchNow("song 001")
        runSearches()

        assertEquals(listOf("s1"), viewModel.results.value!!.items.map { (it as Child).id })
    }

    @Test
    fun aScopeStartsOnAKindItHoldsAndCanBeLeft() {
        library()
        viewModel.start(SearchScope.album("Queen II", "q2"), null, null)
        runSearches()

        assertEquals(SearchType.SONGS, viewModel.current().type)
        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(3, viewModel.results.value!!.total)

        viewModel.clearScope()
        runSearches()
        assertNull(viewModel.current().scope)
        assertEquals("songs with neither words nor filters", Status.HINT, viewModel.status.value)
    }

    @Test
    fun theDownloadedFilterReadsTheDownloadsList() {
        `when`(database.dao(DownloadDao::class.java).every).thenReturn(listOf(
            Download("s1").apply { downloadState = 1 },
            Download("s2").apply { downloadState = 0 },
        ))
        library()
        viewModel.start(null, SearchType.SONGS, null)

        viewModel.setFilters(SearchFilters(downloaded = true))
        runSearches()

        assertEquals("a download still on its way isn't downloaded", listOf("s1"), viewModel.results.value!!.items.map { (it as Child).id })
    }

    @Test
    fun theFilterSheetCountsTheResultsItWouldShow() {
        library()
        viewModel.start(null, null, null)
        var counted: Int? = null

        viewModel.count(SearchSpec("queen"), { counted = it })
        runSearches()
        // 1 artist + 1 album + 3 songs
        assertEquals(5, counted)

        viewModel.count(SearchSpec(type = SearchType.SONGS), { counted = it })
        assertEquals(-1, counted)
    }

    @Test
    fun playAllQueuesTheSongsFound() {
        library()
        viewModel.start(null, SearchType.ALBUMS, null)
        viewModel.searchNow("song 002")
        runSearches()
        var songs: List<Child>? = null

        viewModel.songsToPlay { songs = it }
        runSearches()

        assertEquals(listOf("s2"), songs!!.map { it.id })
    }

    // UI-C6: the page asked the library's database for these itself
    @Test
    fun aSongTappedInTheResultsIsReadFromTheLocalCopy() {
        library()
        var song: Child? = null
        var missing: Child? = Child("not yet")

        viewModel.localSong("s1") { song = it }
        viewModel.localSong("gone") { missing = it }
        runSearches()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Queen song 001", song!!.title)
        assertEquals(null, missing)
    }

    @Test
    fun anAlbumsSongsAreReadFromTheLocalCopy() {
        library()
        var songs: List<Child>? = null

        viewModel.albumSongs("q2") { songs = it }
        runSearches()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("s0", "s1", "s2"), songs!!.map { it.id }.sorted())
    }

    @Test
    fun thePlaylistsKindWaitsForTheServersPlaylistsInsteadOfFindingNone() {
        library()
        viewModel.start(null, SearchType.PLAYLISTS, null)
        runSearches()
        // Before the answer: searching, not "no results"
        assertEquals(Status.SEARCHING, viewModel.status.value)

        server.only("getPlaylists").reply {
            it.playlists = com.cappielloantonio.tempo.subsonic.models.Playlists(
                listOf(com.cappielloantonio.tempo.subsonic.models.Playlist("p1").apply { name = "Tango nights" }))
        }
        shadowOf(Looper.getMainLooper()).idle()
        runSearches()

        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(listOf("p1"), viewModel.results.value!!.items.map { (it as com.cappielloantonio.tempo.subsonic.models.Playlist).id })
    }

    // v1 review VM-3: a failure read as "no playlists", "No results" for the rest of the visit
    @Test
    fun playlistsThatCouldNotBeLoadedSayFailedAndAreAskedForAgain() {
        library()
        viewModel.start(null, SearchType.PLAYLISTS, null)
        runSearches()

        server.only("getPlaylists").fail()
        shadowOf(Looper.getMainLooper()).idle()
        runSearches()
        assertEquals(Status.FAILED, viewModel.status.value)

        // The next search asks again, and finds them
        viewModel.setText("tango")
        afterTyping()
        runSearches()
        assertEquals(2, server.count("getPlaylists"))
        server.last("getPlaylists").reply {
            it.playlists = com.cappielloantonio.tempo.subsonic.models.Playlists(
                listOf(com.cappielloantonio.tempo.subsonic.models.Playlist("p1").apply { name = "Tango nights" }))
        }
        shadowOf(Looper.getMainLooper()).idle()
        runSearches()

        assertEquals(Status.RESULTS, viewModel.status.value)
        assertEquals(listOf("p1"), viewModel.results.value!!.items.map { (it as com.cappielloantonio.tempo.subsonic.models.Playlist).id })
    }

    @Test
    fun aLongScopeListComesBackFromItsFile() {
        library()
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val ids = List(com.cappielloantonio.tempo.search.ScopeStore.INLINE + 1) { "s$it" }
        val slim = com.cappielloantonio.tempo.search.ScopeStore.slim(context, SearchScope.songs("Big playlist", ids))!!
        val withFile = SearchViewModel(context, androidx.lifecycle.SavedStateHandle())

        withFile.start(slim, null, null)

        assertEquals(ids, withFile.current().scope!!.ids)
    }

    @Test
    fun theChosenKindFiltersAndSortOutliveTheProcess() {
        // VM-10: a new view model after process death starts from the saved state, not the page's arguments
        library()
        val saved = androidx.lifecycle.SavedStateHandle()
        val before = SearchViewModel(mock(Application::class.java), saved)
        before.start(null, null, null)
        before.setType(SearchType.ALBUMS)
        before.setFilters(SearchFilters(starred = true, genres = setOf("Rock")))
        before.setSort(com.cappielloantonio.tempo.search.SearchSort.YEAR)
        before.searchNow("queen")
        runSearches()

        val after = SearchViewModel(mock(Application::class.java), saved)
        after.start(null, null, null)

        assertEquals(before.current(), after.current())
    }

    @Test
    fun aLongScopeIsSavedByItsFileAndReadBack() {
        library()
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val ids = List(com.cappielloantonio.tempo.search.ScopeStore.INLINE + 1) { "s$it" }
        val slim = com.cappielloantonio.tempo.search.ScopeStore.slim(context, SearchScope.songs("Big playlist", ids))!!
        val saved = androidx.lifecycle.SavedStateHandle()
        SearchViewModel(context, saved).apply { start(slim, null, null); setType(SearchType.ALBUMS) }

        assertEquals("only the file's name is saved", emptyList<String>(), saved.get<SearchSpec>(SearchViewModel.KEY_SPEC)!!.scope!!.ids)
        val after = SearchViewModel(context, saved)
        after.start(slim, null, null)

        assertEquals(ids, after.current().scope!!.ids)
        assertEquals(SearchType.ALBUMS, after.current().type)
    }

    @Test
    fun theRecentListKeepsWhatWasOpened() {
        library()
        viewModel.start(null, null, null)
        assertEquals(emptyList<RecentItem>(), viewModel.recents.value)
        viewModel.remember(RecentItem.query("queen"))
        viewModel.remember(RecentItem.query("abba"))

        viewModel.remember(RecentItem(RecentItem.Kind.ARTIST, "queen", "Queen", "Artist"))
        viewModel.forget(RecentItem.query("abba"))
        assertEquals(listOf("Queen", "queen"), viewModel.recents.value!!.map { it.title })

        viewModel.forgetAll()
        assertEquals(emptyList<RecentItem>(), viewModel.recents.value)
    }

    // ---- Plays (UI-D: the page's, before) ----

    @Test
    fun anAlbumsPlayStartsItsSongsInOrderOnceRead() {
        library()
        viewModel.start(null, null, null)
        val media = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.service.MediaManager::class.java)
        try {
            val browser = com.google.common.util.concurrent.SettableFuture.create<androidx.media3.session.MediaBrowser>()
            var shown = 0
            viewModel.playAlbum({ browser }, AlbumID3().apply { id = "q2"; name = "Queen II" }) { shown++ }
            runSearches()
            shadowOf(Looper.getMainLooper()).idle()

            media.verify {
                com.cappielloantonio.tempo.service.MediaManager.startQueue(org.mockito.ArgumentMatchers.eq(browser),
                    org.mockito.ArgumentMatchers.argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s0", "s1", "s2") },
                    org.mockito.ArgumentMatchers.eq(0),
                    org.mockito.ArgumentMatchers.eq(com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.ALBUM, "q2", "Queen II")))
            }
            assertEquals(1, shown)
        } finally {
            media.close()
        }
    }

    @Test
    fun aPlayWhoseSongsAreReadAfterARotationStartsThroughTheNewScreensBrowser() {
        library()
        viewModel.start(null, null, null)
        val media = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.service.MediaManager::class.java)
        try {
            val tapped = com.google.common.util.concurrent.SettableFuture.create<androidx.media3.session.MediaBrowser>()
            val rotated = com.google.common.util.concurrent.SettableFuture.create<androidx.media3.session.MediaBrowser>()
            var asked = 0
            // The page's MediaActions.Later: the tapped screen's browser at the tap, the new screen's
            // once the screen has turned (the old one isn't kept for the read)
            viewModel.playAlbum({ if (asked++ == 0) tapped else rotated }, AlbumID3().apply { id = "q2"; name = "Queen II" }) {}
            runSearches()
            shadowOf(Looper.getMainLooper()).idle()

            media.verify {
                com.cappielloantonio.tempo.service.MediaManager.startQueue(org.mockito.ArgumentMatchers.eq(rotated),
                    org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.any())
            }
        } finally {
            media.close()
        }
    }

    @Test
    fun aPlayTappedWithNoBrowserStartsNothing() {
        library()
        viewModel.start(null, null, null)
        val media = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.service.MediaManager::class.java)
        try {
            var shown = 0
            // The page has no view, so no browser, at the tap itself
            viewModel.playArtist({ null }, ArtistID3().apply { id = "queen"; name = "Queen" }) { shown++ }
            runSearches()
            shadowOf(Looper.getMainLooper()).idle()

            media.verifyNoInteractions()
            assertEquals(0, shown)
        } finally {
            media.close()
        }
    }
}

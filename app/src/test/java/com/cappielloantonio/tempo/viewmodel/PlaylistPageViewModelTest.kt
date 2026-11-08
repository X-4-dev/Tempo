package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.repository.PlaylistRepository
import com.cappielloantonio.tempo.repository.ShownPlaylist
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Playlist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.function.Consumer

class PlaylistPageViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val playlists = mock(PlaylistRepository::class.java)
    private val songs = MutableLiveData<ShownPlaylist>()
    private val pins = MutableLiveData<List<Playlist>>()
    // removeSongFromPlaylist calls waiting for the server
    private val removals = mutableListOf<Consumer<Boolean>>()

    private lateinit var viewModel: PlaylistPageViewModel
    private val playlist = Playlist("p")

    // Whether the server's songs count as arrived at once; off to test the songs kept from a last visit
    private var serverAnswersAtOnce = true
    private val onCurrent = mutableListOf<Runnable>()
    private val onFailed = mutableListOf<Runnable>()

    @Before
    fun setUp() {
        `when`(playlists.getShownPlaylistSongsKeptFirst(anyString(), any(), any())).thenAnswer {
            val current = it.getArgument<Runnable>(1)
            if (serverAnswersAtOnce) current.run() else {
                onCurrent.add(current)
                onFailed.add(it.getArgument(2))
            }
            songs
        }
        `when`(playlists.getPinnedPlaylists()).thenReturn(pins)
        doAnswer {
            removals.add(it.getArgument(3))
            null
        }.`when`(playlists).removeSongFromPlaylist(anyString(), any(), anyInt(), any())
        viewModel = PlaylistPageViewModel(mock(Application::class.java), playlists)
        viewModel.setPlaylist(playlist)
        // The page observes its list
        viewModel.playlistSongLiveList.observeForever { }
    }

    @After
    fun tearDown() {
    }

    private fun repository() = playlists

    private fun sized(vararg seconds: Int) = seconds.mapIndexed { i, length -> Child(id = "s$i").apply { duration = length } }

    // Y2: the server adds up exact lengths, songs carry whole seconds: 2000 songs came to 16 minutes less
    @Test
    fun aWholePlaylistShowsTheLengthItsRowShows() {
        playlist.songCount = 2
        playlist.duration = 1769

        assertEquals(1769L, viewModel.shownSeconds(sized(884, 884)))
    }

    @Test
    fun theServersLengthReplacesAnOlderOne() {
        playlist.songCount = 2
        playlist.duration = 1000
        var seen = 0L
        viewModel.playlistSongLiveList.observeForever { if (it != null) seen = viewModel.shownSeconds(it) }

        val all = sized(884, 884)
        songs.value = ShownPlaylist.of(all, all, 1769L)

        assertEquals(1769L, seen)
    }

    @Test
    fun aPlaylistWithSongsNotShownAddsUpWhatIsShown() {
        playlist.songCount = 3
        playlist.duration = 2000

        assertEquals(1768L, viewModel.shownSeconds(sized(884, 884)))
    }

    @Test
    fun aRemovalTakesTheSongsLengthOff() {
        val all = sized(100, 200, 300)
        playlist.songCount = 3
        playlist.duration = 601
        songs.value = shown(all)

        viewModel.removeSong(1, null)
        removals[0].accept(true)

        assertEquals(401L, viewModel.shownSeconds(viewModel.playlistSongLiveList.value!!))
    }

    // The page reads the length as the shorter list arrives: the sum of the songs, before
    @Test
    fun aRemovalsLengthIsRightAsTheListArrives() {
        playlist.songCount = 3
        playlist.duration = 601
        songs.value = shown(sized(100, 200, 300))
        val heard = mutableListOf<Long>()
        viewModel.playlistSongLiveList.observeForever { if (it != null) heard += viewModel.shownSeconds(it) }

        viewModel.removeSong(1, null)
        removals[0].accept(true)

        assertEquals(listOf(601L, 401L), heard)
    }

    // The playlist's length holds the hidden song, so it stays out of a page that doesn't show it
    @Test
    fun aRemovalWithASongNotShownStillAddsUpWhatIsShown() {
        val all = sized(100, 200, 300)
        playlist.songCount = 3
        playlist.duration = 601
        songs.value = ShownPlaylist.of(all, all.drop(1))

        viewModel.removeSong(1, null)
        removals[0].accept(true)

        assertEquals(2, playlist.songCount)
        assertEquals(300L, viewModel.shownSeconds(viewModel.playlistSongLiveList.value!!))
    }

    // A playlist whose songs are all synced: rows and server positions are the same
    private fun shown(songs: List<Child>) = ShownPlaylist.of(songs, songs)

    // Emulator pass (G6): the view model is the activity's, so opening a second playlist showed the
    // first one's songs, with Play on, until the second's arrived (20 s while a sync ran)
    @Test
    fun anotherPlaylistDoesNotShowTheLastOnesSongsWhileItsOwnLoad() {
        songs.value = shown(listOf(Child(id = "a"), Child(id = "b")))
        val other = MutableLiveData<ShownPlaylist>()
        `when`(repository().getShownPlaylistSongsKeptFirst(org.mockito.ArgumentMatchers.eq("q"), any(), any())).thenReturn(other)

        viewModel.setPlaylist(Playlist("q"))

        assertEquals(null, viewModel.playlistSongLiveList.value)
        // Loading, not failed: the page (observing after setPlaylist) gets nothing until the songs
        // come. A null set to clear them read as "Couldn't load these songs" for the 20 s the server
        // took during a sync (emulator, 2026-11-03)
        val seen = mutableListOf<List<Child>?>()
        val observer = androidx.lifecycle.Observer<List<Child>?> { seen += it }
        viewModel.playlistSongLiveList.observeForever(observer)
        assertEquals(emptyList<List<Child>?>(), seen)
        other.value = shown(listOf(Child(id = "c")))
        assertEquals(listOf("c"), viewModel.playlistSongLiveList.value?.map { it.id })
        assertEquals(listOf(listOf("c")), seen.map { list -> list?.map { it.id } })
        viewModel.playlistSongLiveList.removeObserver(observer)
    }

    // A failure still says so: the repository answers null when the server's list didn't come
    @Test
    fun aPlaylistWhoseSongsFailedSaysSo() {
        val failed = MutableLiveData<ShownPlaylist>()
        `when`(repository().getShownPlaylistSongsKeptFirst(org.mockito.ArgumentMatchers.eq("q"), any(), any())).thenReturn(failed)
        viewModel.setPlaylist(Playlist("q"))
        val seen = mutableListOf<List<Child>?>()
        viewModel.playlistSongLiveList.observeForever { seen += it }

        failed.value = null

        assertEquals(listOf<List<Child>?>(null), seen)
    }

    // The page made again (a rotation) sets the same playlist: its songs stay on screen meanwhile
    @Test
    fun theSamePlaylistSetAgainKeepsItsSongsMeanwhile() {
        songs.value = shown(listOf(Child(id = "a")))
        val again = MutableLiveData<ShownPlaylist>()
        `when`(repository().getShownPlaylistSongsKeptFirst(org.mockito.ArgumentMatchers.eq("p"), any(), any())).thenReturn(again)

        viewModel.setPlaylist(Playlist("p"))

        assertEquals(listOf("a"), viewModel.playlistSongLiveList.value?.map { it.id })
    }

    @Test
    fun theRowsSongObjectGivesItsIndex() {
        val twice = Child(id = "x")
        val again = Child(id = "x")
        songs.value = shown(listOf(Child(id = "a"), twice, again))

        assertEquals(2, viewModel.indexInPlaylist(again))
    }

    @Test
    fun aSongIdFoundOnceGivesItsIndexAndOneFoundTwiceGivesNone() {
        songs.value = shown(listOf(Child(id = "a"), Child(id = "x"), Child(id = "x")))

        assertEquals(0, viewModel.indexInPlaylist(Child(id = "a")))
        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "x")))
        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "missing")))
        assertEquals(-1, viewModel.indexInPlaylist(null))
    }

    @Test
    fun aRemovalTakesTheSongOffThePageOnceTheServerAgrees() {
        songs.value = shown(listOf(Child(id = "a"), Child(id = "b"), Child(id = "c")))
        var removed = 0

        viewModel.removeSong(1) { removed++ }
        // Indexes on the page are stale while the server works
        assertEquals(-1, viewModel.indexInPlaylist(songs.value!!.songs[0]))
        viewModel.removeSong(0) { removed++ }
        removals[0].accept(true)

        assertEquals(1, removals.size)
        assertEquals(listOf("a", "c"), viewModel.playlistSongLiveList.value?.map { it.id })
        assertEquals(2, playlist.songCount)
        assertEquals(1, removed)
    }

    @Test
    fun aRefusedRemovalKeepsTheList() {
        songs.value = shown(listOf(Child(id = "a"), Child(id = "b")))
        var removed = false

        viewModel.removeSong(0) { removed = true }
        removals[0].accept(false)

        assertEquals(listOf("a", "b"), viewModel.playlistSongLiveList.value?.map { it.id })
        assertFalse(removed)
        // The next removal may go
        viewModel.removeSong(0, null)
        assertEquals(2, removals.size)
    }

    @Test
    fun aRemovalAnsweredAfterTheUserOpenedAnotherPlaylistLeavesThatOneAlone() {
        songs.value = shown(listOf(Child(id = "a"), Child(id = "b")))
        viewModel.removeSong(0, null)

        viewModel.setPlaylist(Playlist("other"))
        // The other playlist's page observes its own list, as the fragment does after setPlaylist
        viewModel.playlistSongLiveList.observeForever { }
        removals[0].accept(true)

        assertEquals(listOf("a", "b"), viewModel.playlistSongLiveList.value?.map { it.id })
    }

    @Test
    fun thePinnedStateFollowsThePins() {
        val pinned = viewModel.isPinned().also { it.observeForever { } }

        pins.value = listOf(Playlist("q"))
        assertEquals(false, pinned.value)
        pins.value = listOf(Playlist("q"), Playlist("p"))
        assertEquals(true, pinned.value)
    }

    @Test
    fun pinningStoresOrForgetsThePlaylist() {
        viewModel.setPinned(true)
        viewModel.setPinned(false)

        verify(repository()).insert(playlist)
        verify(repository()).delete(playlist)
        verify(repository(), times(1)).getShownPlaylistSongsKeptFirst(org.mockito.ArgumentMatchers.eq("p"), any(), any())
        assertTrue(viewModel.playlist === playlist)
    }

    @Test
    fun songsKeptFromALastVisitCanBePlayedButNotRemovedFrom() {
        serverAnswersAtOnce = false
        viewModel.setPlaylist(Playlist("q"))
        val kept = listOf(Child(id = "a"), Child(id = "b"))
        songs.value = shown(kept)

        // The playlist may have changed on the server since: no position, so no removal
        assertEquals(-1, viewModel.indexInPlaylist(kept[1]))

        onCurrent.single().run()
        songs.value = shown(listOf(Child(id = "b"), Child(id = "a")))
        assertEquals(1, viewModel.indexInPlaylist(Child(id = "a")))
    }

    @Test
    fun theServersSongsForAPlaylistLeftCountForNothing() {
        serverAnswersAtOnce = false
        viewModel.setPlaylist(Playlist("q"))
        viewModel.setPlaylist(Playlist("r"))

        // q's answer arriving late doesn't make r's kept songs current
        onCurrent[0].run()
        songs.value = shown(listOf(Child(id = "a")))

        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "a")))
    }

    // ---- Download: once, with the server's songs (v1 review FRAG-4, VM-4) ----------------------------

    private val page = object : androidx.lifecycle.LifecycleOwner {
        val registry = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.RESUMED }
        override val lifecycle: androidx.lifecycle.Lifecycle get() = registry
    }

    @Test
    fun aDownloadTapTakesTheShownSongsOnceAndNotAgainOnLaterUpdates() {
        val all = listOf(Child(id = "a"), Child(id = "b"))
        songs.value = shown(all)
        val downloaded = mutableListOf<List<String>>()

        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }
        // A removal sends the list again: observing it downloaded the playlist again each time
        songs.value = shown(listOf(all[0]))

        assertEquals(listOf(listOf("a", "b")), downloaded)
    }

    @Test
    fun withTheKeptSongsShowingTheDownloadWaitsForTheServersOnce() {
        serverAnswersAtOnce = false
        viewModel.setPlaylist(Playlist("q"))
        viewModel.playlistSongLiveList.observeForever { }
        songs.value = shown(listOf(Child(id = "old")))
        val downloaded = mutableListOf<List<String>>()

        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }
        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }
        assertEquals(emptyList<List<String>>(), downloaded)

        onCurrent.single().run()
        songs.value = shown(listOf(Child(id = "a"), Child(id = "b")))
        songs.value = shown(listOf(Child(id = "a")))

        // Two taps while waiting: still one download, of the server's songs
        assertEquals(listOf(listOf("a", "b")), downloaded)
    }

    // Review of fix/v1-mediums: offline, the wait for the server's songs never ended and Download did nothing
    @Test
    fun whenTheServersSongsDontComeTheDownloadTakesTheShownOnes() {
        serverAnswersAtOnce = false
        viewModel.setPlaylist(Playlist("q"))
        viewModel.playlistSongLiveList.observeForever { }
        songs.value = shown(listOf(Child(id = "kept")))
        val downloaded = mutableListOf<List<String>>()

        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }
        onFailed.single().run()
        // A tap after the failure takes them at once
        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }

        assertEquals(listOf(listOf("kept"), listOf("kept")), downloaded)
        // Still not current: a removal by position stays off
        assertEquals(-1, viewModel.indexInPlaylist(Child(id = "kept")))
    }

    @Test
    fun aDownloadWaitingForAPlaylistLeftNeverRuns() {
        serverAnswersAtOnce = false
        viewModel.setPlaylist(Playlist("q"))
        val downloaded = mutableListOf<List<String>>()
        viewModel.whenSongsCurrent(page) { list -> downloaded.add(list.map { it.id }) }

        viewModel.setPlaylist(Playlist("r"))
        viewModel.playlistSongLiveList.observeForever { }
        onCurrent[1].run()
        songs.value = shown(listOf(Child(id = "r1")))

        assertEquals(emptyList<List<String>>(), downloaded)
    }

    private fun songsEditable(playlist: Playlist): Boolean {
        val direct = java.util.concurrent.Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ null }, direct, direct, { 0L }))
        try {
            viewModel.setPlaylist(playlist)
            return viewModel.songsEditable()
        } finally {
            SmartPlaylistRepository.install(null)
        }
    }

    @Test
    fun aSmartPlaylistsSongsCantBeRemoved() {
        assertFalse(songsEditable(Playlist("s").apply { readonly = true; validUntil = java.util.Date() }))
    }

    @Test
    fun anotherUsersReadonlyPlaylistsSongsCantBeRemoved() {
        assertFalse(songsEditable(Playlist("theirs").apply { readonly = true }))
    }

    @Test
    fun anOwnPlaylistsSongsStillCanBeRemoved() {
        assertTrue(songsEditable(Playlist("mine").apply { readonly = false }))
        assertTrue(songsEditable(Playlist("pinned"))) // from the database: no readonly kept
    }
}

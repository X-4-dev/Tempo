package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.testing.TestLibrary
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.robolectric.annotation.SQLiteMode
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import java.util.concurrent.Executor

/** The playlist page's songs: those kept from the last visit first, then the server's (all synced here). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PlaylistSongsKeptFirstTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var library: InMemoryLibrary
    private lateinit var files: Executor
    private lateinit var mainThread: Executor
    // Disk work waiting to run, for a test that decides when it lands
    private val disk = ArrayDeque<Runnable>()

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("server")
        database = FakeDatabase()
        library = InMemoryLibrary()
        library.seed {
            album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "al", name = "Al"))
            listOf("a", "b", "c", "x", "y", "old", "new").forEach { song(com.cappielloantonio.tempo.library.db.SongRow(id = it, albumId = "al")) }
        }
        // Filtering answers in place, as the cache's executors here do
        TestLibrary.lanes(Executor { it.run() }, Executor { it.run() })
        files = PlaylistSongsCache.files
        mainThread = PlaylistSongsCache.mainThread
        PlaylistSongsCache.files = Executor { disk.addLast(it) }
        PlaylistSongsCache.mainThread = Executor { it.run() }
        PlaylistSongsCache.folder = temporary.root
    }

    @After
    fun tearDown() {
        PlaylistSongsCache.files = files
        PlaylistSongsCache.mainThread = mainThread
        PlaylistSongsCache.folder = null
        library.close()
        database.close()
        server.close()
    }

    private fun runDisk() {
        while (disk.isNotEmpty()) disk.removeFirst().run()
    }

    private fun keep(vararg ids: String) {
        PlaylistSongsCache.write("p", ids.map { Child(id = it) })
        runDisk()
    }

    private fun reply(vararg ids: String) =
        server.last("getPlaylist").reply { it.playlist = PlaylistWithSongs("p").apply { entries = ids.map { id -> Child(id = id) } } }

    @Test
    fun theKeptSongsShowAtOnceThenTheServers() {
        keep("a", "b")
        var current = false

        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { current = true }
        runDisk()
        assertEquals(listOf("a", "b"), songs.value?.songs?.map { it.id })
        assertFalse(current)

        reply("b", "c")
        assertTrue(current)
        assertEquals(listOf("b", "c"), songs.value?.songs?.map { it.id })
    }

    // Review of Y2: the Playlist a page was opened with can be older than the songs
    @Test
    fun theServersAnswerBringsItsLength() {
        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()

        server.last("getPlaylist").reply {
            it.playlist = PlaylistWithSongs("p").apply { duration = 1234; entries = listOf(Child(id = "a")) }
        }

        assertEquals(1234L, songs.value?.serverSeconds)
    }

    @Test
    fun theKeptSongsHaveNoLengthOfTheirOwn() {
        keep("a", "b")

        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()

        assertEquals(null, songs.value?.serverSeconds)
    }

    @Test
    fun theServersSongsAreKeptForNextTime() {
        PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()
        reply("x", "y")
        runDisk()

        val next = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()

        assertEquals(listOf("x", "y"), next.value?.songs?.map { it.id })
    }

    @Test
    fun keptSongsReadAfterTheServerAnsweredAreIgnored() {
        keep("old")
        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }

        // The server beats the disk
        reply("new")
        runDisk()

        assertEquals(listOf("new"), songs.value?.songs?.map { it.id })
    }

    @Test
    fun withNothingKeptThePageWaitsForTheServer() {
        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()

        assertFalse(songs.isInitialized)
        reply()
        assertEquals(emptyList<Child>(), songs.value?.songs)
    }

    @Test
    fun aFailedLoadLeavesTheKeptSongs() {
        keep("a")
        var current = false
        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { current = true }
        runDisk()

        server.last("getPlaylist").fail()

        assertFalse(current)
        assertEquals(listOf("a"), songs.value?.songs?.map { it.id })
    }

    @Test
    fun deletingAPlaylistForgetsItsSongs() {
        keep("a")

        PlaylistRepository().deletePlaylist("p")
        server.only("deletePlaylist").reply { }
        runDisk()

        val songs = PlaylistRepository().getShownPlaylistSongsKeptFirst("p") { }
        runDisk()
        assertFalse(songs.isInitialized)
    }
}

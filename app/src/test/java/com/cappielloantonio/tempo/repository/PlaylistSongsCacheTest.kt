package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import java.io.File
import java.util.Date
import java.util.concurrent.Executor

/** The songs kept on disk per server and playlist, run inside each call. */
class PlaylistSongsCacheTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var app: MockedStatic<App>
    private lateinit var files: Executor
    private lateinit var mainThread: Executor
    private var maxBytes = 0L

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        FakePreferences.installOn(app)
        Preferences.setServerId("server")
        files = PlaylistSongsCache.files
        mainThread = PlaylistSongsCache.mainThread
        maxBytes = PlaylistSongsCache.maxBytes
        PlaylistSongsCache.files = Executor { it.run() }
        PlaylistSongsCache.mainThread = Executor { it.run() }
        PlaylistSongsCache.folder = temporary.root
    }

    @After
    fun tearDown() {
        PlaylistSongsCache.files = files
        PlaylistSongsCache.mainThread = mainThread
        PlaylistSongsCache.maxBytes = maxBytes
        PlaylistSongsCache.folder = null
        app.close()
    }

    private fun read(playlistId: String): List<Child>? {
        var songs: List<Child>? = null
        PlaylistSongsCache.read(playlistId) { songs = it }
        return songs
    }

    private fun kept(): List<File> = temporary.root.listFiles()!!.filter { it.name.endsWith(".json") }

    @Test
    fun songsComeBackAsTheyWereKept() {
        val starred = Date(1_700_000_000_123L)
        PlaylistSongsCache.write("p", listOf(
            Child(id = "a", title = "A", duration = 185, starred = starred, albumId = "al"),
            Child(id = "b", title = "B")
        ))

        val songs = read("p")!!

        assertEquals(listOf("a", "b"), songs.map { it.id })
        assertEquals("A", songs[0].title)
        assertEquals(185, songs[0].duration)
        assertEquals(starred, songs[0].starred)
        assertEquals("al", songs[0].albumId)
        assertNull(songs[1].starred)
    }

    @Test
    fun aPlaylistNeverKeptHasNoSongs() {
        assertNull(read("never"))
    }

    @Test
    fun eachServerKeepsItsOwnPlaylists() {
        PlaylistSongsCache.write("p", listOf(Child(id = "a")))

        Preferences.setServerId("other")

        assertNull(read("p"))
    }

    @Test
    fun aNewerLoadReplacesTheKeptSongs() {
        PlaylistSongsCache.write("p", listOf(Child(id = "a")))
        PlaylistSongsCache.write("p", listOf(Child(id = "b"), Child(id = "c")))

        assertEquals(listOf("b", "c"), read("p")?.map { it.id })
        assertEquals(1, kept().size)
    }

    @Test
    fun anUnreadableFileIsDropped() {
        PlaylistSongsCache.write("p", listOf(Child(id = "a")))
        kept().single().writeText("{ not json")

        assertNull(read("p"))
        assertTrue(kept().isEmpty())
    }

    @Test
    fun aDeletedPlaylistIsForgotten() {
        PlaylistSongsCache.write("p", listOf(Child(id = "a")))

        PlaylistSongsCache.forget("p")

        assertNull(read("p"))
    }

    @Test
    fun theLeastRecentlyUsedGoFirstPastTheCap() {
        PlaylistSongsCache.write("old", listOf(Child(id = "a")))
        PlaylistSongsCache.write("used", listOf(Child(id = "b")))
        kept().forEach { it.setLastModified(1_000) }
        read("used")
        val oneFile = kept().first().length()

        // Room for two files: a third pushes out the one not read lately
        PlaylistSongsCache.maxBytes = oneFile * 2 + 1
        PlaylistSongsCache.write("new", listOf(Child(id = "c")))

        assertNull(read("old"))
        assertEquals(listOf("b"), read("used")?.map { it.id })
        assertEquals(listOf("c"), read("new")?.map { it.id })
        assertFalse(kept().any { it.name.contains("old") })
    }
}

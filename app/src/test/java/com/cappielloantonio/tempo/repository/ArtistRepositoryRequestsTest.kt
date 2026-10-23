package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor

@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var prefs: FakePreferences
    private lateinit var mainThread: Executor
    private val repository = ArtistRepository()

    @Before
    fun setUp() {
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server = FakeSubsonic()
        // Local reads ask the preferences for the active library
        prefs = FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
        // What the server lists here is synced: the lists the server ranks show only that (plan deviation 22)
        library = InMemoryLibrary().apply {
            stored(songs = listOf("a", "b", "c", "s", "1", "2"), albums = listOf("a", "b"), artists = listOf("a", "b", "c"))
            answerInPlace()
        }
    }

    @After
    fun tearDown() {
        library.close()
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server.close()
    }

    private fun album(id: String, songCount: Int = 1) = AlbumID3().apply { this.id = id; this.songCount = songCount }

    // The artist mix, the artist page's info and its top songs read the synced artist data: LocalReadsTest

    @Test
    fun topSongsOfAnArtistWithoutDataAreEmptyWithoutARequest() {
        val top = repository.getTopSongs("unknown", 10)

        assertTrue(top.value!!.isEmpty())
        assertEquals(0, server.count("getTopSongs"))
    }

    @Test
    fun shufflingAnEmptyAlbumListAnswersAnEmptyList() {
        val random = repository.getRandomSong(emptyList(), 50)

        assertEquals(emptyList<Child>(), random.value)
    }

    @Test
    fun randomSongsLeaveTheCallersAlbumListAlone() {
        // Ten albums: a shuffle of the caller's list would leave three in order one time in six
        val ids = (1..10).map { "a$it" }
        val albums = ids.map { album(it) }

        repository.getRandomSong(albums, 50)

        assertEquals(ids, albums.map { it.id })
    }
}

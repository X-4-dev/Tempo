package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SimilarArtistID3
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs2
import com.cappielloantonio.tempo.subsonic.models.TopSongs
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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
    private lateinit var mainThread: Executor
    private val repository = ArtistRepository()

    @Before
    fun setUp() {
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server = FakeSubsonic()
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

    private fun artistNamed(id: String, name: String? = null) = ArtistID3().apply { this.id = id; this.name = name }

    private fun artistWith(id: String, name: String?, vararg albums: AlbumID3) = ArtistWithAlbumsID3().apply {
        this.id = id
        this.name = name
        this.albums = albums.toList()
    }

    private fun album(id: String, songCount: Int = 1) = AlbumID3().apply { this.id = id; this.songCount = songCount }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    @Test
    fun fullInfoAnswersOnlyAReply() {
        val info = repository.getArtistFullInfo("a")
        val failed = repository.getArtistFullInfo("b")

        server.calls("getArtistInfo2")[0].reply { it.artistInfo2 = ArtistInfo2() }
        server.calls("getArtistInfo2")[1].fail()

        assertTrue(info.value is ArtistInfo2)
        assertNull(failed.value)
    }

    // Emulator pass 2026-10-17, finding 8: unsynced items are hidden everywhere (plan deviation 22)
    @Test
    fun similarArtistsAreOnlyTheSyncedOnes() {
        val info = repository.getArtistFullInfo("a")

        server.only("getArtistInfo2").reply {
            it.artistInfo2 = ArtistInfo2().apply {
                biography = "Bio"
                similarArtists = listOf("b", "gone", "c").map { id -> SimilarArtistID3().apply { this.id = id } }
            }
        }

        assertEquals(listOf("b", "c"), info.value!!.similarArtists!!.map { it.id })
        assertEquals("the rest as it came", "Bio", info.value!!.biography)
    }

    @Test
    fun instantMixAnswersTheSimilarSongs() {
        val mix = repository.getInstantMix(artistNamed("a"), 20)

        server.only("getSimilarSongs2").reply { it.similarSongs2 = SimilarSongs2().apply { songs = songs("s") } }

        assertEquals(listOf("s"), mix.value?.map { it.id })
    }

    @Test
    fun topSongsAnswerANewListEvenWhenEmpty() {
        val top = repository.getTopSongs("Name", 10)
        val placeholder = top.value
        val failed = repository.getTopSongs("Name", 10)
        val failedPlaceholder = failed.value

        val call = server.calls("getTopSongs")[0]
        assertEquals("Name", call.arg<String>(0))
        call.reply { it.topSongs = TopSongs() }
        server.calls("getTopSongs")[1].fail()

        assertTrue(top.value!!.isEmpty())
        assertNotSame(placeholder, top.value)
        assertTrue(failed.value!!.isEmpty())
        assertNotSame(failedPlaceholder, failed.value)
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

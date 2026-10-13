package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs2
import com.cappielloantonio.tempo.subsonic.models.TopSongs
import com.cappielloantonio.tempo.testing.FakeSubsonic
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

class ArtistRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var mainThread: Executor
    private val repository = ArtistRepository()

    @Before
    fun setUp() {
        server = FakeSubsonic()
        ArtistRepository.forgetArtists()
        mainThread = ArtistRepository.rememberedAnswers
        ArtistRepository.rememberedAnswers = Executor { it.run() }
    }

    @After
    fun tearDown() {
        ArtistRepository.rememberedAnswers = mainThread
        ArtistRepository.forgetArtists()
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
    fun artistInfoAnswersNullWhenTheLookupFails() {
        val info = repository.getArtistInfo("a")

        server.only("getArtist").fail()

        assertTrue(info.isInitialized)
        assertNull(info.value)
    }

    @Test
    fun artistAnswersNothingWhenTheLookupFails() {
        val artist = repository.getArtist("a")

        server.only("getArtist").httpError(500)

        assertFalse(artist.isInitialized)
    }

    @Test
    fun artistAnswersTheArtist() {
        val artist = repository.getArtist("a")

        server.only("getArtist").reply { it.artist = artistWith("a", "A") }

        assertEquals("A", artist.value?.name)
    }

    @Test
    fun fullInfoAnswersOnlyAReply() {
        val info = repository.getArtistFullInfo("a")
        val failed = repository.getArtistFullInfo("b")

        server.calls("getArtistInfo2")[0].reply { it.artistInfo2 = ArtistInfo2() }
        server.calls("getArtistInfo2")[1].fail()

        assertTrue(info.value is ArtistInfo2)
        assertNull(failed.value)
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
    fun allSongsAreTheArtistsOwnTracksAlbumByAlbum() {
        val songs = repository.getArtistAllSongs("artist")

        server.only("getArtist").reply { it.artist = artistWith("artist", "Artist", album("x"), album("y")) }
        val albums = server.calls("getAlbum")
        albums[1].reply {
            it.album = AlbumWithSongsID3().apply { this.songs = listOf(Child(id = "y1", artistId = "artist")) }
        }
        albums[0].reply {
            it.album = AlbumWithSongsID3().apply {
                this.songs = listOf(Child(id = "x1", artistId = "artist"), Child(id = "guest", artistId = "other", artist = "Other"))
            }
        }

        assertEquals(listOf("x1", "y1"), songs.value?.map { it.id })
    }

    @Test
    fun allSongsOfAnArtistThatCannotBeLoadedAreEmpty() {
        val failed = repository.getArtistAllSongs("a")
        val noAlbums = repository.getArtistAllSongs("b")

        server.calls("getArtist")[0].fail()
        server.calls("getArtist")[1].reply { it.artist = artistWith("b", "B") }

        assertEquals(emptyList<Child>(), failed.value)
        assertEquals(emptyList<Child>(), noAlbums.value)
        assertEquals(0, server.count("getAlbum"))
    }

    @Test
    fun randomSongsComeFromEnoughAlbumsToReachTheCount() {
        // 4 x the count: with 2 songs wanted, albums are taken until 8 songs, plus the one crossing it
        val random = repository.getRandomSong(listOf(album("a", 5), album("b", 5), album("c", 5)), 2)

        val albums = server.calls("getAlbum")
        assertEquals(2, albums.size)
        albums.forEach { call ->
            call.reply { it.album = AlbumWithSongsID3().apply { songs = songs(call.arg<String>(0) + "1", call.arg<String>(0) + "2") } }
        }

        assertEquals(2, random.value?.size)
    }

    @Test
    fun shufflingAnArtistWithoutAlbumsAnswersAnEmptyList() {
        val noAlbums = repository.getRandomSong(artistNamed("a"), 50)
        val failed = repository.getRandomSong(artistNamed("b"), 50)

        server.calls("getArtist")[0].reply { it.artist = artistWith("a", "A") }
        server.calls("getArtist")[1].fail()

        assertEquals(emptyList<Child>(), noAlbums.value)
        assertEquals(emptyList<Child>(), failed.value)
        assertEquals(0, server.count("getAlbum"))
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

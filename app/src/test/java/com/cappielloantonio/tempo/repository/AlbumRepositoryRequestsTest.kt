package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.interfaces.MediaCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumInfo
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.ArtistWithAlbumsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs2
import com.cappielloantonio.tempo.subsonic.models.Starred2
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executor

class AlbumRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var mainThread: Executor
    private val repository = AlbumRepository()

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
        StarredLoader.getInstance().invalidate()
        server.close()
    }

    private fun album(id: String, year: Int = 0) = AlbumID3().apply { this.id = id; this.year = year }

    private fun albumWith(id: String, vararg songIds: String) = AlbumWithSongsID3().apply {
        this.id = id
        songs = songIds.map { Child(id = it) }
    }

    private fun ids(songs: List<Child>?) = songs?.map { it.id }

    @Test
    fun albumsAnswerTheList() {
        val albums = repository.getAlbums("newest", 20, null, null)
        assertFalse(albums.isInitialized)

        val call = server.only("getAlbumList2")
        assertEquals("newest", call.arg<String>(0))
        assertEquals(20, call.arg<Int>(1))
        call.reply { it.albumList2 = AlbumList2().apply { this.albums = listOf(album("a")) } }

        assertEquals(listOf("a"), albums.value?.map { it.id })
    }

    @Test
    fun albumsAnswerEmptyOnEveryKindOfFailure() {
        val omitted = repository.getAlbums("newest", 20, null, null)
        val httpError = repository.getAlbums("newest", 20, null, null)
        val failed = repository.getAlbums("newest", 20, null, null)

        server.calls("getAlbumList2")[0].reply { it.albumList2 = AlbumList2() }
        server.calls("getAlbumList2")[1].httpError(500)
        server.calls("getAlbumList2")[2].fail()

        assertEquals(emptyList<AlbumID3>(), omitted.value)
        assertEquals(emptyList<AlbumID3>(), httpError.value)
        assertEquals(emptyList<AlbumID3>(), failed.value)
    }

    @Test
    fun starredAlbumsAreCappedWhenRandom() {
        StarredLoader.getInstance().invalidate()
        val starred = repository.getStarredAlbums(true, 1)
        val placeholder = starred.value

        server.last("getStarred2").reply { it.starred2 = Starred2().apply { albums = listOf(album("a"), album("b")) } }

        assertNull(placeholder)
        assertEquals(1, starred.value?.size)
    }

    @Test
    fun noStarredAlbumsAnswerAnEmptyList() {
        StarredLoader.getInstance().invalidate()
        val starred = repository.getStarredAlbums(true, 20)

        server.last("getStarred2").reply { it.starred2 = Starred2() }

        assertEquals(emptyList<AlbumID3>(), starred.value)
    }

    @Test
    fun albumTracksAnswerTheSongsOrAnEmptyList() {
        val tracks = repository.getAlbumTracks("a")
        val withoutSongs = repository.getAlbumTracks("b")
        val failed = repository.getAlbumTracks("c")

        server.calls("getAlbum")[0].reply { it.album = albumWith("a", "1", "2") }
        server.calls("getAlbum")[1].reply { it.album = AlbumWithSongsID3() }
        server.calls("getAlbum")[2].fail()

        assertEquals(listOf("1", "2"), ids(tracks.value))
        assertEquals(emptyList<String>(), ids(withoutSongs.value))
        assertEquals(emptyList<String>(), ids(failed.value))
    }

    @Test
    fun tracksOfAlbumsKeepTheAlbumOrderWhateverOrderTheyAnswerIn() {
        var answer: List<Child>? = null
        repository.getTracksOfAlbums(listOf(album("a"), album("b"), album("c"))) { answer = it }

        val calls = server.calls("getAlbum")
        assertEquals(listOf("a", "b", "c"), calls.map { it.arg<String>(0) })
        calls[2].reply { it.album = albumWith("c", "c1") }
        calls[1].fail()
        assertNull(answer)
        calls[0].reply { it.album = albumWith("a", "a1", "a2") }

        assertEquals(listOf("a1", "a2", "c1"), ids(answer))
    }

    @Test
    fun tracksOfNoAlbumsAnswerAtOnce() {
        var answer: List<Child>? = null
        repository.getTracksOfAlbums(emptyList()) { answer = it }

        assertEquals(emptyList<Child>(), answer)
        assertEquals(0, server.count("getAlbum"))
    }

    @Test
    fun artistAlbumsAreNewestFirst() {
        val albums = repository.getArtistAlbums("artist")
        val placeholder = albums.value

        server.only("getArtist").reply {
            it.artist = ArtistWithAlbumsID3().apply { this.albums = listOf(album("old", 1990), album("new", 2020), album("mid", 2000)) }
        }

        assertEquals(emptyList<AlbumID3>(), placeholder)
        assertEquals(listOf("new", "mid", "old"), albums.value?.map { it.id })
    }

    @Test
    fun anArtistWithoutAlbumsAnswersAnEmptyList() {
        val albums = repository.getArtistAlbums("artist")
        val placeholder = albums.value

        server.only("getArtist").reply { it.artist = ArtistWithAlbumsID3() }

        assertTrue(albums.value!!.isEmpty())
        assertFalse(placeholder === albums.value)
    }

    @Test
    fun artistAlbumsKeepThePlaceholderWhenTheArtistFails() {
        val albums = repository.getArtistAlbums("artist")
        val placeholder = albums.value

        server.only("getArtist").fail()

        assertSame(placeholder, albums.value)
    }

    @Test
    fun albumWithSongsCallsBackWithTheAlbumOrNull() {
        val answers = mutableListOf<AlbumWithSongsID3?>()
        repository.getAlbumWithSongs("a") { answers.add(it) }
        repository.getAlbumWithSongs("b") { answers.add(it) }
        repository.getAlbumWithSongs("c") { answers.add(it) }

        server.calls("getAlbum")[0].reply { it.album = albumWith("a", "1") }
        server.calls("getAlbum")[1].httpError(404)
        server.calls("getAlbum")[2].fail()

        assertEquals("a", answers[0]?.id)
        assertNull(answers[1])
        assertNull(answers[2])
    }

    @Test
    fun albumAndAlbumInfoAnswerOnlyAReply() {
        val album = repository.getAlbum("a")
        val info = repository.getAlbumInfo("a")
        val failedAlbum = repository.getAlbum("b")

        server.calls("getAlbum")[0].reply { it.album = albumWith("a") }
        server.only("getAlbumInfo2").reply { it.albumInfo = AlbumInfo().apply { notes = "notes" } }
        server.calls("getAlbum")[1].fail()

        assertEquals("a", album.value?.id)
        assertEquals("notes", info.value?.notes)
        assertFalse(failedAlbum.isInitialized)
    }

    @Test
    fun instantMixCallsBackWithTheSongs() {
        var answer: List<*>? = null
        repository.getInstantMix(album("a"), 10, object : MediaCallback {
            override fun onLoadMedia(media: List<*>) {
                answer = media
            }
        })

        server.only("getSimilarSongs2").reply { it.similarSongs2 = SimilarSongs2().apply { songs = listOf(Child(id = "s")) } }

        assertEquals(listOf("s"), answer?.map { (it as Child).id })
    }

    @Test
    fun instantMixWithNothingSimilarCallsBackEmpty() {
        var answer: List<*>? = null
        repository.getInstantMix(album("a"), 10, object : MediaCallback {
            override fun onLoadMedia(media: List<*>) {
                answer = media
            }
        })

        // {"similarSongs2": {}}: the server found nothing similar
        server.only("getSimilarSongs2").reply { it.similarSongs2 = SimilarSongs2() }

        assertEquals(emptyList<Any>(), answer)
    }

    @Test
    fun instantMixCallsBackEmptyWhenTheRequestFails() {
        var answer: List<*>? = null
        repository.getInstantMix(album("a"), 10, object : MediaCallback {
            override fun onLoadMedia(media: List<*>) {
                answer = media
            }
        })

        server.only("getSimilarSongs2").fail()

        assertEquals(emptyList<Any>(), answer)
    }

    // getDecades' two requests: the oldest album (from 1900) and the newest (down to 1900)
    private fun firstAlbumCall() = server.calls("getAlbumList2").single { it.arg<Int>(3) == 1900 }
    private fun lastAlbumCall() = server.calls("getAlbumList2").single { it.arg<Int>(4) == 1900 }

    @Test
    fun decadesAskForBothYearsAtOnce() {
        repository.getDecades()

        // Both sent before either answers, not one after the other
        assertEquals(2, server.count("getAlbumList2"))
        assertTrue(firstAlbumCall().isSent)
        assertTrue(lastAlbumCall().isSent)
    }

    @Test
    fun decadesSpanTheFirstAndLastAlbumYears() {
        val decades = repository.getDecades()

        firstAlbumCall().reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("first", 1974)) } }
        assertFalse(decades.isInitialized)
        lastAlbumCall().reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("last", 2003)) } }

        assertEquals(listOf(1970, 1980, 1990, 2000), decades.value)
    }

    @Test
    fun decadesWaitForBothYearsWhicheverAnswersFirst() {
        val decades = repository.getDecades()

        lastAlbumCall().reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("last", 2003)) } }
        assertFalse(decades.isInitialized)
        firstAlbumCall().reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("first", 1974)) } }

        assertEquals(listOf(1970, 1980, 1990, 2000), decades.value)
    }

    @Test
    fun decadesAreNotAnsweredWithoutAlbums() {
        val decades = repository.getDecades()

        firstAlbumCall().fail()
        lastAlbumCall().reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("last", 2003)) } }

        assertFalse(decades.isInitialized)
    }

    @Test
    fun ratingIsSent() {
        repository.setRating("a", 3)

        assertEquals(3, server.only("setRating").arg<Int>(1))
        assertTrue(server.only("setRating").isSent)
    }
}

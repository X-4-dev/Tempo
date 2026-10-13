package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Lyrics
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs2
import com.cappielloantonio.tempo.subsonic.models.Songs
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** How each SongRepository request answers a reply, a reply without its element, an HTTP error and a failure. */
class SongRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private val repository get() = SongRepository()

    @Before
    fun setUp() {
        server = FakeSubsonic()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    private fun ids(songs: List<Child>?) = songs?.map { it.id }

    @Test
    fun instantMixAnswersTheSimilarSongs() {
        val mix = repository.getInstantMix("seed", 20)

        val call = server.only("getSimilarSongs2")
        assertEquals("seed", call.arg<String>(0))
        assertEquals(20, call.arg<Int>(1))
        call.reply { it.similarSongs2 = SimilarSongs2().apply { songs = songs("a", "b") } }

        assertEquals(listOf("a", "b"), ids(mix.value))
    }

    @Test
    fun instantMixAnswersNullWhenTheRequestFails() {
        val mix = repository.getInstantMix("seed", 20)

        server.only("getSimilarSongs2").fail()

        assertTrue(mix.isInitialized)
        assertNull(mix.value)
    }

    @Test
    fun instantMixAnswersNothingOnAnHttpError() {
        val mix = repository.getInstantMix("seed", 20)

        server.only("getSimilarSongs2").httpError(500)

        assertFalse(mix.isInitialized)
    }

    @Test
    fun similarToTrackDropsTheSeed() {
        var answer: List<Child>? = null
        repository.getSimilarToTrack(Child(id = "seed", artistId = "artist"), 10) { answer = it }

        server.only("getSimilarSongs").reply {
            it.similarSongs = SimilarSongs().apply { songs = songs("seed", "a", "b") }
        }

        assertEquals(listOf("a", "b"), ids(answer))
        assertEquals(0, server.count("getSimilarSongs2"))
    }

    @Test
    fun similarToTrackFallsBackToTheArtistWhenTheTrackHasNone() {
        var answer: List<Child>? = null
        repository.getSimilarToTrack(Child(id = "seed", artistId = "artist"), 10) { answer = it }

        server.only("getSimilarSongs").reply { it.similarSongs = SimilarSongs() }
        assertNull(answer)

        val byArtist = server.only("getSimilarSongs2")
        assertEquals("artist", byArtist.arg<String>(0))
        byArtist.reply { it.similarSongs2 = SimilarSongs2().apply { songs = songs("seed", "c") } }

        assertEquals(listOf("c"), ids(answer))
    }

    @Test
    fun similarToTrackFallsBackToTheArtistWhenTheRequestFails() {
        var answer: List<Child>? = null
        repository.getSimilarToTrack(Child(id = "seed", artistId = "artist"), 10) { answer = it }

        server.only("getSimilarSongs").fail()
        server.only("getSimilarSongs2").fail()

        assertEquals(emptyList<String>(), ids(answer))
    }

    @Test
    fun similarToTrackWithoutAnArtistAnswersEmpty() {
        var answer: List<Child>? = null
        repository.getSimilarToTrack(Child(id = "seed"), 10) { answer = it }

        server.only("getSimilarSongs").reply { }

        assertEquals(emptyList<String>(), ids(answer))
        assertEquals(0, server.count("getSimilarSongs2"))
    }

    @Test
    fun randomSampleAnswersTheSongs() {
        val sample = repository.getRandomSample(10, 1990, 1999)

        val call = server.only("getRandomSongs")
        assertEquals(listOf(10, 1990, 1999), listOf(call.arg<Int>(0), call.arg<Int>(1), call.arg<Int>(2)))
        call.reply { it.randomSongs = Songs().apply { songs = songs("a") } }

        assertEquals(listOf("a"), ids(sample.value))
    }

    @Test
    fun randomSampleAnswersEmptyForAReplyWithoutSongs() {
        val sample = repository.getRandomSample(10, null, null)

        server.only("getRandomSongs").reply { it.randomSongs = Songs() }

        assertEquals(emptyList<String>(), ids(sample.value))
    }

    @Test
    fun randomSampleAnswersNothingWhenTheRequestFails() {
        val sample = repository.getRandomSample(10, null, null)

        server.only("getRandomSongs").fail()

        assertFalse(sample.isInitialized)
    }

    @Test
    fun randomSampleWithGenreSendsTheGenre() {
        val sample = repository.getRandomSampleWithGenre(10, null, null, "Rock")

        val call = server.only("getRandomSongs")
        assertEquals("Rock", call.arg<String>(3))
        call.httpError(503)

        assertEquals(emptyList<String>(), ids(sample.value))
    }

    @Test
    fun aPageSampleAnswersTheSongsWithoutReportingAFailure() {
        var failed = false
        val sample = repository.getRandomSampleWithGenre(500, null, null, "Rock") { failed = true }

        val call = server.only("getRandomSongs")
        assertEquals(listOf<Any?>(500, null, null, "Rock"), (0..3).map { call.arg<Any?>(it) })
        call.reply { it.randomSongs = Songs().apply { songs = songs("a") } }

        assertEquals(listOf("a"), ids(sample.value))
        assertFalse(failed)
    }

    @Test
    fun aPageSampleWithoutSongsIsAnEmptyListNotAFailure() {
        var failed = false
        val sample = repository.getRandomSampleWithGenre(500, null, null, "Rock") { failed = true }

        server.only("getRandomSongs").reply { it.randomSongs = Songs() }

        assertEquals(emptyList<String>(), ids(sample.value))
        assertFalse(failed)
    }

    @Test
    fun aPageSampleReportsNoReply() {
        var failed = false
        val sample = repository.getRandomSampleWithGenre(500, null, null, "Rock") { failed = true }

        val call = server.only("getRandomSongs")
        assertEquals("Rock", call.arg<String>(3))
        call.fail()

        assertTrue(failed)
        assertFalse(sample.isInitialized)
    }

    @Test
    fun aPageSampleReportsAnHttpError() {
        var failed = false
        val sample = repository.getRandomSampleWithGenre(500, null, null, "Rock") { failed = true }

        server.only("getRandomSongs").httpError(503)

        assertTrue(failed)
        assertFalse(sample.isInitialized)
    }

    @Test
    fun aPageSampleReportsTheServersRefusal() {
        var failed = false
        val sample = repository.getRandomSampleWithGenre(500, null, null, "Rock") { failed = true }

        server.only("getRandomSongs").refuse(0, "Generic error")

        assertTrue(failed)
        assertFalse(sample.isInitialized)
    }

    @Test
    fun scrobbleAndRatingAreSent() {
        repository.scrobble("song", true)
        repository.setRating("song", 4)

        val scrobble = server.only("scrobble")
        assertEquals("song", scrobble.arg<String>(0))
        assertEquals(true, scrobble.arg<Boolean>(1))
        assertTrue(scrobble.isSent)
        val rating = server.only("setRating")
        assertEquals(4, rating.arg<Int>(1))
        assertTrue(rating.isSent)

        // Nobody waits for these answers
        scrobble.fail()
        rating.reply { }
    }

    @Test
    fun songsByGenrePagesByAHundred() {
        val songs = repository.getSongsByGenre("Jazz", 2)

        val call = server.only("getSongsByGenre")
        assertEquals(listOf<Any>("Jazz", 100, 200), listOf(call.arg<String>(0), call.arg<Int>(1), call.arg<Int>(2)))
        call.reply { it.songsByGenre = Songs().apply { this.songs = songs("a") } }

        assertEquals(listOf("a"), ids(songs.value))
    }

    @Test
    fun songsByGenresAreEveryGenresSongsInTheChosenOrder() {
        val songs = repository.getSongsByGenres(arrayListOf("Jazz", "Blues", "Funk"))

        val calls = server.calls("getSongsByGenre")
        assertEquals(listOf("Jazz", "Blues", "Funk"), calls.map { it.arg<String>(0) })
        calls[1].reply { it.songsByGenre = Songs().apply { this.songs = songs("b1", "both") } }
        calls[2].fail()
        assertFalse(songs.isInitialized)
        calls[0].reply { it.songsByGenre = Songs().apply { this.songs = songs("j1", "both") } }

        assertEquals(listOf("j1", "both", "b1"), ids(songs.value))
    }

    @Test
    fun songsByNoGenresAnswerAtOnce() {
        val songs = repository.getSongsByGenres(arrayListOf())

        assertEquals(emptyList<String>(), ids(songs.value))
        assertEquals(0, server.count("getSongsByGenre"))
    }

    @Test
    fun songAnswersTheSong() {
        val song = repository.getSong("a")

        server.only("getSong").reply { it.song = Child(id = "a", title = "A") }

        assertEquals("A", song.value?.title)
    }

    @Test
    fun songAnswersNothingWhenTheRequestFails() {
        val song = repository.getSong("a")

        server.only("getSong").fail()

        assertFalse(song.isInitialized)
    }

    @Test
    fun lyricsAnswerTheLyricsText() {
        val lyrics = repository.getSongLyrics(Child(id = "a", artist = "Artist", title = "Title"))
        val placeholder = lyrics.value

        val call = server.only("getLyrics")
        assertEquals("Artist", call.arg<String>(0))
        assertEquals("Title", call.arg<String>(1))
        call.reply { it.lyrics = Lyrics().apply { value = "la la" } }

        assertNull(placeholder)
        assertEquals("la la", lyrics.value)
    }

    @Test
    fun starredSongsAreACopyOfTheSharedAnswer() {
        // StarredLoader is a process-wide singleton that sends through App, so the fake server answers it
        StarredLoader.getInstance().invalidate()
        val starred = repository.getStarredSongs(false, 10)
        val placeholder = starred.value

        val shared = songs("a", "b")
        server.last("getStarred2").reply {
            it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2().apply { songs = shared }
        }

        // No placeholder: an empty list before the answer hid Home's outlined sections
        assertNull(placeholder)
        assertEquals(listOf("a", "b"), ids(starred.value))
        assertFalse(shared === starred.value)
        StarredLoader.getInstance().invalidate()
    }

    @Test
    fun noStarredSongsAnswerAnEmptyList() {
        StarredLoader.getInstance().invalidate()
        val starred = repository.getStarredSongs(true, 10)

        // Servers leave "song" out when none are starred
        server.last("getStarred2").reply { it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2() }

        assertEquals(emptyList<Child>(), starred.value)
        StarredLoader.getInstance().invalidate()
    }

    @Test
    fun randomStarredSongsAreCappedAtTheSize() {
        StarredLoader.getInstance().invalidate()
        val starred = repository.getStarredSongs(true, 2)

        server.last("getStarred2").reply {
            it.starred2 = com.cappielloantonio.tempo.subsonic.models.Starred2().apply { songs = songs("a", "b", "c") }
        }

        assertEquals(2, starred.value?.size)
        assertTrue(listOf("a", "b", "c").containsAll(ids(starred.value)!!))
        StarredLoader.getInstance().invalidate()
    }
}

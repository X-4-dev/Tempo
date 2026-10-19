package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Lyrics
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs
import com.cappielloantonio.tempo.subsonic.models.SimilarSongs2
import com.cappielloantonio.tempo.subsonic.models.Songs
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Preferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** How each SongRepository request answers a reply, a reply without its element, an HTTP error and a failure. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SongRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private val repository get() = SongRepository()

    @Before
    fun setUp() {
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server = FakeSubsonic()
        // Local reads ask the preferences for the active library
        FakePreferences.installOn(server.app)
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

    /** A genre of [ids], plus a song of no genre, synced. */
    private fun syncedGenre(name: String, vararg ids: String) = library.seed {
        genre("g-$name", name)
        album(AlbumRow(id = "genre-album", name = "G"))
        ids.forEach { song(SongRow(id = it, albumId = "genre-album"), genres = listOf("g-$name")) }
        song(SongRow(id = "no-genre", albumId = "genre-album"))
    }

    @Test
    fun genreMixIsRandomSyncedSongsOfTheGenreWithoutARequest() {
        syncedGenre("Rock", "r1", "r2", "r3")
        var answer: List<Child>? = null

        repository.getGenreMix("Rock", 50) { answer = it }

        assertEquals(setOf("r1", "r2", "r3"), answer!!.map { it.id }.toSet())
        assertEquals(3, answer!!.size)
        // Only the session's one getStarred2: stars are user fields, which the server still gives
        assertEquals(emptyList<String>(), server.methods().filter { it != "getStarred2" })
    }

    @Test
    fun genreMixTakesAtMostTheCount() {
        syncedGenre("Rock", "r1", "r2", "r3")
        var answer: List<Child>? = null

        repository.getGenreMix("Rock", 2) { answer = it }

        assertEquals(2, answer!!.size)
    }

    @Test
    fun genreMixFindsAGenreWithSpecialCharacters() {
        syncedGenre("R&B / Soul", "s1")
        var answer: List<Child>? = null

        repository.getGenreMix("R&B / Soul", 50) { answer = it }

        assertEquals(listOf("s1"), ids(answer))
    }

    @Test
    fun genreMixOfAnUnknownGenreAnswersEmptyOnce() {
        val answers = mutableListOf<List<Child>>()

        repository.getGenreMix("Polka", 50) { answers.add(it) }

        assertEquals(listOf(emptyList<Child>()), answers)
    }

    @Test
    fun genreMixBeforeTheSongsAreSyncedAnswersEmptyOnce() {
        library.close()
        library = InMemoryLibrary(ready = emptySet()).apply { answerInPlace() }
        val answers = mutableListOf<List<Child>>()

        repository.getGenreMix("Rock", 50) { answers.add(it) }

        assertEquals(listOf(emptyList<Child>()), answers)
    }
}

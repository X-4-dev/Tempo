package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.testing.TestLibrary
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.LiveData
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.FakeCall
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.Executor

/**
 * What each read answers when it fails: the inventory for archive/handoff/CODE_HEALTH_ROADMAP.md DATA-1 and
 * DATA-1b ("every request answers", the rule in SubsonicCallbacks). A screen waiting on a LiveData
 * that is never set stays loading for good, so each "answers nothing" below is a stuck screen in
 * waiting; Phase 2 changes them one by one, and changes the assertion here with each.
 *
 * Three ways a server request fails: no reply at all (no network), an HTTP error, and Subsonic's
 * refusal (HTTP 200, status "failed"). A local read fails when its query throws (a disk I/O error,
 * a corrupt file).
 */
class FailureAnswersTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val app = AppRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase

    @Before
    fun setUp() {
        server = FakeSubsonic(app.app)
        database = FakeDatabase()
        PlaylistRepository.forgetPlaylists()
        // Local reads (the filter of server lists) run and answer in place
        val inPlace = Executor { it.run() }
        TestLibrary.lanes(inPlace, inPlace)
    }

    @After
    fun tearDown() {
        TestLibrary.reset()
        database.close()
        server.close()
        FreshProcess.resetStarred()
    }

    private enum class Failure { NO_REPLY, HTTP_ERROR, REFUSED }

    private fun FakeCall.failWith(failure: Failure) = when (failure) {
        Failure.NO_REPLY -> fail()
        Failure.HTTP_ERROR -> httpError(500)
        Failure.REFUSED -> refuse(0, "A generic error")
    }

    /** Sends the request [ask] makes, fails it each way, and gives back what each LiveData held. */
    private fun <T> eachFailure(method: String, ask: () -> LiveData<T>): Map<Failure, LiveData<T>> =
        Failure.values().associateWith { failure ->
            val answer = ask()
            server.last(method).failWith(failure)
            answer
        }

    private fun <T> assertAnswersNothing(answers: Map<Failure, LiveData<T>>, vararg failures: Failure) {
        for (failure in failures) assertFalse("$failure answered ${answers[failure]?.value}", answers.getValue(failure).isInitialized)
    }

    private fun <T> assertAnswersNull(answers: Map<Failure, LiveData<T>>) {
        for ((failure, answer) in answers) {
            assertTrue("$failure answered nothing", answer.isInitialized)
            assertNull("$failure answered ${answer.value}", answer.value)
        }
    }

    // ---- Server requests that answered nothing on failure, and now answer null (DATA-1) -----------

    @Test
    fun albumInfoAnswersNullOnAnyFailure() {
        assertAnswersNull(eachFailure("getAlbumInfo2") { AlbumRepository().getAlbumInfo("a") })
    }

    @Test
    fun aPlaylistsSongsAnswerNullOnAnyFailure() {
        assertAnswersNull(eachFailure("getPlaylist") { PlaylistRepository().getPlaylistSongs("p") })
    }

    @Test
    fun thePlaylistEditorsSongsAnswerNullOnAnyFailure() {
        assertAnswersNull(eachFailure("getPlaylist") { PlaylistRepository().getShownPlaylistSongs("p") })
    }

    @Test
    fun thePlaylistPagesSongsAnswerNullOnAnyFailureWithNoneKept() {
        assertAnswersNull(eachFailure("getPlaylist") { PlaylistRepository().getShownPlaylistSongsKeptFirst("p") {} })
    }

    @Test
    fun aSongAnswersNullOnAnyFailure() {
        assertAnswersNull(eachFailure("getSong") { SongRepository().getSong("s") })
    }

    @Test
    fun sharesAnswerNullOnAnyFailure() {
        // Not the empty placeholder, which callers skip (observeAnswer): null is an answer
        assertAnswersNull(eachFailure("getShares") { SharingRepository().getShares() })
    }

    @Test
    fun theStarredListsAnswerNullWhenTheStarredRequestFails() {
        val songs = SongRepository().getStarredSongs(false, -1)
        val albums = AlbumRepository().getStarredAlbums(false, -1)
        val artists = ArtistRepository().getStarredArtists(false, -1)
        // One shared request for all three (StarredLoader)
        server.only("getStarred2").fail()

        for ((name, answer) in mapOf("songs" to songs, "albums" to albums, "artists" to artists)) {
            assertTrue("$name answered nothing", answer.isInitialized)
            assertNull(name, answer.value)
        }
    }

    // ---- Server requests that already answer on failure (the rule Phase 2 extends) ----------------

    @Test
    fun theServerQueueAnswersNullWithoutAReply() {
        val queue = QueueRepository().playQueue
        server.only("getPlayQueue").fail()
        assertTrue(queue.isInitialized)
        assertNull(queue.value)
    }

    @Test
    fun theServerExtensionsAnswerNullWithoutAReply() {
        val extensions = SystemRepository().openSubsonicExtensions
        server.only("getOpenSubsonicExtensions").fail()
        assertTrue(extensions.isInitialized)
        assertNull(extensions.value)
    }

    @Test
    fun playlistsAnswerNullWithoutAReply() {
        // v1 review VM-3: an empty list read as "no playlists" (Home's pins emptied offline)
        val playlists = PlaylistRepository().getPlaylists(false, -1)
        server.only("getPlaylists").fail()
        assertTrue(playlists.isInitialized)
        assertNull(playlists.value)
    }

    @Test
    fun aRankedAlbumListAnswersAnEmptyListOnFailure() {
        val answers = eachFailure("getAlbumList2") { AlbumRepository().getAlbums("frequent", 20, null, null) }
        for (failure in listOf(Failure.NO_REPLY, Failure.HTTP_ERROR)) {
            assertEquals(failure.name, emptyList<AlbumID3>(), answers.getValue(failure).value)
        }
    }

    // ---- Local reads: every one answers null when its query fails (DATA-1b) ----------------------

    /** A local library whose every query fails, as a disk I/O error or a corrupt file would. */
    private fun brokenLibrary() {
        val db = mock(LibraryDatabase::class.java)
        `when`(db.browseDao()).thenThrow(RuntimeException("disk I/O error"))
        `when`(db.syncDao()).thenThrow(RuntimeException("disk I/O error"))
        val inPlace = Executor { it.run() }
        TestLibrary.lanes(inPlace, inPlace).open(db, Stage.values().toSet())
    }

    @Test
    fun localReadsAnswerNullWhenTheQueryFails() {
        brokenLibrary()

        val answers = mapOf(
            "album" to AlbumRepository().getAlbum("a"),
            "decades" to AlbumRepository().decades,
            "random albums" to AlbumRepository().getAlbums("random", 5, null, null),
            "recently added" to AlbumRepository().getAlbums("newest", 5, null, null),
            "random artists" to ArtistRepository().getRandomArtists(5),
            "artists of albums" to ArtistRepository().getArtistsOfAlbums(listOf(AlbumID3().apply { id = "a"; artistId = "r" }), 5),
            "artist info" to ArtistRepository().getArtistFullInfo("r"),
            "top songs" to ArtistRepository().getTopSongs("r", 5),
            "genres" to GenreRepository().getGenres(false, -1),
            "music folders" to DirectoryRepository().musicFolders,
            "random songs" to SongRepository().getRandomSample(5, null, null),
        )

        for ((name, answer) in answers) {
            assertTrue("$name answered nothing", answer.isInitialized)
            assertNull("$name answered ${answer.value}", answer.value)
        }
    }
}

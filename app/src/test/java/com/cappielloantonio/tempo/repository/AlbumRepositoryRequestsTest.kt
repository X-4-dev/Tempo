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
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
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

@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AlbumRepositoryRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary
    private lateinit var mainThread: Executor
    private val repository = AlbumRepository()

    @Before
    fun setUp() {
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
        server = FakeSubsonic()
        // Recently played reads the library filter
        com.cappielloantonio.tempo.testing.FakePreferences.installOn(server.app)
        // What the server lists here is synced: the lists the server ranks show only that (plan deviation 22)
        library = InMemoryLibrary().apply {
            stored(songs = listOf("a", "b", "c", "s", "1", "2"), albums = listOf("a", "b"), artists = listOf("a", "b", "c"))
            answerInPlace()
        }
    }

    @After
    fun tearDown() {
        library.close()
        StarredLoader.getInstance().invalidate()
        com.cappielloantonio.tempo.testing.FreshProcess.reset()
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
        val albums = repository.getAlbums("frequent", 20, null, null)
        assertFalse(albums.isInitialized)

        val call = server.only("getAlbumList2")
        assertEquals("frequent", call.arg<String>(0))
        assertEquals(20, call.arg<Int>(1))
        call.reply { it.albumList2 = AlbumList2().apply { this.albums = listOf(album("a")) } }

        assertEquals(listOf("a"), albums.value?.map { it.id })
    }

    @Test
    fun albumsAnswerEmptyOnEveryKindOfFailure() {
        val omitted = repository.getAlbums("frequent", 20, null, null)
        val httpError = repository.getAlbums("frequent", 20, null, null)
        val failed = repository.getAlbums("frequent", 20, null, null)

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
    fun albumInfoAnswersOnlyAReply() {
        val info = repository.getAlbumInfo("a")
        val failed = repository.getAlbumInfo("b")

        server.calls("getAlbumInfo2")[0].reply { it.albumInfo = AlbumInfo().apply { notes = "notes" } }
        server.calls("getAlbumInfo2")[1].fail()

        assertEquals("notes", info.value?.notes)
        assertFalse(failed.isInitialized)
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
    fun ratingIsSent() {
        repository.setRating("a", 3)

        assertEquals(3, server.only("setRating").arg<Int>(1))
        assertTrue(server.only("setRating").isSent)
    }

    // ---- Home's listening sections from the local copy once a listening check has run (FOLLOWUPS 1.13, 2)

    @Test
    fun starredAlbumsComeFromTheLocalCopyOnceAListeningCheckHasRun() {
        library.seed {
            lovedAlbum("b", 5)
            listeningChecked()
        }
        StarredLoader.getInstance().invalidate()

        val starred = repository.getStarredAlbums(false, 20)

        assertTrue(server.calls("getStarred2").isEmpty())
        assertEquals(listOf("b"), starred.value?.map { it.id })
    }

    @Test
    fun recentlyPlayedComesFromTheLocalCopyOnceAListeningCheckHasRun() {
        library.seed {
            facts("a") { playCount = 1; playDate = 5 }
            listeningChecked()
        }

        val recent = repository.getAlbums("recent", 20, null, null)

        assertTrue(server.calls("getAlbumList2").isEmpty())
        assertEquals(listOf("stored-album"), recent.value?.map { it.id })
    }

    @Test
    fun recentlyPlayedAsksTheServerBeforeAnyListeningCheck() {
        val recent = repository.getAlbums("recent", 20, null, null)

        server.only("getAlbumList2").reply { it.albumList2 = AlbumList2().apply { albums = listOf(album("a")) } }

        assertEquals(listOf("a"), recent.value?.map { it.id })
    }
}

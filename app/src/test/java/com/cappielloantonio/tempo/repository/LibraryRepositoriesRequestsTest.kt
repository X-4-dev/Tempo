package com.cappielloantonio.tempo.repository

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Directory
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Genres
import com.cappielloantonio.tempo.subsonic.models.Indexes
import com.cappielloantonio.tempo.subsonic.models.MusicFolder
import com.cappielloantonio.tempo.subsonic.models.MusicFolders
import com.cappielloantonio.tempo.subsonic.models.PlayQueue
import com.cappielloantonio.tempo.subsonic.models.SearchResult3
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.subsonic.models.Shares
import com.cappielloantonio.tempo.testing.FakeDatabase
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

/** The request handling of the repositories behind the Library and Search screens. */
class LibraryRepositoriesRequestsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase

    @Before
    fun setUp() {
        server = FakeSubsonic()
        database = FakeDatabase()
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
    }

    private fun genre(name: String?) = Genre().apply { genre = name }

    private fun folder(id: String, title: String) = Child(id = id, isDir = true, title = title)

    private fun file(id: String, track: Int = 0) = Child(id = id, track = track)

    // Shares

    @Test
    fun sharesAnswerTheShares() {
        val shares = SharingRepository().getShares()

        server.only("getShares").reply { it.shares = Shares().apply { this.shares = listOf(Share().apply { id = "s" }) } }

        assertEquals(listOf("s"), shares.value?.map { it.id })
    }

    @Test
    fun aNewShareAnswersTheShareOrNull() {
        val created = SharingRepository().createShare("song", "desc", 123L)
        val failed = SharingRepository().createShare("song", null, null)

        val create = server.calls("createShare")[0]
        assertEquals(listOf<Any?>("song", "desc", 123L), listOf(create.arg<String>(0), create.arg<String>(1), create.arg<Long>(2)))
        create.reply { it.shares = Shares().apply { shares = listOf(Share().apply { id = "new" }) } }
        server.calls("createShare")[1].fail()

        assertEquals("new", created.value?.id)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun aNewShareMissingFromTheReplyAnswersNull() {
        val created = SharingRepository().createShare("song", null, null)

        server.only("createShare").reply { it.shares = Shares().apply { shares = emptyList() } }

        assertTrue(created.isInitialized)
        assertNull(created.value)
    }

    @Test
    fun shareEditsAreSent() {
        SharingRepository().updateShare("s", "desc", 5L) {}
        SharingRepository().deleteShare("s", {}, {})

        assertEquals(5L, server.only("updateShare").arg<Long>(2))
        assertEquals("s", server.only("deleteShare").arg<String>(0))
    }

    // The shares list was read straight after a change was sent, and could miss it
    @Test
    fun aShareChangeIsReportedOnceTheServerHasIt() {
        var updated = 0
        var deleted = 0
        var failed = 0
        SharingRepository().updateShare("s", "desc", 5L) { updated++ }
        SharingRepository().deleteShare("s", { deleted++ }, { failed++ })
        assertEquals(listOf(0, 0, 0), listOf(updated, deleted, failed))

        server.only("updateShare").reply { }
        server.only("deleteShare").reply { }

        assertEquals(listOf(1, 1, 0), listOf(updated, deleted, failed))
    }

    @Test
    fun aDeleteThatFailsIsReportedAsFailed() {
        var deleted = 0
        var failed = 0
        SharingRepository().deleteShare("s", { deleted++ }, { failed++ })

        server.only("deleteShare").fail()

        assertEquals(listOf(0, 1), listOf(deleted, failed))
    }

    // Folders

    // Search

    // Genres

    // Saved play queue

    @Test
    fun savedPlayQueueAnswersTheQueueOrNullOnFailure() {
        val queue = QueueRepository().getPlayQueue()
        val failed = QueueRepository().getPlayQueue()

        server.calls("getPlayQueue")[0].reply { it.playQueue = PlayQueue().apply { current = "a" } }
        server.calls("getPlayQueue")[1].fail()

        assertEquals("a", queue.value?.current)
        assertTrue(failed.isInitialized)
        assertNull(failed.value)
    }

    @Test
    fun theQueueIsSavedWithItsCurrentSong() {
        QueueRepository().savePlayQueue(listOf("a", "b"), "b", 1500) { }

        val save = server.only("savePlayQueue")
        assertEquals(listOf("a", "b"), save.arg<List<String>>(0))
        assertEquals("b", save.arg<String>(1))
        assertEquals(1500L, save.arg<Long>(2))
    }

    // v1 review NET-4: the answer was ignored and the page said "saved" at once
    @Test
    fun savingTheQueueSaysWhetherTheServerStoredIt() {
        val answers = mutableListOf<Boolean>()
        val repository = QueueRepository()

        repository.savePlayQueue(listOf("a"), "a", 0) { answers += it }
        server.calls("savePlayQueue")[0].reply { }
        repository.savePlayQueue(listOf("a"), "a", 0) { answers += it }
        server.calls("savePlayQueue")[1].refuse(0, "no")
        repository.savePlayQueue(listOf("a"), "a", 0) { answers += it }
        server.calls("savePlayQueue")[2].fail()

        assertEquals(listOf(true, false, false), answers)
    }
}

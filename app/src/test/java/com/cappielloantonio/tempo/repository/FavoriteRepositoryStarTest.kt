package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.dao.ChronologyDao
import com.cappielloantonio.tempo.database.dao.DownloadDao
import com.cappielloantonio.tempo.database.dao.FavoriteDao
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.interfaces.StarCallback
import com.cappielloantonio.tempo.model.Favorite
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.util.FavoriteRegistry
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.Date

/** A star or unstar's answer, the retry queue it falls back to, and what the star then shows. */
class FavoriteRepositoryStarTest {
    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var network: MockedStatic<NetworkUtil>
    private var offline = false

    private lateinit var repository: FavoriteRepository
    private val outcomes = mutableListOf<String>()
    private val callback = object : StarCallback {
        override fun onSuccess() {
            outcomes.add("success")
        }

        override fun onRefused() {
            outcomes.add("refused")
        }

        override fun onError() {
            outcomes.add("error")
        }
    }

    @Before
    fun setUp() {
        FavoriteRegistry.clear()
        server = FakeSubsonic()
        database = FakeDatabase()
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenAnswer { offline }
        com.cappielloantonio.tempo.testing.FakePreferences.installOn(server.app)
        Preferences.setServerId(SERVER)
        Preferences.setUser(USER)
        repository = FavoriteRepository()
    }

    @After
    fun tearDown() {
        network.close()
        database.close()
        server.close()
        FavoriteRegistry.clear()
        StarredLoader.getInstance().invalidate()
    }

    private fun shownStarred(id: String, serverSays: Boolean) = FavoriteRegistry.resolve(FavoriteRegistry.Kind.SONG, id, serverSays)

    @Suppress("UNCHECKED_CAST")
    private fun queued(times: Int = 1): List<Favorite> {
        val rows = ArgumentCaptor.forClass(Favorite::class.java)
        verify(database.dao(FavoriteDao::class.java), times(times)).insert(rows.capture())
        return rows.allValues
    }

    @Test
    fun anAcceptedStarStaysShown() {
        repository.star("s", null, null, callback)

        server.only("star").reply { }

        assertEquals(listOf("success"), outcomes)
        assertTrue(shownStarred("s", false))
    }

    @Test
    fun aRefusedStarIsNotShown() {
        repository.star("s", null, null, callback)

        server.only("star").refuse(50, "not allowed")

        assertEquals(listOf("refused"), outcomes)
        assertFalse(shownStarred("s", false))
    }

    // Home's starred sections read the local copy: a refusal takes the local love back (code review of FOLLOWUPS 1.13, 2)
    @Test
    fun aRefusedStarIsTakenBackFromTheLocalCopy() {
        mockStatic(com.cappielloantonio.tempo.library.LocalListening::class.java).use { local ->
            repository.star("s", "al", null, callback)

            server.only("star").refuse(50, "not allowed")

            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "songLoved", org.mockito.ArgumentMatchers.eq("s"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "albumLoved", org.mockito.ArgumentMatchers.eq("al"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong()) }
        }
    }

    @Test
    fun aFailedUnstarAsksForARetry() {
        repository.unstar("s", null, null, callback)

        server.only("unstar").httpError(429)

        assertEquals(listOf("error"), outcomes)
        assertFalse(shownStarred("s", true))
    }

    /** A 200 that isn't the server's answer (a proxy or captive portal page) is no word from it (DATA-7). */
    @Test
    fun aReplyWithoutASubsonicResponseAsksForARetry() {
        repository.star("s", null, null, callback)

        server.only("star").replyBody(com.google.gson.Gson().fromJson("{\"subsonic-response\": null}", com.cappielloantonio.tempo.subsonic.base.ApiResponse::class.java))

        // The star waits to be sent again, and shows meanwhile: it is the user's choice
        assertEquals(listOf("error"), outcomes)
        assertTrue(shownStarred("s", false))
    }

    // ---- The offline queue, replayed once at start-up (it was Home's view model's job: DATA-2) ----

    private fun queue(vararg favorites: Favorite) {
        `when`(database.dao(FavoriteDao::class.java).takeAll(SERVER, USER)).thenReturn(favorites.toList())
    }

    // DATA-1 (v1 review): each change is sent with the login that made it, never with another
    @Test
    fun aReplayReadsOnlyTheLoggedInLoginsChanges() {
        queue(Favorite(1, "a", null, null, true, SERVER, USER))

        repository.replayQueued()

        verify(database.dao(FavoriteDao::class.java)).takeAll(SERVER, USER)
        assertEquals(listOf("a"), server.calls("star").map { it.arg<String>(0) })
    }

    @Test
    fun withNoLoginNothingIsReplayed() {
        Preferences.setServerId(null)

        repository.replayQueued()

        verify(database.dao(FavoriteDao::class.java), never()).takeAll(any(), any())
        assertEquals(0, server.count("star"))
    }

    @Test
    fun aQueuedChangeKeepsTheLoginThatMadeIt() {
        repository.starLater("a", null, null, true)

        val row = queued().single()
        assertEquals(SERVER, row.serverId)
        assertEquals(USER, row.user)
    }

    @Test
    fun onlyTheLatestQueuedChangePerItemIsSentAndTheRestDropped() {
        val starA = Favorite(1, "a", null, null, true)
        val unstarA = Favorite(2, "a", null, null, false)
        queue(starA, unstarA, Favorite(3, null, "al", null, true), Favorite(4, null, null, "ar", false))

        repository.replayQueued()

        // The song's latest change (an unstar), the album's star and the artist's unstar
        assertEquals(setOf("a", "ar"), server.calls("unstar").map { it.arg<String>(0) ?: it.arg<String>(2) }.toSet())
        assertEquals(listOf("al"), server.calls("star").map { it.arg<String>(1) })
        val dao = database.dao(com.cappielloantonio.tempo.database.dao.FavoriteDao::class.java)
        verify(dao).delete(starA)
        verify(dao, never()).delete(unstarA)
    }

    @Test
    fun aReplayedChangeIsDroppedOnceAnsweredOrRefused() {
        val star = Favorite(1, "a", null, null, true)
        val unstar = Favorite(2, null, "al", null, false)
        queue(star, unstar)

        repository.replayQueued()
        server.only("star").reply { }
        server.only("unstar").refuse(50, "not allowed")

        val dao = database.dao(com.cappielloantonio.tempo.database.dao.FavoriteDao::class.java)
        verify(dao).delete(star)
        verify(dao).delete(unstar)
    }

    @Test
    fun aFailureOvertakenByANewerChangeIsDropped() {
        repository.star("s", null, null, callback)
        repository.unstar("s", null, null, callback)

        server.only("star").fail()

        // The unstar is the user's latest decision: no retry for the star
        assertTrue(outcomes.isEmpty())
        assertFalse(shownStarred("s", true))
    }

    @Test
    fun anAlbumAndAnArtistAreStarredByTheirOwnIds() {
        repository.star(null, "al", null, callback)
        repository.unstar(null, null, "ar", callback)

        val star = server.only("star")
        assertNull(star.arg<String>(0))
        assertEquals("al", star.arg<String>(1))
        assertEquals("ar", server.only("unstar").arg<String>(2))
    }

    @Test
    fun offlineAToggleIsQueuedNotSent() {
        offline = true
        val song = Child(id = "s")

        assertFalse(repository.toggleSong(song))

        assertEquals(0, server.count("star"))
        val row = queued().single()
        assertEquals("s", row.songId)
        assertTrue(row.toStar)
        assertNotNull(song.starred)
        assertTrue(shownStarred("s", false))
    }

    @Test
    fun onlineAFailedToggleIsQueuedForLater() {
        val song = Child(id = "s")

        assertTrue(repository.toggleSong(song))
        server.only("star").fail()

        assertTrue(queued().single().toStar)
    }

    // Code review of fix/v1-migration-20: a failure answered after a logout and another login is
    // still the first login's change, not the new one's (DATA-1)
    @Test
    fun aFailureAnsweredAfterAnotherLoginIsQueuedForTheLoginThatStarred() {
        assertTrue(repository.toggleSong(Child(id = "s")))
        Preferences.setServerId("srv-2")
        Preferences.setUser("bob")

        server.only("star").fail()

        val row = queued().single()
        assertEquals(SERVER, row.serverId)
        assertEquals(USER, row.user)
    }

    @Test
    fun twoChangesQueuedInOneMillisecondKeepBoth() {
        repository.starLater("a", null, null, true)
        repository.starLater("b", null, null, true)

        val rows = queued(2)
        assertNotEquals(rows[0].timestamp, rows[1].timestamp)
    }

    @Test
    fun aQueuedStarIsDeleted() {
        val row = Favorite(1, "s", null, null, false)

        repository.delete(row)
        verify(database.dao(FavoriteDao::class.java)).delete(row)
    }

    @Test
    fun starsAndUnstarsReachTheLocalCopyAtOnce() {
        mockStatic(com.cappielloantonio.tempo.library.LocalListening::class.java).use { local ->
            repository.star("s", "al", "ar", callback)
            repository.unstar("s2", "al2", "ar2", callback)

            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "songLoved", org.mockito.ArgumentMatchers.eq("s"), org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "artistLoved", org.mockito.ArgumentMatchers.eq("ar"), org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "songLoved", org.mockito.ArgumentMatchers.eq("s2"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "artistLoved", org.mockito.ArgumentMatchers.eq("ar2"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "albumLoved", org.mockito.ArgumentMatchers.eq("al"), org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyLong()) }
            local.verify { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.library.LocalListening::class.java, "albumLoved", org.mockito.ArgumentMatchers.eq("al2"), org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.anyLong()) }
        }
    }

    // The star each saved copy of the song was last given: queue, play history, downloads
    private fun savedStars(id: String, times: Int = 1): List<List<Date?>> =
        listOf(QueueDao::class.java, ChronologyDao::class.java, DownloadDao::class.java).map { type ->
            val stars = ArgumentCaptor.forClass(Date::class.java)
            val dao = database.dao(type)
            when (dao) {
                is QueueDao -> verify(dao, times(times)).setStarred(eq(id), stars.capture())
                is ChronologyDao -> verify(dao, times(times)).setStarred(eq(id), stars.capture())
                is DownloadDao -> verify(dao, times(times)).setStarred(eq(id), stars.capture())
            }
            stars.allValues
        }

    @Test
    fun aStarAndAnUnstarReachTheSavedCopiesOfTheSong() {
        repository.star("s", null, null, callback)
        repository.unstar("s2", null, null, callback)

        savedStars("s").forEach { assertNotNull(it.single()) }
        savedStars("s2").forEach { assertNull(it.single()) }
    }

    @Test
    fun aRefusedStarIsTakenBackFromTheSavedCopies() {
        repository.star("s", null, null, callback)

        server.only("star").refuse(50, "not allowed")

        savedStars("s", times = 2).forEach { stars ->
            assertNotNull(stars[0])
            assertNull(stars[1])
        }
    }

    @Test
    fun offlineAnUnstarStillReachesTheSavedCopies() {
        offline = true

        repository.toggleSong(Child(id = "s", starred = Date(1)))

        savedStars("s").forEach { assertNull(it.single()) }
    }

    // v1 review DATA-4: the queue's copy was written on the main lane, unordered against the queue
    // lane's rewrites (a reorder, a shuffle) asked for before, which could put the old star back
    @Test
    fun aStarReachesTheQueueOnTheQueuesOwnLane() {
        val queueLane = org.mockito.Mockito.mock(com.cappielloantonio.tempo.database.DatabaseWorker.Lane::class.java)
        val queued = mutableListOf<Runnable>()
        org.mockito.Mockito.doAnswer { queued += it.getArgument<Runnable>(0); null }.`when`(queueLane).write(any())
        mockStatic(com.cappielloantonio.tempo.database.DatabaseWorker::class.java, org.mockito.Mockito.CALLS_REAL_METHODS).use { worker ->
            worker.`when`<com.cappielloantonio.tempo.database.DatabaseWorker.Lane> { com.cappielloantonio.tempo.database.DatabaseWorker.queue() }.thenReturn(queueLane)

            repository.star("s", null, null, callback)

            verify(database.dao(ChronologyDao::class.java)).setStarred(eq("s"), any())
            verify(database.dao(QueueDao::class.java), never()).setStarred(any(), any())
            queued.forEach { it.run() }
            verify(database.dao(QueueDao::class.java)).setStarred(eq("s"), any())
        }
    }

    @Test
    fun anAlbumStarLeavesTheSavedSongsAlone() {
        repository.star(null, "al", null, callback)

        verify(database.dao(QueueDao::class.java), never()).setStarred(any(), any())
    }

    private companion object {
        const val SERVER = "srv-1"
        const val USER = "ana"
    }
}

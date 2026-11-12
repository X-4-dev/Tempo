package com.cappielloantonio.tempo.database

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.repository.ChronologyRepository
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.Favorite
import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The DAOs' SQL against the real schema (Robolectric's SQLite). Every other test mocks the DAOs,
 * so these are the only ones that run the queries: queue order and resume point, the downloads
 * list, play history, saved lyrics, the offline star queue, recent searches, Auto's session items.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseQueriesTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var database: InMemoryDatabase
    private val db get() = database.db

    @Before
    fun setUp() {
        database = InMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    // ---- Pinned playlists (code review 2026-11-11, Q5) ---------------------------------------

    private fun pin(id: String, server: String = "", user: String = "") =
        com.cappielloantonio.tempo.model.PinnedPlaylist(id, "Playlist $id", 0, null, server, user)

    private fun pinsOf(server: String, user: String) = db.playlistDao().getAll(server, user).answer()!!.map { it.id }.sorted()

    // Home offline shows the pins as stored: another login's showed too while they had no owner
    @Test
    fun aLoginSeesOnlyItsOwnPins() {
        db.playlistDao().insert(pin("a", "srv", "ann"))
        db.playlistDao().insert(pin("b", "srv", "bob"))
        db.playlistDao().insert(pin("c", "other", "ann"))
        db.playlistDao().insert(pin("old"))

        assertEquals(listOf("a"), pinsOf("srv", "ann"))
        assertEquals(listOf("b"), pinsOf("srv", "bob"))
    }

    @Test
    fun twoLoginsCanPinAPlaylistOfTheSameId() {
        db.playlistDao().insert(pin("a", "srv", "ann"))
        db.playlistDao().insert(pin("a", "srv", "bob"))

        db.playlistDao().delete("a", "srv", "ann")

        assertEquals(emptyList<String>(), pinsOf("srv", "ann"))
        assertEquals(listOf("a"), pinsOf("srv", "bob"))
    }

    // The pins from before they had an owner: those the login's server lists are its own from then on
    @Test
    fun aPinWithoutALoginIsClaimedByTheLoginWhoseServerListsIt() {
        db.playlistDao().insert(pin("mine"))
        db.playlistDao().insert(pin("theirs"))

        db.playlistDao().claim(setOf("mine", "another"), "srv", "ann")

        assertEquals(listOf("mine"), pinsOf("srv", "ann"))
        // Left for its own account, and not this login's meanwhile
        db.playlistDao().claim(setOf("theirs"), "srv2", "bob")
        assertEquals(listOf("theirs"), pinsOf("srv2", "bob"))
        assertEquals(listOf("mine"), pinsOf("srv", "ann"))
    }

    @Test
    fun aClaimedPinThatWasPinnedAgainMeanwhileIsOnePin() {
        db.playlistDao().insert(pin("p"))
        db.playlistDao().insert(pin("p", "srv", "ann"))

        db.playlistDao().claim(setOf("p"), "srv", "ann")

        assertEquals(listOf("p"), pinsOf("srv", "ann"))
    }

    // Unpinned before it was claimed, the old pin must not come back with the next claim
    @Test
    fun unpinningAlsoDropsThePinWithoutALogin() {
        db.playlistDao().insert(pin("p"))
        db.playlistDao().insert(pin("p", "srv", "ann"))

        db.playlistDao().delete("p", "srv", "ann")
        db.playlistDao().claim(setOf("p"), "srv", "ann")

        assertEquals(emptyList<String>(), pinsOf("srv", "ann"))
    }

    // ---- Queue ---------------------------------------------------------------------------------

    private fun queued(position: Int, id: String) = Queue(id).apply { queueId = "Q"; trackOrder = position; title = "Song $id" }

    @Test
    fun theQueueReadsBackInPlayOrderWhateverTheOrderItWasWritten() {
        db.queueDao().insertAll(listOf(queued(2, "c"), queued(0, "a"), queued(1, "b")))

        assertEquals(listOf("a", "b", "c"), db.queueDao().getAllSimple("Q").map { it.id })
        assertEquals(listOf("a", "b", "c"), db.queueDao().getAll("Q").answer()!!.map { it.id })
    }

    @Test
    fun aSongQueuedTwiceKeepsBothPlaces() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "a")))

        assertEquals(listOf("a", "b", "a"), db.queueDao().getAllSimple("Q").map { it.id })
        assertEquals(3, db.queueDao().count("Q"))
    }

    @Test
    fun replacingTheQueueLeavesOnlyTheNewOne() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "c")))

        db.queueDao().replaceAll("Q", listOf(queued(0, "x"), queued(1, "y")))

        assertEquals(listOf("x", "y"), db.queueDao().getAllSimple("Q").map { it.id })
    }

    @Test
    fun theResumePointIsTheMostRecentlyPlayedSongAndItsPosition() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "c")))
        db.queueDao().setLastPlay("Q", "a", 1_000)
        db.queueDao().setResumePoint("Q", "b", 3_000, 17_682)
        db.queueDao().setLastPlay("Q", "c", 2_000)

        val last = db.queueDao().getLastPlayed("Q")
        assertEquals("b", last.songId)
        assertEquals(17_682L, last.positionMs)
    }

    @Test
    fun anEmptyQueueHasNoResumePoint() {
        assertNull(db.queueDao().getLastPlayed("Q"))
        assertEquals(0, db.queueDao().count("Q"))
    }

    // ---- Downloads -----------------------------------------------------------------------------

    private fun download(id: String, artist: String, album: String, disc: Int?, track: Int?, done: Boolean = true) =
        Download(id).apply {
            this.artist = artist
            this.album = album
            discNumber = disc
            this.track = track
            downloadState = if (done) 1 else 0
            downloadUri = "content://media/external/audio/$id"
        }

    @Test
    fun theDownloadsListShowsFinishedDownloadsByArtistAlbumDiscAndTrack() {
        db.downloadDao().insertAll(listOf(
            download("b-2-1", "Bach", "Partitas", 2, 1),
            download("a-1-2", "Albéniz", "Iberia", 1, 2),
            download("b-1-2", "Bach", "Partitas", 1, 2),
            download("b-1-1", "Bach", "Partitas", 1, 1),
            download("a-1-1", "Albéniz", "Iberia", 1, 1),
            download("pending", "Albéniz", "Iberia", 1, 3, done = false),
        ))

        assertEquals(listOf("a-1-1", "a-1-2", "b-1-1", "b-1-2", "b-2-1"), db.downloadDao().all.answer()!!.map { it.id })
        assertEquals("every row, finished or not", 6, db.downloadDao().every.size)
    }

    @Test
    fun aFinishedDownloadJoinsTheList() {
        db.downloadDao().insert(download("s1", "A", "B", 1, 1, done = false))
        assertTrue(db.downloadDao().all.answer()!!.isEmpty())

        db.downloadDao().update("s1")

        assertEquals(listOf("s1"), db.downloadDao().all.answer()!!.map { it.id })
    }

    @Test
    fun downloadingASongAgainReplacesItsRow() {
        db.downloadDao().insert(download("s1", "A", "B", 1, 1).apply { downloadUri = "content://old" })
        db.downloadDao().insert(download("s1", "A", "B", 1, 1).apply { downloadUri = "content://new" })

        assertEquals(1, db.downloadDao().every.size)
        assertEquals("content://new", db.downloadDao().getOne("s1").downloadUri)
    }

    @Test
    fun removingDownloadsRemovesOneOrAll() {
        db.downloadDao().insertAll(listOf(download("s1", "A", "B", 1, 1), download("s2", "A", "B", 1, 2)))

        db.downloadDao().delete("s1")
        assertNull(db.downloadDao().getOne("s1"))
        assertEquals(listOf("s2"), db.downloadDao().every.map { it.id })

        db.downloadDao().deleteAll()
        assertTrue(db.downloadDao().every.isEmpty())
    }

    // ---- Play history --------------------------------------------------------------------------

    private fun played(id: String, at: Long, server: String = "srv-1") =
        Chronology(id).apply { timestamp = at; this.server = server; title = "Song $id" }

    @Test
    fun aRatingReachesEveryPlayOfTheSongAndItsDownloadAndNoOther() {
        repeat(2) { db.chronologyDao().insert(played("rated", 5 * DAY + it)) }
        db.chronologyDao().insert(played("other", 5 * DAY))
        db.downloadDao().insertAll(listOf(download("rated", "A", "B", 1, 1), download("other", "A", "B", 1, 2)))

        fun playedRatings() = db.chronologyDao().getAllFrom(6 * DAY, 4 * DAY, "srv-1").answer()!!.associate { it.id to it.userRating }

        db.chronologyDao().setUserRating("rated", 4)
        db.downloadDao().setUserRating("rated", 4)

        assertEquals(mapOf("rated" to 4, "other" to null), playedRatings())
        assertEquals(4, db.downloadDao().getOne("rated").userRating)
        assertNull(db.downloadDao().getOne("other").userRating)

        db.chronologyDao().setUserRating("rated", null)
        db.downloadDao().setUserRating("rated", null)

        assertEquals(mapOf("rated" to null, "other" to null), playedRatings())
        assertNull(db.downloadDao().getOne("rated").userRating)
    }

    @Test
    fun topSongsCoverTheWeekBeforeNowOnThisServer() {
        // HomeViewModel asks with start = now and end = a week earlier
        val now = 10 * DAY
        val weekAgo = now - 7 * DAY
        listOf(
            played("before the week", weekAgo - 1),
            played("first moment", weekAgo),
            played("mid-week", now - 3 * DAY),
            played("just now", now - 1),
            played("now itself", now),
            played("other server", now - DAY, server = "srv-2"),
        ).forEach(db.chronologyDao()::insert)

        val top = db.chronologyDao().getAllFrom(now, weekAgo, "srv-1").answer()!!.map { it.id }.toSet()

        assertEquals(setOf("first moment", "mid-week", "just now"), top)
    }

    @Test
    fun topSongsStopAtTwenty() {
        (1..25).forEach { db.chronologyDao().insert(played("s$it", 5 * DAY + it)) }

        assertEquals(20, db.chronologyDao().getAllFrom(6 * DAY, 4 * DAY, "srv-1").answer()!!.size)
    }

    @Test
    fun topSongsAreRankedByPlaysThisWeek() {
        val now = 10 * DAY
        val weekAgo = now - 7 * DAY
        // "old favourite" was played most, but before this week
        repeat(5) { db.chronologyDao().insert(played("old favourite", weekAgo - DAY + it)) }
        repeat(3) { db.chronologyDao().insert(played("three plays", now - 5 * DAY + it)) }
        db.chronologyDao().insert(played("one play", now - 4 * DAY))
        repeat(2) { db.chronologyDao().insert(played("two plays", now - 3 * DAY + it)) }
        db.chronologyDao().insert(played("old favourite", now - 2 * DAY))

        val top = db.chronologyDao().getAllFrom(now, weekAgo, "srv-1").answer()!!

        assertEquals(listOf("three plays", "two plays", "old favourite", "one play"), top.map { it.id })
    }

    @Test
    fun songsWithAsManyPlaysAreNewestPlayedFirst() {
        db.chronologyDao().insert(played("monday", 4 * DAY))
        db.chronologyDao().insert(played("friday", 8 * DAY))
        db.chronologyDao().insert(played("wednesday", 6 * DAY))

        val top = db.chronologyDao().getAllFrom(10 * DAY, 3 * DAY, "srv-1").answer()!!

        assertEquals(listOf("friday", "wednesday", "monday"), top.map { it.id })
    }

    @Test
    fun topSongsCountOnlyThisServersPlays() {
        repeat(4) { db.chronologyDao().insert(played("elsewhere", 5 * DAY + it, server = "srv-2")) }
        db.chronologyDao().insert(played("elsewhere", 5 * DAY))
        repeat(2) { db.chronologyDao().insert(played("here", 5 * DAY + it)) }

        val top = db.chronologyDao().getAllFrom(10 * DAY, 3 * DAY, "srv-1").answer()!!

        assertEquals(listOf("here", "elsewhere"), top.map { it.id })
    }

    @Test
    fun lastYearsTopSongsStillCountPlaysFromElevenMonthsAgo() {
        // The top songs menu offers last week, last month and last year (52 weeks); recording a
        // play prunes old ones, which must not reach into that year
        val now = 400 * DAY
        val repository = ChronologyRepository()
        repository.insert(played("old favourite", now - 330 * DAY))
        repository.insert(played("old favourite", now - 320 * DAY))
        repository.insert(played("yesterday", now - DAY))
        repository.insert(played("today", now))
        DatabaseWorker.read({ null }, null)

        val lastYear = db.chronologyDao().getAllFrom(now + 1, now - 52 * 7 * DAY, "srv-1").answer()!!

        assertEquals("old favourite", lastYear.first().id)
    }

    private fun historyRows(): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM chronology").use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun playsFromBeforeTheWindowArePruned() {
        db.chronologyDao().insertPlay(played("a", 1 * DAY), 0)
        db.chronologyDao().insertPlay(played("a", 2 * DAY), 0)
        db.chronologyDao().insertPlay(played("b", 3 * DAY, server = "srv-2"), 0)
        db.chronologyDao().insertPlay(played("c", 40 * DAY), 0)
        db.chronologyDao().insertPlay(played("c", 41 * DAY), 0)
        assertEquals(5, historyRows())

        // Plays from before day 30 go, on every server: only "Your top songs" reads the history,
        // and only within the window
        db.chronologyDao().insertPlay(played("d", 42 * DAY), 30 * DAY)

        assertEquals(3, historyRows())
        assertEquals(listOf("c", "d"), db.chronologyDao().getAllFrom(43 * DAY, 35 * DAY, "srv-1").answer()!!.map { it.id })
    }

    // ---- Saved lyrics --------------------------------------------------------------------------

    @Test
    fun savedLyricsAreOneRowPerSongAndFollowedLive() {
        val live = db.lyricsDao().observeOne("s1")
        assertNull(live.answer())

        db.lyricsDao().insert(LyricsCache("s1", lyrics = "first"))
        db.lyricsDao().insert(LyricsCache("s1", lyrics = "refreshed"))

        assertEquals("refreshed", db.lyricsDao().getOne("s1").lyrics)
        assertEquals("refreshed", live.answer()!!.lyrics)

        db.lyricsDao().delete("s1")
        assertNull(db.lyricsDao().getOne("s1"))
    }

    // ---- Offline star queue --------------------------------------------------------------------

    @Test
    fun queuedStarChangesAreKeptUntilSent() {
        val star = Favorite(1_000, "s1", null, null, true, "srv", "ana")
        val unstar = Favorite(1_001, null, "al-1", null, false, "srv", "ana")
        db.favoriteDao().insert(star)
        db.favoriteDao().insert(unstar)

        assertEquals(listOf(star, unstar), db.favoriteDao().getAll("srv", "ana"))

        db.favoriteDao().delete(star)
        assertEquals(listOf(unstar), db.favoriteDao().getAll("srv", "ana"))
    }

    // DATA-1 (v1 review): a login reads its own changes only, and claims those from before version 20
    @Test
    fun aLoginTakesItsOwnChangesAndTheUnownedOnly() {
        val mine = Favorite(1_000, "s1", null, null, true, "srv", "ana")
        val sameServerOtherUser = Favorite(1_001, "s2", null, null, true, "srv", "bob")
        val otherServer = Favorite(1_002, "s3", null, null, true, "srv-2", "ana")
        val unowned = Favorite(1_003, "s4", null, null, false)
        listOf(mine, sameServerOtherUser, otherServer, unowned).forEach(db.favoriteDao()::insert)

        assertEquals(listOf(mine, unowned.copy(serverId = "srv", user = "ana")), db.favoriteDao().takeAll("srv", "ana"))
        // Claimed once: bob finds none of them
        assertEquals(listOf(sameServerOtherUser), db.favoriteDao().takeAll("srv", "bob"))
    }

    @Test
    fun onlyUnownedChangesAreDroppedAtLogout() {
        val mine = Favorite(1_000, "s1", null, null, true, "srv", "ana")
        db.favoriteDao().insert(mine)
        db.favoriteDao().insert(Favorite(1_001, "s2", null, null, true))

        db.favoriteDao().deleteUnowned()

        assertEquals(listOf(mine), db.favoriteDao().takeAll("srv", "ana"))
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

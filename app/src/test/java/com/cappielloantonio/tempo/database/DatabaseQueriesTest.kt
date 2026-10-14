package com.cappielloantonio.tempo.database

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Chronology
import com.cappielloantonio.tempo.repository.ChronologyRepository
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.model.Favorite
import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.model.RecentSearch
import com.cappielloantonio.tempo.model.SessionMediaItem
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

    // ---- Queue ---------------------------------------------------------------------------------

    private fun queued(position: Int, id: String) = Queue(id).apply { trackOrder = position; title = "Song $id" }

    @Test
    fun theQueueReadsBackInPlayOrderWhateverTheOrderItWasWritten() {
        db.queueDao().insertAll(listOf(queued(2, "c"), queued(0, "a"), queued(1, "b")))

        assertEquals(listOf("a", "b", "c"), db.queueDao().allSimple.map { it.id })
        assertEquals(listOf("a", "b", "c"), db.queueDao().all.answer()!!.map { it.id })
    }

    @Test
    fun aSongQueuedTwiceKeepsBothPlaces() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "a")))

        assertEquals(listOf("a", "b", "a"), db.queueDao().allSimple.map { it.id })
        assertEquals(3, db.queueDao().count())
    }

    @Test
    fun replacingTheQueueLeavesOnlyTheNewOne() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "c")))

        db.queueDao().replaceAll(listOf(queued(0, "x"), queued(1, "y")))

        assertEquals(listOf("x", "y"), db.queueDao().allSimple.map { it.id })
    }

    @Test
    fun theResumePointIsTheMostRecentlyPlayedSongAndItsPosition() {
        db.queueDao().insertAll(listOf(queued(0, "a"), queued(1, "b"), queued(2, "c")))
        db.queueDao().setLastPlay("a", 1_000)
        db.queueDao().setResumePoint("b", 3_000, 17_682)
        db.queueDao().setLastPlay("c", 2_000)

        val last = db.queueDao().lastPlayed
        assertEquals("b", last.id)
        assertEquals(1, last.trackOrder)
        assertEquals(17_682L, last.playingChanged)
    }

    @Test
    fun anEmptyQueueHasNoResumePoint() {
        assertNull(db.queueDao().lastPlayed)
        assertEquals(0, db.queueDao().count())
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
    fun recentlyPlayedIsNewestFirstForThisServerOnly() {
        listOf(played("a", 1_000), played("b", 3_000), played("c", 2_000), played("other", 4_000, server = "srv-2"))
            .forEach(db.chronologyDao()::insert)

        assertEquals(listOf("b", "c", "a"), db.chronologyDao().getLastPlayed("srv-1", 10).answer()!!.map { it.id })
        assertEquals(listOf("b", "c"), db.chronologyDao().getLastPlayed("srv-1", 2).answer()!!.map { it.id })
    }

    @Test
    fun playingASongAgainMovesItToTheTopOnce() {
        db.chronologyDao().insert(played("a", 1_000))
        db.chronologyDao().insert(played("b", 2_000))
        db.chronologyDao().insert(played("a", 3_000))

        assertEquals(listOf("a", "b"), db.chronologyDao().getLastPlayed("srv-1", 10).answer()!!.map { it.id })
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
    fun recentlyPlayedListsASongOnceAtItsLatestPlay() {
        db.chronologyDao().insert(played("a", 1_000))
        db.chronologyDao().insert(played("b", 2_000))
        db.chronologyDao().insert(played("a", 3_000))
        db.chronologyDao().insert(played("c", 4_000))
        db.chronologyDao().insert(played("b", 5_000))

        val recent = db.chronologyDao().getLastPlayed("srv-1", 10).answer()!!

        assertEquals(listOf("b", "c", "a"), recent.map { it.id })
        assertEquals(listOf(5_000L, 4_000L, 3_000L), recent.map { it.timestamp })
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
    fun oldPlaysArePrunedButEachSongsLatestStays() {
        db.chronologyDao().insertPlay(played("a", 1 * DAY), 0)
        db.chronologyDao().insertPlay(played("a", 2 * DAY), 0)
        db.chronologyDao().insertPlay(played("b", 3 * DAY), 0)
        db.chronologyDao().insertPlay(played("b", 3 * DAY, server = "srv-2"), 0)
        db.chronologyDao().insertPlay(played("c", 40 * DAY), 0)
        db.chronologyDao().insertPlay(played("c", 41 * DAY), 0)
        assertEquals(6, historyRows())

        // Plays from before day 30 go, except each song's latest one on each server
        db.chronologyDao().insertPlay(played("d", 42 * DAY), 30 * DAY)

        assertEquals(6, historyRows())
        assertEquals(listOf("d", "c", "b", "a"), db.chronologyDao().getLastPlayed("srv-1", 10).answer()!!.map { it.id })
        assertEquals(listOf("b"), db.chronologyDao().getLastPlayed("srv-2", 10).answer()!!.map { it.id })
        assertEquals("both of this month's plays of c stay", listOf("c", "d"),
            db.chronologyDao().getAllFrom(43 * DAY, 35 * DAY, "srv-1").answer()!!.map { it.id })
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
        val star = Favorite(1_000, "s1", null, null, true)
        val unstar = Favorite(1_001, null, "al-1", null, false)
        db.favoriteDao().insert(star)
        db.favoriteDao().insert(unstar)

        assertEquals(listOf(star, unstar), db.favoriteDao().all)

        db.favoriteDao().delete(star)
        assertEquals(listOf(unstar), db.favoriteDao().all)
    }

    // ---- Recent searches -----------------------------------------------------------------------

    @Test
    fun recentSearchesAreNewestFirst() {
        db.recentSearchDao().insert(RecentSearch("bach", 1_000))
        db.recentSearchDao().insert(RecentSearch("zappa", 2_000))
        db.recentSearchDao().insert(RecentSearch("mozart", 3_000))

        assertEquals(listOf("mozart", "zappa", "bach"), db.recentSearchDao().recent)
    }

    @Test
    fun searchingAgainMovesASearchToTheTop() {
        db.recentSearchDao().insert(RecentSearch("bach", 1_000))
        db.recentSearchDao().insert(RecentSearch("zappa", 2_000))
        db.recentSearchDao().insert(RecentSearch("bach", 3_000))

        assertEquals(listOf("bach", "zappa"), db.recentSearchDao().recent)
    }

    @Test
    fun aRepeatedSearchIsKeptOnce() {
        db.recentSearchDao().insert(RecentSearch("nina simone"))
        db.recentSearchDao().insert(RecentSearch("nina simone"))
        db.recentSearchDao().insert(RecentSearch("bach"))

        assertEquals(2, db.recentSearchDao().recent.size)

        db.recentSearchDao().delete(RecentSearch("bach"))
        assertEquals(listOf("nina simone"), db.recentSearchDao().recent)
    }

    // ---- Android Auto's session items ----------------------------------------------------------

    private fun sessionItem(id: String, at: Long) = SessionMediaItem().apply { this.id = id; timestamp = at }

    @Test
    fun sessionItemsAreFoundByIdAndByTheBrowseThatListedThem() {
        db.sessionMediaItemDao().insertAll(listOf(sessionItem("s1", 100), sessionItem("s2", 100), sessionItem("s3", 200)))

        assertEquals("s2", db.sessionMediaItemDao().get("s2").id)
        assertEquals(listOf("s1", "s2"), db.sessionMediaItemDao().get(100L).map { it.id })

        db.sessionMediaItemDao().deleteAll()
        assertNull(db.sessionMediaItemDao().get("s1"))
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

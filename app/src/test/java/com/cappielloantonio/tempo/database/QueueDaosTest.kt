package com.cappielloantonio.tempo.database

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.testing.InMemoryDatabase
import com.cappielloantonio.tempo.testing.InMemoryDatabase.Companion.answer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The queue list and the per-queue song rows, against the real schema. */
@RunWith(AndroidJUnit4::class)
class QueueDaosTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var database: InMemoryDatabase
    private val list get() = database.db.queueListDao()
    private val songs get() = database.db.queueDao()

    @Before
    fun setUp() {
        database = InMemoryDatabase()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun queue(id: String, lastUsed: Long = 0, pinned: Boolean = false, type: String = "ALBUM", sourceId: String? = id) =
        QueueInfo(id).apply {
            this.lastUsed = lastUsed
            this.pinned = pinned
            sourceType = type
            this.sourceId = sourceId
        }.also { list.insert(it) }

    private fun row(id: String, order: Int = 0) = Queue(id).apply { trackOrder = order; title = "Song $id" }

    @Test
    fun aRatingReachesEveryQueuedCopyOfTheSongAndNoOther() {
        queue("A")
        queue("B")
        songs.replaceAll("A", listOf(row("rated", 0), row("other", 1)))
        songs.replaceAll("B", listOf(row("rated", 0)))

        songs.setUserRating("rated", 4)

        assertEquals(listOf(4, null), songs.getAllSimple("A").map { it.userRating })
        assertEquals(listOf(4), songs.getAllSimple("B").map { it.userRating })

        songs.setUserRating("rated", null)

        assertEquals(listOf(null, null), songs.getAllSimple("A").map { it.userRating })
    }

    @Test
    fun theListShowsPinnedQueuesFirstThenTheMostRecentlyUsed() {
        queue("A", lastUsed = 1)
        queue("B", lastUsed = 0, pinned = true)
        queue("C", lastUsed = 2)

        assertEquals(listOf("B", "C", "A"), list.getAllLive().answer()!!.map { it.info.id })
        assertEquals(listOf("B", "C", "A"), list.getAll().map { it.id })
    }

    @Test
    fun aSummaryCountsItsSongsAndFindsTheCurrentOne() {
        queue("A").apply { currentSongId = "b" }.also { list.update(it) }
        songs.replaceAll("A", listOf(row("a", 0), row("b", 1).apply { coverArtId = "cov-b" }, row("c", 2)))

        val summary = list.getAllLive().answer()!!.single()
        assertEquals(3, summary.songCount)
        assertEquals(1, summary.currentTrackOrder)
        assertEquals("cov-b", summary.coverArtId)
    }

    @Test
    fun findBySourceMatchesTypeAndId() {
        queue("q", type = "ALBUM", sourceId = "1")

        assertEquals("q", list.findBySource("ALBUM", "1")!!.id)
        assertNull(list.findBySource("PLAYLIST", "1"))
    }

    @Test
    fun evictionSkipsPinnedGeneratorAndCurrentQueues() {
        queue("A", lastUsed = 1, pinned = true)
        queue("G", lastUsed = 0, type = "GENERATOR")
        queue("B", lastUsed = 2)
        queue("C", lastUsed = 3)

        assertEquals("C", list.leastRecentlyUsedEvictable("B")!!.id)
        assertEquals("B", list.leastRecentlyUsedEvictable("C")!!.id)
        assertEquals(2, list.countCapped())
    }

    @Test
    fun replacingOneQueueLeavesTheOthersAlone() {
        songs.replaceAll("A", listOf(row("a1", 0), row("a2", 1)))
        songs.replaceAll("B", listOf(row("b1", 0)))
        songs.replaceAll("A", listOf(row("a3", 0)))

        assertEquals(listOf("a3"), songs.getAllSimple("A").map { it.id })
        assertEquals(listOf("b1"), songs.getAllSimple("B").map { it.id })
    }

    @Test
    fun songsReadBackInTrackOrder() {
        songs.replaceAll("A", listOf(row("c", 2), row("a", 0), row("b", 1)))

        assertEquals(listOf("a", "b", "c"), songs.getAllSimple("A").map { it.id })
        assertEquals(listOf("a", "b", "c"), songs.getAll("A").answer()!!.map { it.id })
    }

    @Test
    fun theSameTrackOrderCanExistInTwoQueues() {
        songs.replaceAll("A", listOf(row("x", 0)))
        songs.replaceAll("B", listOf(row("y", 0)))

        assertEquals(1, songs.count("A"))
        assertEquals(1, songs.count("B"))
    }

    @Test
    fun deletingAQueueRemovesOnlyItsSongs() {
        queue("A")
        queue("B")
        songs.replaceAll("A", listOf(row("a", 0)))
        songs.replaceAll("B", listOf(row("b", 0)))

        songs.deleteQueueAndSongs("A")

        assertNull(list.get("A"))
        assertEquals(0, songs.count("A"))
        assertEquals(1, songs.count("B"))
        assertEquals("B", list.get("B")!!.id)
    }

    @Test
    fun deletingEverythingEmptiesBothTables() {
        queue("A")
        songs.replaceAll("A", listOf(row("a", 0)))

        songs.deleteEverything()

        assertTrue(list.getAll().isEmpty())
        assertEquals(0, songs.count("A"))
    }

    @Test
    fun theResumePointIsScopedToItsQueue() {
        songs.replaceAll("A", listOf(row("x", 0)))
        songs.replaceAll("B", listOf(row("x", 0)))

        songs.setResumePoint("A", "x", 5, 700)

        assertEquals(700L, songs.getLastPlayed("A")!!.positionMs)
        assertNull(songs.getLastPlayed("B"))
    }

    // ---- Edits that write only the rows they change (code health PB-2) --------------------------

    private fun ids(queueId: String = "A") = songs.getAllSimple(queueId).map { "${it.trackOrder}:${it.id}" }

    private fun abcd() = songs.replaceAll("A", listOf(row("a", 0), row("b", 1), row("c", 2), row("d", 3)))

    @Test
    fun anInsertShiftsTheRowsAfterIt() {
        abcd()
        songs.replaceAll("B", listOf(row("z", 0)))

        songs.insertAt("A", 1, listOf(row("x"), row("y")))

        assertEquals(listOf("0:a", "1:x", "2:y", "3:b", "4:c", "5:d"), ids())
        assertEquals(listOf("0:z"), ids("B"))
    }

    @Test
    fun anInsertAtTheEndAppends() {
        abcd()

        songs.insertAt("A", 4, listOf(row("x")))

        assertEquals(listOf("0:a", "1:b", "2:c", "3:d", "4:x"), ids())
    }

    @Test
    fun aMoveDownClosesUpTheRowsBetween() {
        abcd()

        assertTrue(songs.move("A", 0, 2, "a"))

        assertEquals(listOf("0:b", "1:c", "2:a", "3:d"), ids())
    }

    @Test
    fun aMoveUpOpensRoomAtItsTarget() {
        abcd()

        assertTrue(songs.move("A", 3, 1, "d"))

        assertEquals(listOf("0:a", "1:d", "2:b", "3:c"), ids())
    }

    @Test
    fun aMoveOfASongThatIsntThereChangesNothing() {
        abcd()

        assertFalse(songs.move("A", 0, 2, "c"))

        assertEquals(listOf("0:a", "1:b", "2:c", "3:d"), ids())
    }

    @Test
    fun aRemoveClosesUpTheRowsAfter() {
        abcd()

        assertTrue(songs.removeAt("A", 1, "b"))

        assertEquals(listOf("0:a", "1:c", "2:d"), ids())
        assertFalse(songs.removeAt("A", 1, "b"))
    }

    @Test
    fun theSameSongTwiceMovesTheOneAtThePosition() {
        songs.replaceAll("A", listOf(row("a", 0), row("b", 1), row("a", 2)))

        assertTrue(songs.move("A", 2, 0, "a"))
        assertTrue(songs.removeAt("A", 1, "a"))

        assertEquals(listOf("0:a", "1:b"), ids())
    }

    // ---- Resume points (code health DB-1) -------------------------------------------------------

    @Test
    fun aReorderKeepsTheResumePointsAndNewSongsDropThem() {
        abcd()
        songs.setResumePoint("A", "c", 5, 700)

        songs.replaceAll("A", listOf(row("c", 0), row("a", 1)))
        assertEquals("c", songs.getLastPlayed("A")!!.songId)

        songs.replaceAllFresh("A", listOf(row("c", 0)))
        assertNull(songs.getLastPlayed("A"))
    }

    @Test
    fun aRemovedSongIsNoResumePoint() {
        abcd()
        songs.setResumePoint("A", "b", 5, 700)
        songs.setLastPlay("A", "a", 3)

        songs.removeAt("A", 1, "b")

        assertEquals("a", songs.getLastPlayed("A")!!.songId)
    }

    @Test
    fun aTrackChangeKeepsTheSongsEarlierPosition() {
        abcd()
        songs.setResumePoint("A", "b", 5, 700)
        songs.setLastPlay("A", "b", 9)

        val last = songs.getLastPlayed("A")!!
        assertEquals(9L, last.lastPlay)
        assertEquals(700L, last.positionMs)
    }

    @Test
    fun deletingAQueueTakesItsResumePoints() {
        queue("A")
        abcd()
        songs.setResumePoint("A", "b", 5, 700)

        songs.deleteQueueAndSongs("A")
        songs.replaceAll("A", listOf(row("b", 0)))

        assertNull(songs.getLastPlayed("A"))
    }

    @Test
    fun hasSongLooksOnlyInItsQueue() {
        songs.replaceAll("A", listOf(row("x", 0)))

        assertTrue(songs.hasSong("A", "x"))
        assertFalse(songs.hasSong("B", "x"))
    }

    @Test
    fun aQueueKeepsItsContentsVersion() {
        queue("A").apply { contentsVersion = 4 }.also { list.update(it) }

        assertEquals(4L, list.get("A")!!.contentsVersion)
    }
}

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

        assertEquals(700L, songs.getLastPlayed("A")!!.playingChanged)
        assertEquals(0L, songs.getAllSimple("B").single().playingChanged)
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

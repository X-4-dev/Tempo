package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The queue table's writes, run inside each call (FakeDatabase) against a mocked QueueDao. */
class QueueRepositoryTest {
    private lateinit var database: FakeDatabase
    private lateinit var dao: QueueDao
    private lateinit var repository: QueueRepository

    @Before
    fun setUp() {
        database = FakeDatabase()
        dao = database.dao(QueueDao::class.java)
        repository = QueueRepository()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun stored(vararg ids: String) = ids.mapIndexed { i, id -> Queue(id).apply { trackOrder = i } }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    @Suppress("UNCHECKED_CAST")
    private fun written(): List<Queue> {
        val rows = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Queue>>
        verify(dao).replaceAll(eq(""), rows.capture())
        return rows.value
    }

    private fun order(rows: List<Queue>) = rows.map { "${it.trackOrder}:${it.id}" }

    @Test
    fun songsAreInsertedAfterTheGivenPositionAndRenumbered() {
        `when`(dao.getAllSimple("")).thenReturn(stored("a", "b", "c"))

        repository.insertAll(songs("x", "y"), false, 1)

        assertEquals(listOf("0:a", "1:x", "2:y", "3:b", "4:c"), order(written()))
    }

    @Test
    fun aStalePositionIsClampedToTheEnd() {
        `when`(dao.getAllSimple("")).thenReturn(stored("a"))

        repository.insert(Child(id = "x"), false, 7)

        assertEquals(listOf("0:a", "1:x"), order(written()))
    }

    @Test
    fun aResetReplacesTheWholeQueue() {
        `when`(dao.getAllSimple("")).thenReturn(stored("a", "b"))

        repository.insertAll(songs("x", "y"), true, 0)

        assertEquals(listOf("0:x", "1:y"), order(written()))
    }

    @Test
    fun theCallersListCanChangeAfterTheCall() {
        // The write has to run after the caller changed its list: a real database thread, held busy
        val databaseThread = Executors.newSingleThreadExecutor()
        val inline = DatabaseWorker.replaceExecutorForTesting(databaseThread)
        try {
            val busy = CountDownLatch(1)
            databaseThread.execute { busy.await() }
            val songs = songs("x", "y").toMutableList()

            repository.insertAll(songs, true, 0)
            songs.clear()
            busy.countDown()

            databaseThread.shutdown()
            assertTrue(databaseThread.awaitTermination(5, TimeUnit.SECONDS))
        } finally {
            DatabaseWorker.replaceExecutorForTesting(inline)
        }

        assertEquals(listOf("0:x", "1:y"), order(written()))
    }

    @Test
    fun aReorderKeepsEachSongsResumePoint() {
        val before = stored("a", "b", "c")
        before[1].lastPlay = 500
        before[1].playingChanged = 42_000
        `when`(dao.getAllSimple("")).thenReturn(before)

        // Dragged: c, b, a, with a removed by a swipe
        repository.reorder(songs("c", "b"))

        val rows = written()
        assertEquals(listOf("0:c", "1:b"), order(rows))
        assertEquals(0L, rows[0].lastPlay)
        assertEquals(500L, rows[1].lastPlay)
        assertEquals(42_000L, rows[1].playingChanged)
    }

    @Test
    fun readsAnswerWhatTheTableHolds() {
        `when`(dao.getAllSimple("")).thenReturn(stored("a", "b"))
        `when`(dao.count("")).thenReturn(2)
        `when`(dao.getLastPlayed("")).thenReturn(null)

        assertEquals(listOf("a", "b"), repository.getMedia().map { it.id })
        assertEquals(2, repository.count())
        assertNull(repository.getLastPlayedMedia())
    }

    @Test
    fun clearingAndResumePointsAreWritten() {
        repository.deleteAll()
        repository.setLastPlayedTimestamp("a")
        repository.setResumePoint("b", 1_500)

        verify(dao).deleteSongs("")
        verify(dao).setLastPlay(eq(""), eq("a"), anyLong())
        verify(dao).setResumePoint(eq(""), eq("b"), anyLong(), eq(1_500L))
    }
}

package com.cappielloantonio.tempo.repository

import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.App
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import java.util.concurrent.AbstractExecutorService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.anyInt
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
    private lateinit var app: MockedStatic<App>
    private lateinit var prefs: FakePreferences

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        prefs = FakePreferences.installOn(app)
        prefs.edit().putString("current_queue_id", "Q").apply()
        database = FakeDatabase()
        dao = database.dao(QueueDao::class.java)
        repository = QueueRepository()
    }

    @After
    fun tearDown() {
        database.close()
        app.close()
    }

    private fun stored(vararg ids: String) = ids.mapIndexed { i, id -> Queue(id).apply { trackOrder = i } }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    @Suppress("UNCHECKED_CAST")
    private fun written(): List<Queue> {
        val rows = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Queue>>
        verify(dao).replaceAll(eq("Q"), rows.capture())
        return rows.value
    }

    @Suppress("UNCHECKED_CAST")
    private fun writtenFresh(queueId: String = "Q"): List<Queue> {
        val rows = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Queue>>
        verify(dao).replaceAllFresh(eq(queueId), rows.capture())
        return rows.value
    }

    @Suppress("UNCHECKED_CAST")
    private fun inserted(at: Int): List<String> {
        val rows = ArgumentCaptor.forClass(List::class.java) as ArgumentCaptor<List<Queue>>
        verify(dao).insertAt(eq("Q"), eq(at), rows.capture())
        return rows.value.map { it.id }
    }

    private fun order(rows: List<Queue>) = rows.map { "${it.trackOrder}:${it.id}" }

    @Test
    fun songsAreInsertedAtTheGivenPositionWithoutRewritingTheRest() {
        `when`(dao.count("Q")).thenReturn(3)

        repository.insertAll(songs("x", "y"), false, 1)

        assertEquals(listOf("x", "y"), inserted(1))
        verify(dao, never()).replaceAll(anyString(), anyList())
    }

    private fun storedRows(vararg ids: String) {
        `when`(dao.count("Q")).thenReturn(ids.size)
        `when`(dao.getAllSimple("Q")).thenReturn(ids.mapIndexed { i, id -> Queue(Child(id = id)).apply { trackOrder = i } })
    }

    // Offline the player holds only the downloaded rows (here a, c, e): its position 2 is row 3
    @Test
    fun songsThePlayerTookGoAfterTheRowOfTheSongBeforeThemNotAtThePlayersPosition() {
        storedRows("a", "b", "c", "d", "e")

        repository.insertAllAfter(songs("x"), 2, "c", 0)

        assertEquals(listOf("x"), inserted(3))
    }

    @Test
    fun aSongQueuedTwiceIsFoundByWhichOfItsRowsItIs() {
        storedRows("a", "b", "a", "c")

        repository.insertAllAfter(songs("x"), 2, "a", 1)

        assertEquals(listOf("x"), inserted(3))
    }

    @Test
    fun withoutTheSongBeforeThemThePlayersPositionIsUsedClamped() {
        storedRows("a", "b")

        repository.insertAllAfter(songs("x"), 0, null, 0)
        assertEquals(listOf("x"), inserted(0))

        repository.insertAllAfter(songs("y"), 9, "gone", 0)
        assertEquals(listOf("y"), inserted(2))
    }

    @Test
    fun aStalePositionIsClampedToTheEnd() {
        `when`(dao.count("Q")).thenReturn(1)

        repository.insert(Child(id = "x"), false, 7)

        assertEquals(listOf("x"), inserted(1))
    }

    @Test
    fun aResetReplacesTheWholeQueue() {
        `when`(dao.getAllSimple("Q")).thenReturn(stored("a", "b"))

        repository.insertAll(songs("x", "y"), true, 0)

        assertEquals(listOf("0:x", "1:y"), order(writtenFresh()))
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

        assertEquals(listOf("0:x", "1:y"), order(writtenFresh()))
    }

    @Test
    fun aReorderLeavesTheResumePointsAlone() {
        // Dragged: c, b, a, with a removed by a swipe. The resume points live in their own table (DB-1)
        repository.reorder(songs("c", "b"))

        assertEquals(listOf("0:c", "1:b"), order(written()))
        verify(dao, never()).deleteResume(anyString())
        verify(dao, never()).replaceAllFresh(anyString(), anyList())
    }

    @Test
    fun aDragMovesOnlyTheRowsBetween() {
        `when`(dao.move("Q", 0, 2, "a")).thenReturn(true)

        repository.move(songs("b", "c", "a"), 0, 2)

        verify(dao).move("Q", 0, 2, "a")
        verify(dao, never()).replaceAll(anyString(), anyList())
    }

    @Test
    fun aDragTheTableDoesntMatchRewritesTheQueueFromTheList() {
        `when`(dao.move("Q", 0, 2, "a")).thenReturn(false)

        repository.move(songs("b", "c", "a"), 0, 2)

        assertEquals(listOf("0:b", "1:c", "2:a"), order(written()))
    }

    @Test
    fun aSwipeDeletesOneRow() {
        `when`(dao.removeAt("Q", 1, "b")).thenReturn(true)

        repository.removeAt(songs("a", "c"), 1, "b")

        verify(dao).removeAt("Q", 1, "b")
        verify(dao, never()).replaceAll(anyString(), anyList())
    }

    @Test
    fun aSwipeTheTableDoesntMatchRewritesTheQueueFromTheList() {
        repository.removeAt(songs("a", "c"), 1, "b")

        assertEquals(listOf("0:a", "1:c"), order(written()))
    }

    @Test
    fun readsAnswerWhatTheTableHolds() {
        `when`(dao.getAllSimple("Q")).thenReturn(stored("a", "b"))
        `when`(dao.getLastPlayed("Q")).thenReturn(null)

        assertEquals(listOf("a", "b"), repository.getMedia("Q").map { it.id })
        assertNull(repository.getLastPlayedMedia("Q"))
    }

    @Test
    fun resumePointsAreWrittenToTheCurrentQueue() {
        repository.setLastPlayedTimestamp("Q", "a")

        verify(dao).setLastPlay(eq("Q"), eq("a"), anyLong())
    }

    /** An executor that holds every task until the test runs them. */
    private class Held : AbstractExecutorService() {
        val tasks = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { tasks.add(command) }
        fun runAll() { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
        override fun shutdown() {}
        override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    @Test
    fun writesGoToTheQueueThatWasCurrentWhenTheyWereAsked() {
        val held = Held()
        val direct = DatabaseWorker.replaceExecutorForTesting(held)
        try {
            repository.insertAll(songs("x"), false, 0)
            prefs.edit().putString("current_queue_id", "R").apply()
            held.runAll()
        } finally {
            DatabaseWorker.replaceExecutorForTesting(direct)
        }

        verify(dao).insertAt(eq("Q"), anyInt(), anyList())
        verify(dao, never()).insertAt(eq("R"), anyInt(), anyList())
    }

    @Test
    fun withNoCurrentQueueNothingIsWritten() {
        prefs.edit().remove("current_queue_id").apply()

        repository.insertAll(songs("x"), false, 0)

        verify(dao, never()).insertAt(anyString(), anyInt(), anyList())
    }

    @Test
    fun replaceSongsWritesTheNamedQueueNotTheCurrentOne() {
        repository.replaceSongs("R", songs("x"))

        writtenFresh("R")
    }

    @Test
    fun aPositionIsSavedToTheNamedQueueAndReadBack() {
        repository.savePosition("R", "x", 900)
        verify(dao).setResumePoint(eq("R"), eq("x"), anyLong(), eq(900L))

        `when`(dao.position("R", "x")).thenReturn(900L)
        assertEquals(900L, repository.position("R", "x"))
        assertEquals(0L, repository.position("R", "never"))
    }
}

package com.cappielloantonio.tempo.database

import com.cappielloantonio.tempo.database.dao.QueueDao
import com.cappielloantonio.tempo.model.Queue
import com.cappielloantonio.tempo.repository.QueueRepository
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.FakeDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doCallRealMethod
import org.mockito.Mockito.`when`
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `DatabaseWorker.read` blocks its caller until every write asked for before it has landed, and
 * the app calls it from the main thread (archive/handoff/CODE_HEALTH_ROADMAP.md DATA-2: the queue-loaded
 * check at start-up and after login, saving the play queue, Home's offline stars). These pin both
 * halves before Phase 3 makes those reads asynchronous: the ordering must stay, the blocking must go.
 *
 * On a real database thread; the queue table is a list behind the DAO's mock.
 */
class BlockingReadsTest {
    @get:Rule
    val app = AppRule()

    private lateinit var database: FakeDatabase
    private lateinit var databaseThread: ExecutorService
    private lateinit var replaced: ExecutorService
    private val caller = Executors.newSingleThreadExecutor()

    // The queue table: queue Q's rows, and a gate the next replace waits at
    private val rows = mutableListOf<Queue>()
    private var gate: CountDownLatch? = null

    @Before
    fun setUp() {
        app.prefs.edit().putString("current_queue_id", "Q").apply()
        database = FakeDatabase()
        databaseThread = Executors.newSingleThreadExecutor { Thread(it, "test-database") }
        replaced = DatabaseWorker.replaceExecutorForTesting(databaseThread)

        val dao = database.dao(QueueDao::class.java)
        `when`(dao.getAllSimple("Q")).thenAnswer { synchronized(rows) { ArrayList(rows) } }
        `when`(dao.count("Q")).thenAnswer { synchronized(rows) { rows.size } }
        doAnswer {
            gate?.await(5, TimeUnit.SECONDS)
            synchronized(rows) {
                rows.clear()
                rows.addAll(it.getArgument(1))
            }
            null
        }.`when`(dao).replaceAll(anyString(), anyList())
        doCallRealMethod().`when`(dao).replaceAllFresh(anyString(), anyList())
        doAnswer {
            gate?.await(5, TimeUnit.SECONDS)
            synchronized(rows) { rows.addAll(it.getArgument<Int>(1), it.getArgument(2)) }
            null
        }.`when`(dao).insertAt(anyString(), anyInt(), anyList())
    }

    @After
    fun tearDown() {
        gate?.countDown()
        DatabaseWorker.replaceExecutorForTesting(replaced)
        databaseThread.shutdownNow()
        caller.shutdownNow()
        database.close()
    }

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    /** Holds the database thread inside the next queue write until [release]. */
    private fun holdTheNextWrite() {
        gate = CountDownLatch(1)
    }

    private fun release() = gate!!.countDown()

    // Static mocks belong to the thread that made them: the other thread gets its own App, on the same preferences
    private fun <T> onAnotherThread(read: () -> T): CompletableFuture<T> = CompletableFuture.supplyAsync({
        val prefs = app.prefs
        org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.App::class.java).use { other ->
            val instance = org.mockito.Mockito.mock(com.cappielloantonio.tempo.App::class.java)
            `when`(instance.preferences).thenReturn(prefs)
            other.`when`<com.cappielloantonio.tempo.App> { com.cappielloantonio.tempo.App.getInstance() }.thenReturn(instance)
            read()
        }
    }, caller)

    /** Gives a blocked read time to show it is blocked (it can only be early, never wrong). */
    private fun CompletableFuture<*>.stillWaiting(): Boolean = try {
        get(200, TimeUnit.MILLISECONDS)
        false
    } catch (e: java.util.concurrent.TimeoutException) {
        true
    }

    @Test
    fun aReadWaitsWhileAWriteAskedForBeforeItIsRunning() {
        val writing = CountDownLatch(1)
        DatabaseWorker.write { writing.await(5, TimeUnit.SECONDS) }

        val read = onAnotherThread { DatabaseWorker.read({ "answer" }, null) }

        // Today the caller is stuck for as long as the write takes: on the main thread, a frozen screen
        assertEquals(true, read.stillWaiting())
        writing.countDown()
        assertEquals("answer", read.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun theQueueLoadedCheckWaitsForAndSeesAQueueStoredJustBefore() {
        holdTheNextWrite()
        QueueRepository().insertAll(songs("a", "b", "c"), true, 0)

        // MainViewModel.isQueueLoaded, as MainActivity asks it on the main thread
        val repository = QueueRepository()
        val loaded = onAnotherThread { repository.count() != 0 }

        assertEquals(true, loaded.stillWaiting())
        release()
        assertEquals(true, loaded.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun savingThePlayQueueReadsTheSongsAddedJustBefore() {
        QueueRepository().insertAll(songs("a", "b"), true, 0)
        holdTheNextWrite()
        QueueRepository().insertAll(songs("c"), false, 2)

        // PlayerBottomSheetViewModel.savePlayQueue reads the current queue's songs
        val repository = QueueRepository()
        val saved = onAnotherThread { repository.media.map { it.id } }

        assertEquals(true, saved.stillWaiting())
        release()
        assertEquals(listOf("a", "b", "c"), saved.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun withNoQueueTheCheckSaysNotLoadedWithoutWaitingForAnything() {
        val repository = QueueRepository()
        val loaded = onAnotherThread { repository.count() != 0 }
        assertFalse(loaded.get(5, TimeUnit.SECONDS))
    }
}

package com.cappielloantonio.tempo.library

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SyncDao
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.RecordingWorkOps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.Executor

/**
 * Reads around a switch of account or server (handoff/CODE_HEALTH_ROADMAP.md LIB-R2, LIB-R4):
 * what a read sent for one library answers once another is open, and what a library whose state
 * can't be read leaves behind. Pinned before Phase 5 and changed by it (code health LIB-R2, LIB-R4).
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AccountSwitchTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val library = LocalLibrary.get()
    private val direct = Executor { it.run() }
    private lateinit var work: RecordingWorkOps

    // Reads and answers the test runs by hand
    private val reads = ArrayDeque<Runnable>()
    private val answers = ArrayDeque<Runnable>()

    @Before
    fun setUp() {
        library.resetForTesting()
        library.executorsForTesting(direct, direct)
        library.openerForTesting(InMemoryLibrary.fileOpener)
        work = RecordingWorkOps().install()
    }

    @After
    fun tearDown() {
        library.resetForTesting()
        work.close()
        context.getDatabasePath("x").parentFile!!.listFiles()?.filter { it.name.startsWith("library_") }?.forEach(File::delete)
    }

    /** Song ids in the library [db], as the 46 read sites do: the database is taken before the read. */
    private fun songIds(db: LibraryDatabase): List<String> =
        db.openHelper.readableDatabase.query("SELECT id FROM song ORDER BY id").use { cursor ->
            val ids = ArrayList<String>()
            while (cursor.moveToNext()) ids.add(cursor.getString(0))
            ids
        }

    private fun openWithSong(serverId: String, song: String) {
        library.activate(serverId, "bob")
        library.database()!!.syncDao().upsertSongs(listOf(SongRow(id = song, albumId = "a", title = "T")))
    }

    @Test
    fun anAnswerReadBeforeASwitchAnswersAsAFailureAfterIt() {
        // LIB-R4: it recorded no generation, and the previous account's songs reached the new one's screen
        openWithSong("s1", "on-s1")
        library.executorsForTesting(direct, Executor { answers.addLast(it) })
        val delivered = mutableListOf<List<String>>()

        val db = library.database()!!
        library.read({ songIds(db) }, { delivered.add(it) }, { delivered.add(listOf("failed")) })

        library.executorsForTesting(direct, direct)
        openWithSong("s2", "on-s2")
        while (answers.isNotEmpty()) answers.removeFirst().run()

        assertEquals(listOf(listOf("failed")), delivered)
    }

    @Test
    fun aReadStillQueuedWhenItsLibraryClosesDoesntRun() {
        // The switch closed its database, but Room opened the closed file again for the next query,
        // and the read answered the previous account's songs (LIB-R4)
        openWithSong("s1", "on-s1")
        library.executorsForTesting(Executor { reads.addLast(it) }, direct)
        val delivered = mutableListOf<List<String>>()

        val db = library.database()!!
        library.read({ songIds(db) }, { delivered.add(it) }, { delivered.add(listOf("failed")) })

        library.executorsForTesting(direct, direct)
        openWithSong("s2", "on-s2")
        var ran = false
        while (reads.isNotEmpty()) reads.removeFirst().run()
        library.read({ ran = true }, {}, {})

        assertEquals(listOf(listOf("failed")), delivered)
        assertTrue("a read for the new library runs", ran)
    }

    @Test
    fun aReadSentAfterTheSwitchSeesOnlyTheNewLibrary() {
        openWithSong("s1", "on-s1")
        openWithSong("s2", "on-s2")
        val delivered = mutableListOf<List<String>>()

        val db = library.database()!!
        library.read({ songIds(db) }, { delivered.add(it) }, {})

        assertEquals(listOf(listOf("on-s2")), delivered)
    }

    @Test
    fun aLibraryWhoseStateCannotBeReadIsNotSetUpAndSaysWhy() {
        // LIB-R2: nothing was published, so whatever waited for "set up or not" waited for good
        val broken = mock(LibraryDatabase::class.java)
        val sync = mock(SyncDao::class.java)
        `when`(sync.state()).thenThrow(RuntimeException("database disk image is malformed"))
        `when`(broken.syncDao()).thenReturn(sync)
        library.openerForTesting { _, _ -> broken }

        library.activate("s1", "bob")

        assertEquals(false, library.setUp().value)
        assertEquals(com.cappielloantonio.tempo.library.LibraryHealth.Problem.UNREADABLE, com.cappielloantonio.tempo.library.LibraryHealth.problem())

        // A disk error says so
        org.mockito.Mockito.doThrow(android.database.sqlite.SQLiteDiskIOException("disk I/O error")).`when`(sync).state()
        library.activate("s2", "bob")
        assertEquals(com.cappielloantonio.tempo.library.LibraryHealth.Problem.DISK_ERROR, com.cappielloantonio.tempo.library.LibraryHealth.problem())
    }

    @Test
    fun aWriteForAClosedLibraryIsntMade() {
        openWithSong("s1", "on-s1")
        library.executorsForTesting(Executor { reads.addLast(it) }, direct)
        var wrote = false

        library.write { wrote = true }
        library.executorsForTesting(direct, direct)
        openWithSong("s2", "on-s2")
        while (reads.isNotEmpty()) reads.removeFirst().run()

        assertEquals(false, wrote)
    }

    @Test
    fun twoActivationsAtOnceOpenOneLibrary() {
        // LIB-R3: each could check, find none open and open the file: one connection pool leaked
        val opened = java.util.concurrent.atomic.AtomicInteger()
        // A slow open, as a real file can be: the window the race needs
        library.openerForTesting { context, name -> opened.incrementAndGet(); Thread.sleep(50); InMemoryLibrary.fileOpener(context, name) }
        library.contextForTesting(context)
        val start = java.util.concurrent.CountDownLatch(1)
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = (1..4).map {
            Thread {
                start.await()
                try {
                    library.activate("s1", "bob")
                } catch (e: Throwable) {
                    failures.add(e)
                }
            }
        }
        threads.forEach(Thread::start)
        start.countDown()
        threads.forEach { it.join(5_000) }

        assertEquals(emptyList<Throwable>(), failures.toList())
        assertEquals(1, opened.get())
    }
}

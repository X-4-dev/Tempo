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
 * can't be read leaves behind. Pinned as they are today, before Phase 5 changes them; each test
 * says what it should become.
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
    fun anAnswerReadBeforeASwitchIsStillDeliveredAfterItToday() {
        // LIB-R4: the read records no generation, so the previous account's songs reach the screen
        // of the new one. Phase 5 drops the answer instead; change this test then.
        openWithSong("s1", "on-s1")
        library.executorsForTesting(direct, Executor { answers.addLast(it) })
        val delivered = mutableListOf<List<String>>()

        val db = library.database()!!
        library.read({ songIds(db) }, { delivered.add(it) }, { delivered.add(listOf("failed")) })

        library.executorsForTesting(direct, direct)
        openWithSong("s2", "on-s2")
        while (answers.isNotEmpty()) answers.removeFirst().run()

        assertEquals(listOf(listOf("on-s1")), delivered)
    }

    @Test
    fun aReadStillQueuedWhenItsLibraryClosesReadsThatLibraryAnywayToday() {
        // The switch closed its database, but Room opens a closed file again on the next query, so
        // the read answers the previous account's songs. Phase 5 drops it (LIB-R4).
        openWithSong("s1", "on-s1")
        library.executorsForTesting(Executor { reads.addLast(it) }, direct)
        val delivered = mutableListOf<List<String>>()

        val db = library.database()!!
        library.read({ songIds(db) }, { delivered.add(it) }, { delivered.add(listOf("failed")) })

        library.executorsForTesting(direct, direct)
        openWithSong("s2", "on-s2")
        while (reads.isNotEmpty()) reads.removeFirst().run()

        assertEquals(listOf(listOf("on-s1")), delivered)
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
    fun aLibraryWhoseStateCannotBeReadLeavesItsSetUpUnknownForGoodToday() {
        // LIB-R2: the state read fails (a corrupt file, a disk error) and nothing is published, so
        // whatever waits for "set up or not" waits for good. Phase 5 publishes not set up, and an error.
        val broken = mock(LibraryDatabase::class.java)
        val sync = mock(SyncDao::class.java)
        `when`(sync.state()).thenThrow(RuntimeException("database disk image is malformed"))
        `when`(broken.syncDao()).thenReturn(sync)
        library.openerForTesting { _, _ -> broken }

        library.activate("s1", "bob")

        assertNull(library.setUp().value)
    }
}

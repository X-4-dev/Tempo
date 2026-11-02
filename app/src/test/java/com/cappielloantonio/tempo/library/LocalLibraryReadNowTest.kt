package com.cappielloantonio.tempo.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * A read made on a background lane of its own (the generators'), through the library (code health
 * LIB-T2): counted as a read, and dropped when the account changes while it runs.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LocalLibraryReadNowTest {
    @get:org.junit.Rule
    val app = com.cappielloantonio.tempo.testing.AppRule()

    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
    }

    @Test
    fun itAnswersTheQueryAndCountsAsAReadWhileItRuns() {
        var busyWhileRunning = false

        val answer = LocalLibrary.get().readNow { db, _ ->
            busyWhileRunning = LocalLibrary.get().busy()
            db.syncDao().syncedLibraryIds().size
        }

        assertEquals(0, answer)
        assertTrue(busyWhileRunning)
        assertFalse(LocalLibrary.get().busy())
    }

    @Test
    fun anAnswerFromBeforeAnAccountSwitchIsDropped() {
        val answer = LocalLibrary.get().readNow { _, _ ->
            LocalLibrary.get().close() // the account changes while the query runs
            listOf("another account's song")
        }

        assertNull(answer)
    }

    @Test
    fun aFailedQueryAnswersNull() {
        assertNull(LocalLibrary.get().readNow<Int> { _, _ -> throw IllegalStateException("disk I/O error") })
    }

    @Test
    fun withoutALibraryThereIsNothingToRead() {
        LocalLibrary.get().close()

        assertNull(LocalLibrary.get().readNow { _, _ -> 1 })
    }
}

package com.cappielloantonio.tempo.library.db

import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.read.CountedPagingSource
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * v1 review LIB-3: a library closed by an account switch isn't opened again by what still holds it
 * (Room 2.7.2 opens a closed file again for the next query), and the lists paging through it move on.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ClosedForGoodTest {
    @get:Rule
    val app = com.cappielloantonio.tempo.testing.AppRule()

    private var library: InMemoryLibrary? = null

    @After
    fun tearDown() {
        library?.close()
        ApplicationProvider.getApplicationContext<android.content.Context>().deleteDatabase(FILE)
    }

    /** Runs [block] off the main thread, as the app's library calls are; its failure is rethrown here. */
    private fun <T> offMain(block: () -> T): T {
        var result: Result<T>? = null
        val thread = Thread { result = runCatching(block) }
        thread.start()
        thread.join()
        return result!!.getOrThrow()
    }

    @Test
    fun theAppsLibraryIsntOpenedAgainOnceClosed() {
        val db = LibraryDatabase.open(ApplicationProvider.getApplicationContext(), FILE)
        offMain { db.syncDao().state() }
        db.close()

        val failure = offMain { runCatching { db.syncDao().state() }.exceptionOrNull() }

        assertTrue(failure.toString(), failure is LibraryClosedException)
        assertFalse(db.isOpen)
    }

    @Test
    fun aReadMadeAsTheLibraryClosesAnswersNothingAndLeavesItClosed() {
        val opened = InMemoryLibrary().also { library = it }

        val answer = LocalLibrary.get().readNow { db, _ ->
            LocalLibrary.get().close() // the account changes while the read runs
            db.syncDao().state()
        }

        assertNull(answer)
        assertFalse(opened.db.isOpen)
    }

    @Test
    fun closingTheLibraryInvalidatesTheListsPagingThroughIt() {
        val opened = InMemoryLibrary().also { library = it }
        val source = CountedPagingSource(opened.db, arrayOf("album"), { 0 }) { _, _ -> emptyList<String>() }

        LocalLibrary.get().close()

        assertTrue(source.invalid)
    }

    @Test
    fun aPageAskedOfAClosedLibraryIsInvalidNotAFailure() {
        val opened = InMemoryLibrary().also { library = it }
        val dao = opened.db.syncDao()
        val source = CountedPagingSource(opened.db, arrayOf("album"), { dao.state()?.scanId?.toInt() ?: 0 }) { _, _ -> emptyList<String>() }
        opened.db.close()

        val result = runBlocking { source.load(PagingSource.LoadParams.Refresh(null, 20, false)) }

        assertEquals(PagingSource.LoadResult.Invalid<Int, String>().javaClass, result.javaClass)
        assertFalse(opened.db.isOpen)
    }

    @Test
    fun roomsOwnRefreshQueuedBeforeTheCloseDoesntFail() {
        // A sync's write queues Room's invalidation refresh on the reads lane; an account switch can
        // close the library before it runs. Room 2.7.2 checks the library is open first, so the guard
        // never fails Room's own work: this pins that (it passes with the guard broken too)
        val queued = ArrayDeque<Runnable>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LibraryDatabase::class.java)
            .setQueryExecutor { queued.addLast(it) }
            .setTransactionExecutor { it.run() }
            .openHelperFactory(ClosedForGood(androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()))
            .build()
        val observer = object : androidx.room.InvalidationTracker.Observer(arrayOf("genre")) {
            override fun onInvalidated(tables: Set<String>) = Unit
        }
        offMain {
            db.invalidationTracker.addObserver(observer)
            db.runInTransaction { db.syncDao().insertIgnoreGenres(listOf(GenreRow(id = "g1", name = "Rock"))) }
        }
        assertTrue("Room queued its refresh", queued.isNotEmpty())
        db.close()

        val failures = offMain {
            val found = mutableListOf<Throwable>()
            while (queued.isNotEmpty()) runCatching { queued.removeFirst().run() }.exceptionOrNull()?.let { found += it }
            found
        }

        assertEquals(emptyList<Throwable>(), failures)
        assertFalse(db.isOpen)
    }

    private companion object {
        const val FILE = "closed-for-good.db"
    }
}

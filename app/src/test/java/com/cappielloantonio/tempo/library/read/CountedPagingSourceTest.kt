package com.cappielloantonio.tempo.library.read

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assert.assertFalse
import com.cappielloantonio.tempo.library.LocalLibrary
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The catalogues' source for a stored order: pages both ways, its own count, and a sync's writes. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CountedPagingSourceTest {
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        library = InMemoryLibrary()
        library.db.syncDao().upsertAlbums((1..10).map { AlbumRow(id = "a%02d".format(it), name = "A$it", sortName = "a%02d".format(it)) })
    }

    @After
    fun tearDown() = library.close()

    private fun source() = AlbumPagingSources.local(library.db, Constants.ALBUM_ORDER_BY_NAME, 1, null)!!

    private fun load(source: PagingSource<Int, AlbumRow>, params: PagingSource.LoadParams<Int>) =
        runBlocking { source.load(params) as PagingSource.LoadResult.Page }

    @Test
    fun theStoredOrdersAreCountedWithoutTheirSort() {
        assertTrue(source() is CountedPagingSource)
        assertTrue("with a library too", AlbumPagingSources.local(library.db, Constants.ALBUM_ORDER_BY_NAME, 1, 1) is CountedPagingSource)
        assertTrue(ArtistPagingSources.local(library.db, Constants.ARTIST_ORDER_BY_NAME, 1, 1) is CountedPagingSource)
    }

    @Test
    fun aLibrarysCountIsItsOwn() {
        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "b1", name = "B", sortName = "b1", libraryId = 2)))

        val page = load(AlbumPagingSources.local(library.db, Constants.ALBUM_ORDER_BY_NAME, 1, 2)!!, PagingSource.LoadParams.Refresh(null, 3, false))

        assertEquals(listOf("b1"), page.data.map { it.id })
        assertEquals(0, page.itemsAfter)
    }

    @Test
    fun aRefreshInTheMiddlePagesBothWays() {
        val source = source()

        val middle = load(source, PagingSource.LoadParams.Refresh(4, 3, false))
        assertEquals(listOf("a05", "a06", "a07"), middle.data.map { it.id })
        assertEquals(4, middle.itemsBefore)
        assertEquals(3, middle.itemsAfter)

        val before = load(source, PagingSource.LoadParams.Prepend(middle.prevKey!!, 3, false))
        assertEquals(listOf("a02", "a03", "a04"), before.data.map { it.id })
        val first = load(source, PagingSource.LoadParams.Prepend(before.prevKey!!, 3, false))
        assertEquals("only what is left before", listOf("a01"), first.data.map { it.id })
        assertNull(first.prevKey)

        val after = load(source, PagingSource.LoadParams.Append(middle.nextKey!!, 3, false))
        assertEquals(listOf("a08", "a09", "a10"), after.data.map { it.id })
        assertNull("the last page", after.nextKey)
    }

    @Test
    fun aRefreshPastTheEndShowsTheLastPage() {
        val page = load(source(), PagingSource.LoadParams.Refresh(50, 3, false))

        assertEquals(listOf("a08", "a09", "a10"), page.data.map { it.id })
        assertNull(page.nextKey)
    }

    @Test
    fun aWriteToTheAlbumsInvalidatesIt() = runBlocking {
        val source = source()
        load(source, PagingSource.LoadParams.Refresh(null, 3, false))

        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a11", name = "New")))

        // The tracker answers on Room's executor: bounded, so a source that never hears fails here
        withTimeout(5_000) { while (!source.invalid) delay(5) }
    }

    @Test
    fun whileASyncRunsTheListRefreshesOnceAWhileNotOnEveryWrite() = runBlocking {
        // LIB-P11: every committed page re-ran each visible list's count and page
        val source = source()
        load(source, PagingSource.LoadParams.Refresh(null, 3, false))
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        // What is due already runs first: a task left waiting made the wait below end before the
        // refresh was posted, which then fell after the idle (an order-dependent failure, 2026-11-03)
        looper.idle()
        LocalLibrary.syncStarted()
        try {
            library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a11", name = "New")))
            library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a12", name = "Newer")))
            // The tracker answers on Room's executor; then one refresh waits on the main thread
            withTimeout(5_000) { while (looper.nextScheduledTaskTime == java.time.Duration.ZERO) delay(5) }
            assertFalse("not at once", source.invalid)

            looper.idleFor(java.time.Duration.ofMillis(CountedPagingSource.SYNC_REFRESH_MS))
            assertTrue(source.invalid)
        } finally {
            LocalLibrary.syncEnded()
        }
    }
}

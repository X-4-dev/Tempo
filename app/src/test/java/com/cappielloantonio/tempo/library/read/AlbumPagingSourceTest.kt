package com.cappielloantonio.tempo.library.read

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.LocalLibrary
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.AlbumList2
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The album catalogue's pages: local orders, search, the active library, and the server-ranked sorts. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AlbumPagingSourceTest {
    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        Preferences.setServerId("srv-1")
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        server.close()
    }

    private fun albums(vararg rows: AlbumRow) = library.db.syncDao().upsertAlbums(rows.toList())

    /** Every page of [source], [size] at a time: the ids in order, and the keys each page was loaded at. */
    private fun pages(source: PagingSource<Int, AlbumRow>, size: Int = 3): Pair<List<String>, List<Int?>> = runBlocking {
        val ids = mutableListOf<String>()
        val keys = mutableListOf<Int?>()
        var key: Int? = null
        var first = true
        while (first || key != null) {
            keys += key
            val params = if (first) PagingSource.LoadParams.Refresh(key, size, false) else PagingSource.LoadParams.Append(key!!, size, false)
            val page = source.load(params) as PagingSource.LoadResult.Page
            ids += page.data.map { it.id }
            key = page.nextKey
            first = false
        }
        ids to keys
    }

    private fun local(sort: String, query: String? = null, seed: Long = 7, lib: Int? = null) =
        AlbumPagingSources.local(library.db.browseDao(), sort, query, seed, lib)!!

    @Test
    fun albumsPageInSortNameOrderWithoutGapsOrRepeats() {
        albums(*listOf("g", "c", "a", "e", "b", "f", "d").map { AlbumRow(id = it, name = it.uppercase(), sortName = it) }.toTypedArray())

        val (ids, keys) = pages(local(Constants.ALBUM_ORDER_BY_NAME))

        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g"), ids)
        assertEquals(listOf(null, 3, 6), keys)
    }

    @Test
    fun equalSortNamesKeepAStableOrder() {
        albums(AlbumRow(id = "z", name = "Same", sortName = "same"), AlbumRow(id = "m", name = "Same", sortName = "same"), AlbumRow(id = "a", name = "Same", sortName = "same"))

        assertEquals(listOf("a", "m", "z"), pages(local(Constants.ALBUM_ORDER_BY_NAME), size = 1).first)
    }

    @Test
    fun eachSortHasItsOrder() {
        albums(
            AlbumRow(id = "a1", name = "B", sortName = "b", albumArtistSort = "zed", maxYear = 1990, createdAt = 3),
            AlbumRow(id = "a2", name = "A", sortName = "a", albumArtistSort = "abba", maxYear = 2010, createdAt = 1),
            AlbumRow(id = "a3", name = "C", sortName = "c", albumArtistSort = "moby", maxYear = 2000, createdAt = 2),
        )

        assertEquals(listOf("a2", "a3", "a1"), pages(local(Constants.ALBUM_ORDER_BY_ARTIST)).first)
        assertEquals(listOf("a1", "a3", "a2"), pages(local(Constants.ALBUM_ORDER_BY_YEAR)).first)
        assertEquals(listOf("a1", "a3", "a2"), pages(local(Constants.ALBUM_ORDER_BY_RECENTLY_ADDED)).first)
    }

    @Test
    fun theSearchBoxMatchesAlbumNamesLocally() {
        albums(AlbumRow(id = "a1", name = "Kind of Blue", sortName = "kind of blue"), AlbumRow(id = "a2", name = "Blue Train", sortName = "blue train"), AlbumRow(id = "a3", name = "Giant Steps", sortName = "giant steps"))

        assertEquals(listOf("a2", "a1"), pages(local(Constants.ALBUM_ORDER_BY_NAME, query = "blu")).first)
        assertEquals(listOf("a1"), pages(local(Constants.ALBUM_ORDER_BY_YEAR, query = "kind blue")).first)
        assertEquals("punctuation alone filters nothing", 3, pages(local(Constants.ALBUM_ORDER_BY_NAME, query = " - ")).first.size)
    }

    @Test
    fun aRandomOrderHoldsAcrossPages() {
        albums(*(1..20).map { AlbumRow(id = "a$it", name = "A$it") }.toTypedArray())

        val first = pages(local(Constants.ALBUM_ORDER_BY_RANDOM, seed = 1_234_567_891)).first
        val again = pages(local(Constants.ALBUM_ORDER_BY_RANDOM, seed = 1_234_567_891)).first
        val other = pages(local(Constants.ALBUM_ORDER_BY_RANDOM, seed = 987_654_321)).first

        assertEquals(first, again)
        assertEquals((1..20).map { "a$it" }.toSet(), first.toSet())
        assertEquals(20, first.size)
        assertTrue("another seed, another order", first != other)
        assertTrue("not the stored order", first != (1..20).map { "a$it" })
    }

    @Test
    fun theCatalogueShowsOnlyTheActiveLibrary() {
        albums(*(1..6).map { AlbumRow(id = "a$it", name = "A$it", sortName = "a$it", libraryId = if (it % 2 == 0) 2 else 1) }.toTypedArray())

        for (sort in listOf(Constants.ALBUM_ORDER_BY_NAME, Constants.ALBUM_ORDER_BY_ARTIST, Constants.ALBUM_ORDER_BY_YEAR, Constants.ALBUM_ORDER_BY_RANDOM, Constants.ALBUM_ORDER_BY_RECENTLY_ADDED)) {
            assertEquals(sort, setOf("a2", "a4", "a6"), pages(local(sort, lib = 2)).first.toSet())
        }
        assertEquals(listOf("a2"), pages(local(Constants.ALBUM_ORDER_BY_NAME, query = "a2", lib = 2)).first)
    }

    @Test
    fun theCatalogueSendsNoRequestForNameArtistYearRandomOrNewest() {
        albums(AlbumRow(id = "a1", name = "A"))

        for (sort in listOf(Constants.ALBUM_ORDER_BY_NAME, Constants.ALBUM_ORDER_BY_ARTIST, Constants.ALBUM_ORDER_BY_YEAR, Constants.ALBUM_ORDER_BY_RANDOM, Constants.ALBUM_ORDER_BY_RECENTLY_ADDED)) {
            pages(local(sort))
        }

        assertTrue(server.methods().isEmpty())
        assertNull("the ranked sorts aren't local", AlbumPagingSources.local(library.db.browseDao(), Constants.ALBUM_ORDER_BY_MOST_PLAYED, null, 1, null))
    }

    // ---- The server-ranked sorts ---------------------------------------------------------------

    private fun ranked(vararg ids: String) = AlbumList2().apply { albums = ids.map { id -> AlbumID3().apply { this.id = id; name = "N$id" } } }

    @Test
    fun mostPlayedIsTheServersRankingOfSyncedAlbums() = runBlocking {
        albums(AlbumRow(id = "a1", name = "One"), AlbumRow(id = "a2", name = "Two"))
        val source = RankedAlbumPagingSource("frequent", null)

        val load = async(start = CoroutineStart.UNDISPATCHED) { source.load(PagingSource.LoadParams.Refresh(null, 60, false)) }
        val call = server.only("getAlbumList2")
        assertEquals("frequent", call.arg<String>(0))
        call.reply { it.albumList2 = ranked("a9", "a2", "a1") }
        val page = load.await() as PagingSource.LoadResult.Page

        assertEquals(listOf("a2", "a1"), page.data.map { it.id })
        assertNull(page.prevKey)
        assertNull("a short answer ends the list", page.nextKey)
    }

    @Test
    fun aRankedPageWithoutSyncedAlbumsFetchesOn() = runBlocking {
        albums(AlbumRow(id = "a7", name = "Seven"))
        val source = RankedAlbumPagingSource("recent", null)

        val load = async(start = CoroutineStart.UNDISPATCHED) { source.load(PagingSource.LoadParams.Refresh(null, 3, false)) }
        server.only("getAlbumList2").reply { it.albumList2 = ranked("x1", "x2", "x3") }
        // Bounded: a source that stops after the first page must fail here, not hang the run
        withTimeout(5_000) { while (server.count("getAlbumList2") < 2) delay(5) }
        val second = server.calls("getAlbumList2")[1]
        assertEquals(3, second.arg<Int>(2)) // the next offset
        second.reply { it.albumList2 = ranked("x4", "a7", "x6") }
        val page = load.await() as PagingSource.LoadResult.Page

        assertEquals(listOf("a7"), page.data.map { it.id })
        assertEquals(6, page.nextKey)
    }

    @Test
    fun theRankedSourceCanPageBackwards() = runBlocking {
        albums(AlbumRow(id = "a1", name = "One"))
        val source = RankedAlbumPagingSource("frequent", null)

        val load = async(start = CoroutineStart.UNDISPATCHED) { source.load(PagingSource.LoadParams.Prepend(120, 60, false)) }
        server.only("getAlbumList2").reply { it.albumList2 = ranked(*(1..60).map { if (it == 5) "a1" else "x$it" }.toTypedArray()) }
        val page = load.await() as PagingSource.LoadResult.Page

        assertEquals(60, page.prevKey)
        assertEquals(180, page.nextKey)
    }

    @Test
    fun aRankedSearchFiltersByName() = runBlocking {
        albums(AlbumRow(id = "a1", name = "Kind of Blue"), AlbumRow(id = "a2", name = "Giant Steps"))
        val source = RankedAlbumPagingSource("frequent", "BLUE")

        val load = async(start = CoroutineStart.UNDISPATCHED) { source.load(PagingSource.LoadParams.Refresh(null, 60, false)) }
        server.only("getAlbumList2").reply { it.albumList2 = AlbumList2().apply { albums = listOf(AlbumID3().apply { id = "a1"; name = "Kind of Blue" }, AlbumID3().apply { id = "a2"; name = "Giant Steps" }) } }

        assertEquals(listOf("a1"), (load.await() as PagingSource.LoadResult.Page).data.map { it.id })
    }

    @Test
    fun aFailedRankedPageIsAnError() = runBlocking {
        val source = RankedAlbumPagingSource("frequent", null)

        val load = async(start = CoroutineStart.UNDISPATCHED) { source.load(PagingSource.LoadParams.Refresh(null, 60, false)) }
        server.only("getAlbumList2").fail()

        assertTrue(load.await() is PagingSource.LoadResult.Error)
    }

    @Test
    fun theLibraryTableIsKeptOutOfIt() {
        // A smoke check that installing libraries doesn't change what the sources read
        library.db.syncDao().replaceLibraries(listOf(LibraryRow(1, "Music")))
        LocalLibrary.get().reloadLibraries()
        albums(AlbumRow(id = "a1", name = "A", libraryId = 1))

        assertEquals(listOf("a1"), pages(local(Constants.ALBUM_ORDER_BY_NAME)).first)
    }
}

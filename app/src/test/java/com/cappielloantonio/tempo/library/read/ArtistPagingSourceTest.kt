package com.cappielloantonio.tempo.library.read

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumArtistRow
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The artist catalogue's pages: by name or a stable random order, searched, in the active library. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistPagingSourceTest {
    private lateinit var server: FakeSubsonic
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        server.close()
    }

    private fun artists(vararg rows: ArtistRow) = library.db.syncDao().upsertArtists(rows.toList())

    private fun all(source: PagingSource<Int, ArtistRow>, size: Int = 3): List<String> = runBlocking {
        val ids = mutableListOf<String>()
        var key: Int? = null
        var first = true
        while (first || key != null) {
            val params = if (first) PagingSource.LoadParams.Refresh(key, size, false) else PagingSource.LoadParams.Append(key!!, size, false)
            val page = source.load(params) as PagingSource.LoadResult.Page
            ids += page.data.map { it.id }
            key = page.nextKey
            first = false
        }
        ids
    }

    private fun local(sort: String, query: String? = null, seed: Long = 1_234_567_891, lib: Int? = null) =
        ArtistPagingSources.local(library.db.browseDao(), sort, query, seed, lib)

    @Test
    fun artistsPageInSortNameOrder() {
        artists(*listOf("e", "b", "d", "a", "c").map { ArtistRow(id = "r$it", name = it.uppercase(), sortName = it) }.toTypedArray(), ArtistRow(id = "r0", name = "A", sortName = "a"))

        assertEquals(listOf("r0", "ra", "rb", "rc", "rd", "re"), all(local(Constants.ARTIST_ORDER_BY_NAME)))
    }

    @Test
    fun theSearchBoxMatchesArtistNamesWithoutAccents() {
        artists(ArtistRow(id = "r1", name = "Beyoncé", sortName = "beyoncé"), ArtistRow(id = "r2", name = "Björk", sortName = "björk"))

        assertEquals(listOf("r1"), all(local(Constants.ARTIST_ORDER_BY_NAME, query = "beyonce")))
        assertEquals(listOf("r2"), all(local(Constants.ARTIST_ORDER_BY_RANDOM, query = "BJOR")))
    }

    @Test
    fun aRandomArtistOrderHoldsAcrossPages() {
        artists(*(1..20).map { ArtistRow(id = "r$it", name = "R$it") }.toTypedArray())

        val first = all(local(Constants.ARTIST_ORDER_BY_RANDOM))

        assertEquals(first, all(local(Constants.ARTIST_ORDER_BY_RANDOM)))
        assertEquals(20, first.toSet().size)
        assertTrue(first != (1..20).map { "r$it" })
    }

    @Test
    fun artistsOfOtherLibrariesAreLeftOut() {
        artists(ArtistRow(id = "r1", name = "One", sortName = "one"), ArtistRow(id = "r2", name = "Two", sortName = "two"), ArtistRow(id = "r3", name = "Guest", sortName = "guest"))
        library.db.syncDao().upsertAlbums(listOf(AlbumRow(id = "a1", name = "A", albumArtistId = "r1", libraryId = 1), AlbumRow(id = "a2", name = "B", albumArtistId = "r2", libraryId = 2)))
        // r3 is credited on library 2's album only through the join
        library.db.syncDao().insertIgnoreAlbumArtists(listOf(AlbumArtistRow("a1", "r1"), AlbumArtistRow("a2", "r2"), AlbumArtistRow("a2", "r3")))

        assertEquals(listOf("r3", "r2"), all(local(Constants.ARTIST_ORDER_BY_NAME, lib = 2)))
        assertEquals(setOf("r3", "r2"), all(local(Constants.ARTIST_ORDER_BY_RANDOM, lib = 2)).toSet())
        assertEquals(listOf("r1"), all(local(Constants.ARTIST_ORDER_BY_NAME, query = "one", lib = 1)))
        assertEquals(listOf("r3", "r1", "r2"), all(local(Constants.ARTIST_ORDER_BY_NAME)))
    }

    @Test
    fun theArtistCatalogueSendsNoRequest() {
        artists(ArtistRow(id = "r1", name = "One"))

        all(local(Constants.ARTIST_ORDER_BY_NAME))
        all(local(Constants.ARTIST_ORDER_BY_RANDOM, query = "one"))

        assertTrue(server.methods().isEmpty())
    }
}

package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.read.RankedAlbumPagingSource
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The album catalogue's state: its sort and search choose the pages' source (plan Task 3.8). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AlbumCatalogueViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private var library: InMemoryLibrary? = null
    private lateinit var viewModel: AlbumCatalogueViewModel

    @Before
    fun setUp() {
        server = FakeSubsonic()
        FakePreferences.installOn(server.app)
    }

    @After
    fun tearDown() {
        library?.close()
        server.close()
    }

    // What survives the process, as the activity's saved state hands it back
    private val saved = androidx.lifecycle.SavedStateHandle()

    private fun open(ready: Set<Stage> = Stage.values().toSet()) {
        library = InMemoryLibrary(ready)
        viewModel = AlbumCatalogueViewModel(ApplicationProvider.getApplicationContext<Application>(), saved)
    }

    private fun firstPage(source: PagingSource<Int, *>): List<Any?> = runBlocking {
        (source.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page).data
    }

    @Test
    fun theSortSeedAndLabelOutliveTheProcess() {
        open()
        viewModel.setSort(Constants.ALBUM_ORDER_BY_RANDOM)
        viewModel.setSortLabel("Random")
        val seed = viewModel.seedForTesting()

        val after = AlbumCatalogueViewModel(ApplicationProvider.getApplicationContext<Application>(), saved)

        assertEquals(Constants.ALBUM_ORDER_BY_RANDOM, after.sort)
        assertEquals(seed, after.seedForTesting())
        assertEquals("Random", after.sortLabel.toString())
    }

    @Test
    fun theCatalogueStartsByNameFromTheLocalCopy() {
        open()

        assertEquals(Constants.ALBUM_ORDER_BY_NAME, viewModel.sort)
        assertFalse(viewModel.newSourceForTesting() is RankedAlbumPagingSource)
        assertTrue(server.methods().isEmpty())
    }

    @Test
    fun recentlyAndMostPlayedAreTheServersRanking() {
        open()

        viewModel.setSort(Constants.ALBUM_ORDER_BY_MOST_PLAYED)
        assertEquals("frequent", (viewModel.newSourceForTesting() as RankedAlbumPagingSource).type)
        viewModel.setSort(Constants.ALBUM_ORDER_BY_RECENTLY_PLAYED)
        assertEquals("recent", (viewModel.newSourceForTesting() as RankedAlbumPagingSource).type)
    }

    @Test
    fun choosingRandomAgainReshuffles() {
        open()

        viewModel.setSort(Constants.ALBUM_ORDER_BY_RANDOM)
        val first = viewModel.seedForTesting()
        viewModel.setSort(Constants.ALBUM_ORDER_BY_RANDOM)

        assertNotEquals(first, viewModel.seedForTesting())
        assertTrue(viewModel.seedForTesting() in 1L..2_147_483_646L)
    }

    @Test
    fun eachSortMakesNewPages() {
        open()
        val emitted = mutableListOf<PagingData<AlbumID3>>()
        viewModel.albums.observeForever { emitted += it }

        viewModel.setSort(Constants.ALBUM_ORDER_BY_YEAR)

        assertEquals(2, emitted.size)
    }

    @Test
    fun beforeTheAlbumsAreSyncedTheCatalogueIsEmpty() {
        open(ready = setOf(Stage.GENRES))
        library!!.db.syncDao().upsertAlbums(listOf(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a1", name = "A")))

        assertTrue(firstPage(viewModel.newSourceForTesting()).isEmpty())
        assertTrue(server.methods().isEmpty())
    }
}

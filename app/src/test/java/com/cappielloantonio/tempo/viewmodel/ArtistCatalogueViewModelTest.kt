package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.Stage
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.util.Constants
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/** The artist catalogue's state: sort and search choose its local pages (plan Task 3.9). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class ArtistCatalogueViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private var library: InMemoryLibrary? = null
    private lateinit var viewModel: ArtistCatalogueViewModel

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
        library!!.db.syncDao().upsertArtists(listOf(ArtistRow(id = "r1", name = "B", sortName = "b"), ArtistRow(id = "r2", name = "A", sortName = "a")))
        viewModel = ArtistCatalogueViewModel(ApplicationProvider.getApplicationContext<Application>(), saved)
    }

    @Suppress("UNCHECKED_CAST")
    private fun firstPageIds(): List<String> = runBlocking {
        val page = viewModel.newSourceForTesting().load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page<Int, Any>
        page.data.map { (it as ArtistRow).id }
    }

    @Test
    fun theSortSeedAndLabelOutliveTheProcess() {
        open()
        viewModel.setSort(Constants.ARTIST_ORDER_BY_RANDOM)
        viewModel.setSortLabel("Random")
        val seed = viewModel.seedForTesting()

        val after = ArtistCatalogueViewModel(ApplicationProvider.getApplicationContext<Application>(), saved)

        assertEquals(Constants.ARTIST_ORDER_BY_RANDOM, after.sort)
        assertEquals(seed, after.seedForTesting())
        assertEquals("Random", after.sortLabel.toString())
    }

    @Test
    fun theCatalogueStartsByNameFromTheLocalCopy() {
        open()

        assertEquals(Constants.ARTIST_ORDER_BY_NAME, viewModel.sort)
        assertEquals(listOf("r2", "r1"), firstPageIds())
        assertTrue("getArtists is no longer sent", server.methods().isEmpty())
    }

    @Test
    fun choosingRandomAgainReshuffles() {
        open()

        viewModel.setSort(Constants.ARTIST_ORDER_BY_RANDOM)
        val first = viewModel.seedForTesting()
        viewModel.setSort(Constants.ARTIST_ORDER_BY_RANDOM)

        assertNotEquals(first, viewModel.seedForTesting())
    }

    @Test
    fun eachSortMakesNewPages() {
        open()
        val emitted = mutableListOf<PagingData<ArtistID3>>()
        viewModel.artists.observeForever { emitted += it }

        viewModel.setSort(Constants.ARTIST_ORDER_BY_RANDOM)

        assertEquals(2, emitted.size)
    }

    @Test
    fun beforeTheArtistsAreSyncedTheCatalogueIsEmpty() {
        open(ready = setOf(Stage.GENRES))

        assertTrue(firstPageIds().isEmpty())
    }
}

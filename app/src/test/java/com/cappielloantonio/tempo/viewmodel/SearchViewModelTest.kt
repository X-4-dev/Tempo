package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.testing.FreshProcess
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.SearchState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.annotation.SQLiteMode

/** The search page's state, read from the local copy, and the searches newer ones replace. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var library: InMemoryLibrary
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        FreshProcess.reset()
        server = FakeSubsonic()
        com.cappielloantonio.tempo.testing.FakePreferences.installOn(server.app)
        database = FakeDatabase()
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "abba", name = "ABBA", sortName = "abba"))
            artist(ArtistRow(id = "queen", name = "Queen", sortName = "queen"))
            album(AlbumRow(id = "al", name = "Queen II", sortName = "queen ii", albumArtistId = "queen"))
        }
        // Searches wait until the test runs them
        library.holdReads()
        viewModel = SearchViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        library.close()
        database.close()
        server.close()
        FreshProcess.reset()
    }

    private fun runSearches() {
        while (library.heldReads > 0) library.runHeldRead()
    }

    @Test
    fun aSearchShowsThatItIsSearchingThenItsResults() {
        assertEquals(SearchState.IDLE, viewModel.searchState.value)

        viewModel.search("queen")
        assertEquals(SearchState.SEARCHING, viewModel.searchState.value)
        runSearches()

        assertEquals(SearchState.RESULTS, viewModel.searchState.value)
        assertEquals("Queen", viewModel.searchResult.value?.artists?.single()?.name)
        assertEquals(0, server.count("search3"))
    }

    @Test
    fun aSearchThatFindsNothingSaysSo() {
        viewModel.search("zzzq")
        runSearches()

        assertEquals(SearchState.NO_RESULTS, viewModel.searchState.value)
    }

    @Test
    fun aSearchThatCannotBeReadSaysSo() {
        library.db.openHelper.writableDatabase.execSQL("DROP TABLE artist_fts")

        viewModel.search("queen")
        runSearches()

        assertEquals(SearchState.FAILED, viewModel.searchState.value)
    }

    @Test
    fun aNewerSearchReplacesOneStillWaiting() {
        val states = mutableListOf<SearchState>()
        viewModel.searchState.observeForever { states += it }

        viewModel.search("abba")
        viewModel.search("queen")
        runSearches()

        assertEquals("Queen", viewModel.searchResult.value?.artists?.single()?.name)
        assertEquals("ABBA's search never answered", listOf(SearchState.IDLE, SearchState.SEARCHING, SearchState.SEARCHING, SearchState.RESULTS), states)
    }

    // The search box asks for suggestions as the text changes; they never replace the page's search
    @Test
    fun suggestionsNeverReplaceASearch() {
        var shown: List<String>? = null

        viewModel.search("queen")
        viewModel.suggest("abb") { shown = it }
        runSearches()

        assertEquals(SearchState.RESULTS, viewModel.searchState.value)
        assertEquals(listOf("ABBA"), shown)
    }

    @Test
    fun newerTextCancelsTheSuggestionsForTheOlder() {
        val shown = mutableListOf<List<String>>()
        viewModel.suggest("abb") { shown += it }
        viewModel.suggest("que") { shown += it }

        runSearches()

        assertEquals(listOf(listOf("Queen", "Queen II")), shown)
    }

    @Test
    fun leavingTheSearchCancelsItsSuggestions() {
        var shown: List<String>? = null
        viewModel.suggest("que") { shown = it }

        viewModel.cancelSuggestions()
        runSearches()

        assertNull(shown)
    }

    @Test
    fun onlyQueriesOfThreeCharactersOrMoreAreSent() {
        assertFalse(SearchViewModel.isQueryLongEnough("lo"))
        assertFalse(SearchViewModel.isQueryLongEnough("  lo  "))
        assertFalse(SearchViewModel.isQueryLongEnough(null))
        assertTrue(SearchViewModel.isQueryLongEnough("lov"))
    }
}

package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.SearchResult3
import com.cappielloantonio.tempo.testing.FakeDatabase
import com.cappielloantonio.tempo.testing.FakeSubsonic
import com.cappielloantonio.tempo.viewmodel.SearchViewModel.SearchState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock

/** The search page's state, and the requests a newer search or newer text cancels. */
class SearchViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var database: FakeDatabase
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        server = FakeSubsonic()
        database = FakeDatabase()
        viewModel = SearchViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        database.close()
        server.close()
    }

    private fun found(name: String) = SearchResult3().apply { artists = listOf(ArtistID3().apply { this.name = name }) }

    @Test
    fun aSearchShowsThatItIsSearchingThenItsResults() {
        assertEquals(SearchState.IDLE, viewModel.searchState.value)

        viewModel.search("queen")
        assertEquals(SearchState.SEARCHING, viewModel.searchState.value)
        server.only("search3").reply { it.searchResult3 = found("Queen") }

        assertEquals(SearchState.RESULTS, viewModel.searchState.value)
        assertEquals("Queen", viewModel.searchResult.value?.artists?.single()?.name)
    }

    @Test
    fun aSearchThatFindsNothingSaysSo() {
        viewModel.search("zzzq")

        server.only("search3").reply { it.searchResult3 = SearchResult3() }

        assertEquals(SearchState.NO_RESULTS, viewModel.searchState.value)
    }

    @Test
    fun aSearchWithoutAnAnswerSaysSo() {
        viewModel.search("queen")

        server.only("search3").fail()

        assertEquals(SearchState.FAILED, viewModel.searchState.value)
    }

    @Test
    fun aNewerSearchReplacesOneStillWaiting() {
        viewModel.search("abba")
        viewModel.search("queen")
        val (older, newer) = server.calls("search3")
        assertTrue(older.isCanceled)

        // The older one answering late changes nothing
        older.reply { it.searchResult3 = found("ABBA") }
        assertEquals(SearchState.SEARCHING, viewModel.searchState.value)
        newer.reply { it.searchResult3 = found("Queen") }

        assertEquals("Queen", viewModel.searchResult.value?.artists?.single()?.name)
    }

    @Test
    fun newerTextCancelsTheSuggestionsForTheOlder() {
        var shown: List<String>? = null
        viewModel.suggest("que") { shown = it }
        viewModel.suggest("quee") { shown = it }
        val (older, newer) = server.calls("search3")
        assertTrue(older.isCanceled)
        assertFalse(newer.isCanceled)

        older.reply { it.searchResult3 = found("Old") }
        assertNull(shown)
        newer.reply { it.searchResult3 = found("Queen") }

        assertEquals(listOf("Queen"), shown)
    }

    @Test
    fun leavingTheSearchCancelsItsSuggestions() {
        viewModel.suggest("que") { }

        viewModel.cancelSuggestions()

        assertTrue(server.only("search3").isCanceled)
    }

    @Test
    fun onlyQueriesOfThreeCharactersOrMoreAreSent() {
        assertFalse(SearchViewModel.isQueryLongEnough("lo"))
        assertFalse(SearchViewModel.isQueryLongEnough("  lo  "))
        assertFalse(SearchViewModel.isQueryLongEnough(null))
        assertTrue(SearchViewModel.isQueryLongEnough("lov"))
    }
}

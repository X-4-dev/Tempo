package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.model.RecentSearch
import com.cappielloantonio.tempo.repository.SearchingRepository
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.argThat
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class HomeRearrangementAndSearchViewModelTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences
    private lateinit var searches: MockedConstruction<SearchingRepository>

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
        searches = mockConstruction(SearchingRepository::class.java) { repository, _ ->
            `when`(repository.recentSearchSuggestion).thenReturn(listOf("queen", "abba"))
        }
    }

    // HomeSector's title is non-null, so the sector names must be real strings
    private fun application() = mock(Application::class.java).also { `when`(it.getString(anyInt())).thenReturn("title") }

    @After
    fun tearDown() {
        searches.close()
        app.close()
    }

    @Test
    fun withNothingSavedHomeHasEverySectionInTheStandardOrder() {
        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(15, sectors.size)
        assertEquals(Constants.HOME_SECTOR_DISCOVERY, sectors.first().id)
        assertEquals(Constants.HOME_SECTOR_SHARED, sectors.last().id)
        assertEquals((1..15).toList(), sectors.map { it.order })
    }

    @Test
    fun aSavedArrangementIsReadBack() {
        Preferences.setHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_SHARED, "Shares", false, 1)))

        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(listOf(Constants.HOME_SECTOR_SHARED), sectors.map { it.id })
        assertEquals(false, sectors[0].isVisible)
    }

    @Test
    fun aResetGoesBackToTheStandardArrangement() {
        val viewModel = HomeRearrangementViewModel(application())
        viewModel.saveHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_SHARED, "Shares", true, 1)))

        viewModel.resetHomeSectorList()
        viewModel.closeDialog()

        assertEquals(15, viewModel.homeSectorList.size)
    }

    @Test
    fun aReorderIsKeptUntilTheDialogCloses() {
        val viewModel = HomeRearrangementViewModel(application())
        val reordered = listOf(HomeSector(Constants.HOME_SECTOR_BEST_OF, "Best of", true, 1))

        viewModel.orderSectorLiveListAfterSwap(reordered)
        assertSame(reordered, viewModel.homeSectorList)

        viewModel.closeDialog()
        assertEquals(15, viewModel.homeSectorList.size)
    }

    @Test
    fun aSearchIsRememberedUnlessEmpty() {
        val viewModel = SearchViewModel(mock(Application::class.java))

        viewModel.setQuery("")
        verify(searches.constructed()[0], never()).insert(any())

        viewModel.setQuery("queen")
        assertEquals("queen", viewModel.query)
        // Saved with the time it was made, which orders the recent searches
        verify(searches.constructed()[0]).insert(argThat<RecentSearch> { it.search == "queen" && it.timestamp > 0 })
    }

    @Test
    fun recentSearchesAreACopyToChange() {
        val viewModel = SearchViewModel(mock(Application::class.java))

        val recent = viewModel.recentSearchSuggestion
        recent.add("new")

        assertEquals(listOf("queen", "abba", "new"), recent)
        viewModel.deleteRecentSearch("abba")
        // Room deletes by the key, the search; the timestamp is whenever the delete was asked for
        verify(searches.constructed()[0]).delete(argThat<RecentSearch> { it.search == "abba" })
    }
}

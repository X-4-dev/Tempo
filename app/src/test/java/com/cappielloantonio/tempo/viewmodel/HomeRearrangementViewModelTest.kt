package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import com.cappielloantonio.tempo.App
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.testing.FakePreferences
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`

class HomeRearrangementViewModelTest {
    private lateinit var app: MockedStatic<App>
    private lateinit var store: FakePreferences

    @Before
    fun setUp() {
        app = mockStatic(App::class.java)
        store = FakePreferences.installOn(app)
    }

    // HomeSector's title is non-null, so the sector names must be real strings
    private fun application() = mock(Application::class.java).also { `when`(it.getString(anyInt())).thenReturn("title") }

    @After
    fun tearDown() {
        app.close()
    }

    @Test
    fun withNothingSavedHomeHasEverySectionInTheStandardOrder() {
        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(14, sectors.size)
        assertEquals(Constants.HOME_SECTOR_DISCOVERY, sectors.first().id)
        assertEquals(Constants.HOME_SECTOR_PINNED_PLAYLISTS, sectors.last().id)
        assertEquals((1..14).toList(), sectors.map { it.order })
    }

    @Test
    fun aSavedArrangementIsReadBack() {
        Preferences.setHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", false, 1)))

        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(Constants.HOME_SECTOR_PINNED_PLAYLISTS, sectors.first().id)
        assertEquals(false, sectors[0].isVisible)
    }

    @Test
    fun sectionsMissingFromASavedArrangementAreListedUntickedAtTheEnd() {
        // Home hides a section the saved order lacks; listed, it can be turned back on
        Preferences.setHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", true, 1)))

        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(14, sectors.size)
        assertEquals(Constants.HOME_SECTOR_DISCOVERY, sectors[1].id)
        assertEquals(listOf(true) + List(13) { false }, sectors.map { it.isVisible })
        assertEquals((1..14).toList(), sectors.map { it.order })
    }

    @Test
    fun aSavedArrangementShowsTodaysTitlesNotTheSavedOnes() {
        // Saved before "Starred tracks" became "Starred songs", or in another language
        Preferences.setHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_STARRED_TRACKS, "★ Starred tracks", true, 1)))

        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals("title", sectors.first().sectorTitle)
    }

    @Test
    fun sharesSavedBeforeTheyMovedToLibraryAreLeftOut() {
        Preferences.setHomeSectorList(listOf(
            HomeSector("HOME_SECTOR_SHARED", "Shares", true, 1),
            HomeSector(Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", true, 2),
        ))

        val sectors = HomeRearrangementViewModel(application()).homeSectorList

        assertEquals(Constants.HOME_SECTOR_PINNED_PLAYLISTS, sectors.first().id)
        assertEquals(false, "HOME_SECTOR_SHARED" in sectors.map { it.id })
    }

    @Test
    fun aResetGoesBackToTheStandardArrangement() {
        val viewModel = HomeRearrangementViewModel(application())
        viewModel.saveHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", true, 1)))

        viewModel.resetHomeSectorList()
        viewModel.closeDialog()

        assertEquals(14, viewModel.homeSectorList.size)
    }

    @Test
    fun aReorderIsKeptUntilTheDialogCloses() {
        val viewModel = HomeRearrangementViewModel(application())
        val reordered = listOf(HomeSector(Constants.HOME_SECTOR_BEST_OF, "Best of", true, 1))

        viewModel.orderSectorLiveListAfterSwap(reordered)
        assertSame(reordered, viewModel.homeSectorList)

        viewModel.closeDialog()
        assertEquals(14, viewModel.homeSectorList.size)
    }
}

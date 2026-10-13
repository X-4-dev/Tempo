package com.cappielloantonio.tempo.viewmodel

import android.app.Application
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.ArtistsID3
import com.cappielloantonio.tempo.subsonic.models.IndexID3
import com.cappielloantonio.tempo.testing.FakeSubsonic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito.mock

/** Library → Artists: every index's artists, from one getArtists request. */
class ArtistCatalogueViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var server: FakeSubsonic
    private lateinit var viewModel: ArtistCatalogueViewModel

    @Before
    fun setUp() {
        server = FakeSubsonic()
        viewModel = ArtistCatalogueViewModel(mock(Application::class.java))
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun index(vararg names: String) = IndexID3().apply { artists = names.map { name -> ArtistID3().apply { this.name = name } } }

    private fun names() = viewModel.artistList.value?.map { it.name }

    @Test
    fun theArtistsOfEveryIndexInOrder() {
        viewModel.loadArtists()

        server.only("getArtists").reply { it.artists = ArtistsID3().apply { indices = listOf(index("ABBA", "Air"), index("Bjork")) } }

        assertEquals(listOf("ABBA", "Air", "Bjork"), names())
    }

    @Test
    fun aLibraryWithoutAnIndexHasNoArtists() {
        val placeholder = viewModel.artistList.value
        viewModel.loadArtists()

        // An empty library: {"artists": {"ignoredArticles": "The"}}, which threw
        server.only("getArtists").reply { it.artists = ArtistsID3() }

        assertEquals(emptyList<String>(), names())
        assertNotSame(placeholder, viewModel.artistList.value)
    }

    @Test
    fun anIndexWithoutArtistsIsSkipped() {
        viewModel.loadArtists()

        server.only("getArtists").reply { it.artists = ArtistsID3().apply { indices = listOf(IndexID3(), index("Bjork")) } }

        assertEquals(listOf("Bjork"), names())
    }

    @Test
    fun aFailedRequestKeepsThePlaceholder() {
        val placeholder = viewModel.artistList.value
        viewModel.loadArtists()

        server.only("getArtists").fail()

        assertSame(placeholder, viewModel.artistList.value)
    }
}

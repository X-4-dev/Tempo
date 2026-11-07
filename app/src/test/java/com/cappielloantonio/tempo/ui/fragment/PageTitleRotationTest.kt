package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.google.android.material.appbar.MaterialToolbar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * A page's name stays in its bar across a rotation (archive/handoff/CODE_HEALTH_ROADMAP.md UI-B5a). Each
 * page makes its toolbar the activity's action bar; a title set on the toolbar alone gave way to the
 * activity's own ("Tempo") when the activity was re-created, as seen on the emulator 2026-10-31.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PageTitleRotationTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private fun title(): String =
        screen.page.requireView().findViewById<MaterialToolbar>(R.id.toolbar).title?.toString().orEmpty()

    private fun assertTitleSurvivesARotation(destination: Int, expected: String, args: Bundle? = null) {
        screen.open(destination, args)
        library.idle()
        screen.idle()
        assertEquals("before the rotation", expected, title())

        screen.recreate()
        library.idle()
        screen.idle()

        assertEquals(destination, screen.destination)
        assertEquals("after the rotation", expected, title())
    }

    private fun string(id: Int) = screen.activity.getString(id)

    @Test
    fun theAlbumCatalogue() = assertTitleSurvivesARotation(R.id.albumCatalogueFragment, string(R.string.album_catalogue_title_expanded))

    @Test
    fun theArtistCatalogue() = assertTitleSurvivesARotation(R.id.artistCatalogueFragment, string(R.string.artist_catalogue_title_expanded))

    @Test
    fun theGenreCatalogue() = assertTitleSurvivesARotation(R.id.genreCatalogueFragment, string(R.string.genre_catalogue_title_expanded))

    @Test
    fun thePlaylistCatalogue() = assertTitleSurvivesARotation(
        R.id.playlistCatalogueFragment, string(R.string.playlist_catalogue_title_expanded),
        Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) },
    )

    @Test
    fun anAlbumListPage() = assertTitleSurvivesARotation(
        R.id.albumListPageFragment, string(R.string.album_list_page_recently_added),
        Bundle().apply { putString(Constants.ALBUM_RECENTLY_ADDED, Constants.ALBUM_RECENTLY_ADDED) },
    )

    @Test
    fun anArtistListPage() = assertTitleSurvivesARotation(
        R.id.artistListPageFragment, string(R.string.artist_list_page_starred),
        Bundle().apply { putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED) },
    )
}

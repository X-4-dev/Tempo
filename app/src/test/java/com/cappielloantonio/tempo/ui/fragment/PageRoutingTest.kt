package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.interfaces.ClickCallback
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Where an album, artist, song, genre or playlist tapped on each page goes (code health UI-B5: pinned
 * before the copied routing became Navigates' defaults). Each page's list hands its taps to the page.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class PageRoutingTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun album() = Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "kob"; name = "Kind of Blue" }) }
    private fun artist() = Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis" }) }
    private fun song() = Bundle().apply { putParcelable(Constants.TRACK_OBJECT, Child("s1").apply { title = "So What" }) }
    private fun genre() = Bundle().apply {
        putParcelable(Constants.GENRE_OBJECT, Genre().apply { genre = "Jazz" })
        putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
    }
    private fun playlist() = Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p1").apply { name = "Mine" }) }

    private val pages = mapOf(
        "albums" to (R.id.albumCatalogueFragment to null),
        "artists" to (R.id.artistCatalogueFragment to null),
        "genres" to (R.id.genreCatalogueFragment to null),
        "playlists" to (R.id.playlistCatalogueFragment to Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) }),
        "album_list" to (R.id.albumListPageFragment to Bundle().apply { putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED) }),
        "artist_list" to (R.id.artistListPageFragment to Bundle().apply { putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED) }),
        "song_list" to (R.id.songListPageFragment to Bundle().apply { putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED) }),
        "album" to (R.id.albumPageFragment to album()),
        "artist" to (R.id.artistPageFragment to artist()),
        "artist_albums" to (R.id.artistAlbumsFragment to artist()),
        "library" to (R.id.libraryFragment to null),
    )

    /** Opens [page], calls [tap] on it, and says where that went (and comes back). */
    private fun tapOn(page: String, tap: ClickCallback.(Bundle) -> Unit, bundle: Bundle): Int {
        val (destination, args) = pages.getValue(page)
        screen.open(destination, args)
        screen.idle()
        (screen.page as ClickCallback).tap(bundle)
        screen.idle()
        val landed = screen.destination
        screen.activity.navController.popBackStack(R.id.homeFragment, false)
        screen.idle()
        return landed
    }

    private fun assertGoes(expected: Int, pages: List<String>, tap: ClickCallback.(Bundle) -> Unit, bundle: () -> Bundle) {
        for (page in pages) assertEquals(page, expected, tapOn(page, tap, bundle()))
    }

    @Test
    fun anAlbumOpensItsPageAndALongPressItsSheet() {
        val pages = listOf("albums", "album_list", "artist", "library")
        assertGoes(R.id.albumPageFragment, pages + "artist_albums", { onAlbumClick(it) }, ::album)
        assertGoes(R.id.albumBottomSheetDialog, pages, { onAlbumLongClick(it) }, ::album)
    }

    @Test
    fun anArtistOpensItsPageAndALongPressItsSheet() {
        val pages = listOf("artists", "artist_list", "artist", "library")
        assertGoes(R.id.artistPageFragment, pages, { onArtistClick(it) }, ::artist)
        assertGoes(R.id.artistBottomSheetDialog, pages, { onArtistLongClick(it) }, ::artist)
    }

    @Test
    fun aSongsLongPressOpensItsSheet() {
        assertGoes(R.id.songBottomSheetDialog, listOf("song_list", "album", "artist"), { onMediaLongClick(it) }, ::song)
    }

    @Test
    fun aGenreOpensItsSongs() {
        assertGoes(R.id.songListPageFragment, listOf("genres", "library"), { onGenreClick(it) }, ::genre)
    }

    @Test
    fun aPlaylistOpensItsPage() {
        assertGoes(R.id.playlistPageFragment, listOf("playlists", "library"), { onPlaylistClick(it) }, ::playlist)
    }
}

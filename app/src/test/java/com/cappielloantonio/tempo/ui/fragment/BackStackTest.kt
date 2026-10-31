package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.google.android.material.appbar.MaterialToolbar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Pages of the same kind stacked on each other, and pages re-created by a rotation: each must show
 * its own item when it is back on screen. The page view models are activity-scoped today, one
 * instance shared by every page of a kind, held apart by hand-written guards
 * (handoff/CODE_HEALTH_ROADMAP.md VM-4); these pin what the user sees before Phase 8 re-scopes them.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BackStackTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn().launch()
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "ar-1", name = "Miles Davis", sortName = "miles davis"))
            artist(ArtistRow(id = "ar-2", name = "Nina Simone", sortName = "nina simone"))
            genre("g-jazz", "Jazz")
            genre("g-soul", "Soul")
            album(AlbumRow(id = "al-a", name = "Kind of Blue", albumArtist = "Miles Davis", albumArtistId = "ar-1", maxYear = 1959, songCount = 2), genres = listOf("g-jazz"))
            album(AlbumRow(id = "al-b", name = "Pastel Blues", albumArtist = "Nina Simone", albumArtistId = "ar-2", maxYear = 1965, songCount = 3), genres = listOf("g-soul"))
            (1..2).forEach { song(SongRow(id = "a$it", albumId = "al-a", title = "Blue $it", artist = "Miles Davis", track = it, disc = 1), genres = listOf("g-jazz")) }
            (1..3).forEach { song(SongRow(id = "b$it", albumId = "al-b", title = "Pastel $it", artist = "Nina Simone", track = it, disc = 1), genres = listOf("g-soul")) }
        }
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    private fun settle() {
        repeat(3) {
            library.idle()
            screen.idle()
        }
    }

    private fun back() {
        screen.activity.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun text(id: Int) = screen.activity.findViewById<TextView>(id).text.toString()

    private fun list(id: Int): RecyclerView = screen.activity.findViewById(id)

    private fun toolbarTitle() = screen.page.requireView().findViewById<MaterialToolbar>(R.id.toolbar)?.title?.toString()
        ?: "no toolbar on the page; the activity's says " + screen.activity.findViewById<MaterialToolbar>(R.id.toolbar).title

    private fun openAlbum(id: String, name: String, artist: String, artistId: String) {
        val album = AlbumID3().apply { this.id = id; this.name = name; this.artist = artist; this.artistId = artistId }
        screen.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, album) })
        settle()
    }

    private fun openGenre(name: String) {
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, Genre().apply { genre = name })
        })
        settle()
    }

    private fun openDecade(decade: Int) {
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_YEAR, Constants.MEDIA_BY_YEAR)
            putInt("year_object", decade)
        })
        settle()
    }

    // ---- Album on album ------------------------------------------------------------------------

    @Test
    fun anAlbumOpenedFromAnotherAndBackShowsTheFirstAgain() {
        openAlbum("al-a", "Kind of Blue", "Miles Davis", "ar-1")
        assertEquals("Kind of Blue", text(R.id.album_name_label))

        openAlbum("al-b", "Pastel Blues", "Nina Simone", "ar-2")
        assertEquals("Pastel Blues", text(R.id.album_name_label))
        assertEquals(3, list(R.id.song_recycler_view).adapter!!.itemCount)

        back()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals("Kind of Blue", text(R.id.album_name_label))
        assertEquals("Miles Davis", text(R.id.album_artist_label))
        assertEquals(2, list(R.id.song_recycler_view).adapter!!.itemCount)
    }

    @Test
    fun anAlbumPageKeepsItsAlbumAcrossARotation() {
        openAlbum("al-b", "Pastel Blues", "Nina Simone", "ar-2")

        screen.recreate()
        settle()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertEquals("Pastel Blues", text(R.id.album_name_label))
        assertEquals(3, list(R.id.song_recycler_view).adapter!!.itemCount)
    }

    // ---- Song list on song list ----------------------------------------------------------------

    @Test
    fun aGenreOpenedThenADecadeAndBackShowsTheGenreAgain() {
        openGenre("Jazz")
        assertEquals("Jazz", toolbarTitle())
        assertEquals(2, list(R.id.song_list_recycler_view).adapter!!.itemCount)

        openDecade(1960)
        // One song per album of the decade (Flashback's rows), Pastel Blues the only one
        assertTrue(toolbarTitle(), toolbarTitle().contains("1960"))
        assertEquals(1, list(R.id.song_list_recycler_view).adapter!!.itemCount)

        back()

        assertEquals(R.id.songListPageFragment, screen.destination)
        assertEquals("Jazz", toolbarTitle())
        assertEquals(2, list(R.id.song_list_recycler_view).adapter!!.itemCount)
    }

    @Test
    fun aGenrePageKeepsItsSongsButLosesItsTitleAcrossARotationToday() {
        openGenre("Soul")
        assertEquals("Soul", toolbarTitle())

        screen.recreate()
        settle()

        assertEquals(R.id.songListPageFragment, screen.destination)
        assertEquals(3, list(R.id.song_list_recycler_view).adapter!!.itemCount)
        // Found 2026-10-31: the page sets its title right after setSupportActionBar, and on a
        // re-creation the activity's own title ("Tempo") wins. To confirm on a device, then fix
        // with PageChrome (UI-B5); this assertion becomes "Soul".
        assertEquals("Tempo", toolbarTitle())
    }
}

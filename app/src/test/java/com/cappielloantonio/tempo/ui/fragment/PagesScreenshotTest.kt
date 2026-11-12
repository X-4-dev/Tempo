package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Genre
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.subsonic.models.PlaylistWithSongs
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/**
 * The pages no other screenshot test draws, as images (Roborazzi): Library, the Albums catalogue, an
 * album, an artist, a playlist, a genre's songs, Settings, the login page and the open player; some
 * dark and in Greek. With Home, Search, Downloads, the bars and the sheets, every page: what a
 * Material Components upgrade (code health BLD-2b) is checked against. Images in src/test/screenshots/pages.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PagesScreenshotTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null
    private var library: InMemoryLibrary? = null

    @After
    fun tearDown() {
        try {
            library?.close()
        } finally {
            screen?.close()
        }
    }

    private fun song(n: Int) = SongRow(id = "s$n", albumId = "kob", title = listOf("So What", "Freddie Freeloader", "Blue in Green", "All Blues", "Flamenco Sketches")[n - 1],
        sortTitle = "song $n", artist = "Miles Davis", artistId = "miles", album = "Kind of Blue", track = n, disc = 1, duration = 300 + n * 60)

    /**
     * Signed in (or not) in [qualifiers], over a small synced library. Library's samples and a genre's
     * songs come in a random order (SQL), so [onlyOne] keeps one album, one artist and one song of the
     * genre, for an image that stays the same.
     */
    private fun start(qualifiers: String? = null, signedIn: Boolean = true, onlyOne: Boolean = false): MainScreen {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().also { screen = it }
        if (signedIn) screen.signedIn()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                genre("g-jazz", "Jazz")
                artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis", albumCount = 2))
                if (!onlyOne) artist(ArtistRow(id = "coltrane", name = "John Coltrane", sortName = "john coltrane", albumCount = 1))
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtist = "Miles Davis", albumArtistId = "miles",
                    maxYear = 1959, songCount = 5, duration = 2_700, genre = "Jazz", createdAt = 3L), genres = listOf("g-jazz"))
                if (!onlyOne) {
                    album(AlbumRow(id = "sk", name = "Sketches of Spain", sortName = "sketches of spain", albumArtist = "Miles Davis", albumArtistId = "miles",
                        maxYear = 1960, songCount = 0, duration = 0, createdAt = 2L))
                    album(AlbumRow(id = "als", name = "A Love Supreme", sortName = "a love supreme", albumArtist = "John Coltrane", albumArtistId = "coltrane",
                        maxYear = 1965, songCount = 0, duration = 0, createdAt = 1L))
                }
                (1..5).forEach { song(song(it), genres = if (it == 1) listOf("g-jazz") else emptyList()) }
            }
        }
        screen.launch()
        return screen
    }

    private fun settle() {
        repeat(3) {
            library!!.idle()
            screen!!.settleDatabase()
        }
    }

    private fun open(destination: Int, args: Bundle? = null) {
        screen!!.open(destination, args)
        settle()
    }

    // The view as drawn on the window's background, at the screen's size
    private fun shoot(view: View, name: String) {
        layOut(view)
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        image.eraseColor(com.google.android.material.color.MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurface))
        view.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/pages/$name.png")
    }

    private fun shootPage(name: String) = shoot(screen!!.page.requireView(), name)

    private fun layOut(view: View) {
        val decor = screen!!.activity.window.decorView
        view.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun album() = Bundle().apply {
        putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "kob"; name = "Kind of Blue"; artist = "Miles Davis"; artistId = "miles"; year = 1959 })
    }

    @Test
    fun library() {
        start(onlyOne = true)
        open(R.id.libraryFragment)
        shootPage("library")
    }

    /** The library line shown: the title row stays where it is, and the line stays on the panel. */
    @Test
    fun libraryWithALibraryChosen() {
        val screen = start(onlyOne = true)
        open(R.id.libraryFragment)
        screen.activity.findViewById<android.widget.TextView>(R.id.toolbar_music_library_text_view).apply {
            text = "Jazz and more"
            visibility = android.view.View.VISIBLE
        }
        shootPage("library_chosen")
    }

    @Test
    fun libraryDark() {
        start("+night", onlyOne = true)
        open(R.id.libraryFragment)
        shootPage("library_dark")
    }

    @Test
    fun albums() {
        start()
        open(R.id.albumCatalogueFragment)
        shootPage("albums")
    }

    @Test
    fun albumPage() {
        start()
        open(R.id.albumPageFragment, album())
        shootPage("album")
    }

    @Test
    fun albumPageDark() {
        start("+night")
        open(R.id.albumPageFragment, album())
        shootPage("album_dark")
    }

    @Test
    fun artistPage() {
        start()
        open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis"; albumCount = 2 }) })
        // No photo loads here, and whether Glide's request for one has failed yet (its error icon) or
        // not (nothing) depended on the shots run before it (plan 6): drawn without the request
        val backdrop = screen!!.activity.findViewById<android.widget.ImageView>(R.id.artist_backdrop_image_view)
        com.bumptech.glide.Glide.with(screen!!.activity).clear(backdrop)
        settle()
        shootPage("artist")
    }

    /**
     * John Coltrane's page scrolled to its end: Albums, "More like this" (Deezer/Last.fm) and AudioMuse's
     * "Sounds like" under it (spec 2026-11-09 T7, board 1). Miles Davis is in both lists (O5). Not
     * Miles Davis's page: Glide's process-wide state from opening it would change [artistPage]'s header.
     */
    private fun artistPageSoundsLike(qualifiers: String?, shot: String) {
        start(qualifiers)
        library!!.seed {
            listOf("rollins" to "Sonny Rollins", "evans" to "Bill Evans", "adderley" to "Cannonball Adderley").forEach { (id, n) ->
                artist(ArtistRow(id = id, name = n, sortName = n.lowercase()))
            }
            artistData("coltrane", similar = listOf("miles", "rollins"))
            artistSoundsLike("coltrane", listOf("evans", "miles", "adderley"))
        }
        open(R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "coltrane"; name = "John Coltrane"; albumCount = 1 }) })
        val page = screen!!.page.requireView()
        page.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.appbar).setExpanded(false, false)
        settle()
        val scroll = page.findViewById<androidx.core.widget.NestedScrollView>(R.id.fragment_artist_page_nested_scroll_view)
        // Laid out at the screen's size first, so the scroll has a height to go to
        layOut(page)
        scroll.scrollTo(0, scroll.getChildAt(0).height)
        shoot(page, shot)
    }

    @Test
    fun artistPageSoundsLike() = artistPageSoundsLike(null, "artist_sounds_like")

    @Test
    fun artistPageSoundsLikeDark() = artistPageSoundsLike("+night", "artist_sounds_like_dark")

    @Test
    fun artistPageSoundsLikeGreek() = artistPageSoundsLike("+el", "artist_sounds_like_greek")

    /** Kind of Blue scrolled to its end: the last songs, then AudioMuse's "Sounds like" row (spec 2026-11-09 T7, board 4). */
    private fun albumPageSoundsLike(qualifiers: String?, shot: String) {
        start(qualifiers)
        library!!.seed {
            artist(ArtistRow(id = "adderley", name = "Cannonball Adderley", sortName = "cannonball adderley"))
            album(AlbumRow(id = "se", name = "Somethin' Else", sortName = "somethin' else", albumArtist = "Cannonball Adderley", albumArtistId = "adderley", maxYear = 1958))
            albumSoundsLike("kob", listOf("als", "se", "sk"))
        }
        open(R.id.albumPageFragment, album())
        val page = screen!!.page.requireView()
        page.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.app_bar_layout).setExpanded(false, false)
        settle()
        val list = page.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.song_recycler_view)
        layOut(page)
        list.scrollToPosition(list.adapter!!.itemCount - 1)
        settle()
        shoot(page, shot)
    }

    @Test
    fun albumPageSoundsLike() = albumPageSoundsLike(null, "album_sounds_like")

    @Test
    fun albumPageSoundsLikeDark() = albumPageSoundsLike("+night", "album_sounds_like_dark")

    @Test
    fun albumPageSoundsLikeGreek() = albumPageSoundsLike("+el", "album_sounds_like_greek")

    @Test
    fun playlistPage() {
        val screen = start()
        open(R.id.playlistPageFragment, Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip"; songCount = 3; duration = 1_200 }) })
        screen.server.calls("getPlaylist").forEach { call ->
            call.reply {
                it.playlist = PlaylistWithSongs("p").apply {
                    name = "Road trip"; songCount = 3; duration = 1_200
                    entries = (1..3).map { n -> Child("s$n").apply { title = song(n).title; artist = "Miles Davis"; album = "Kind of Blue"; duration = 300 } }
                }
            }
        }
        settle()
        shootPage("playlist")
    }

    @Test
    fun genreSongs() {
        start()
        open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, Genre().apply { genre = "Jazz" })
        })
        shootPage("genre_songs")
    }

    @Test
    fun settings() {
        start()
        open(R.id.settingsFragment)
        shootPage("settings")
    }

    @Test
    fun settingsGreek() {
        start("+el")
        open(R.id.settingsFragment)
        shootPage("settings_el")
    }

    @Test
    fun login() {
        start(signedIn = false)
        settle()
        shootPage("login")
    }

    @Test
    fun openPlayer() {
        val screen = MainScreen().signedIn().queued("So What", "Freddie Freeloader", "Blue in Green").also { screen = it }
        library = InMemoryLibrary()
        screen.launch()
        settle()
        screen.activity.setBottomSheetInPeek(true)
        screen.activity.expandBottomSheet()
        settle()
        shoot(screen.activity.findViewById(R.id.player_bottom_sheet), "player")
    }
}

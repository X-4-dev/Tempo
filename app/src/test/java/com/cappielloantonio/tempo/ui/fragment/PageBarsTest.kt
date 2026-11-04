package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.Window
import androidx.appcompat.widget.Toolbar
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

/**
 * Each page's bar (code health UI-B5: pinned before the pages' toolbar blocks and options menus moved
 * to PageChrome): how it looks (Roborazzi, src/test/screenshots/bars), the items its menu offers,
 * that the up arrow goes back, and that Search opens the search on the page's kind or inside it.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PageBarsTest {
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

    private class Page(val name: String, val destination: Int, val args: Bundle?, val bar: Int)

    private val pages = listOf(
        Page("albums", R.id.albumCatalogueFragment, null, R.id.toolbar),
        Page("artists", R.id.artistCatalogueFragment, null, R.id.toolbar),
        Page("genres", R.id.genreCatalogueFragment, null, R.id.toolbar),
        Page("playlists", R.id.playlistCatalogueFragment, Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) }, R.id.toolbar),
        Page("album_list", R.id.albumListPageFragment, Bundle().apply { putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED) }, R.id.toolbar),
        Page("artist_list", R.id.artistListPageFragment, Bundle().apply { putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED) }, R.id.toolbar),
        Page("song_list", R.id.songListPageFragment, Bundle().apply { putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED) }, R.id.toolbar),
        Page("album", R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "kob"; name = "Kind of Blue"; artist = "Miles Davis" }) }, R.id.anim_toolbar),
        Page("artist", R.id.artistPageFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis" }) }, R.id.anim_toolbar),
        Page("artist_albums", R.id.artistAlbumsFragment, Bundle().apply { putParcelable(Constants.ARTIST_OBJECT, ArtistID3().apply { id = "miles"; name = "Miles Davis" }) }, R.id.toolbar),
        Page("playlist", R.id.playlistPageFragment, Bundle().apply { putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip"; songCount = 2 }) }, R.id.anim_toolbar),
        Page("artist_index", R.id.artistIndexFragment, null, R.id.toolbar),
    )

    private fun page(name: String) = pages.single { it.name == name }

    private fun open(page: Page): Toolbar {
        screen.open(page.destination, page.args)
        repeat(2) { screen.settleDatabase() }
        return screen.page.requireView().findViewById(page.bar)
    }

    // The bar as drawn, its menu items laid out in it
    private fun shoot(bar: Toolbar, name: String) {
        bar.measure(View.MeasureSpec.makeMeasureSpec(screen.activity.window.decorView.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(bar.height.coerceAtLeast(1), View.MeasureSpec.EXACTLY))
        bar.layout(0, 0, bar.measuredWidth, bar.measuredHeight)
        val image = Bitmap.createBitmap(bar.width, bar.height, Bitmap.Config.ARGB_8888)
        image.eraseColor(com.google.android.material.color.MaterialColors.getColor(bar, com.google.android.material.R.attr.colorSurface))
        bar.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/bars/$name.png")
    }

    /** The menu's items as the bar shows them: id names, the hidden ones in brackets. */
    private fun items(bar: Toolbar): List<String> = (0 until bar.menu.size()).map { bar.menu.getItem(it) }.map { item ->
        val name = screen.activity.resources.getResourceEntryName(item.itemId)
        if (item.isVisible) name else "($name)"
    }

    // Through the activity, as a tap on the item is: the page's menu answers wherever it lives
    private fun select(bar: Toolbar, id: Int) {
        screen.activity.onMenuItemSelected(Window.FEATURE_OPTIONS_PANEL, bar.menu.findItem(id))
        screen.idle()
    }

    @Test
    fun eachPagesBarLooksAsBefore() {
        for (page in pages) {
            val bar = open(page)
            shoot(bar, page.name)
            screen.activity.navController.navigateUp()
            screen.idle()
        }
    }

    @Test
    fun eachPagesMenuOffersWhatItDid() {
        val offered = pages.associate { page ->
            val bar = open(page)
            val items = items(bar)
            screen.activity.navController.navigateUp()
            screen.idle()
            page.name to items
        }

        val search = listOf("action_search")
        assertEquals(search, offered["albums"])
        assertEquals(search, offered["artists"])
        assertEquals(search, offered["genres"])
        assertEquals(search, offered["playlists"])
        assertEquals(search, offered["artist_list"])
        assertEquals(search, offered["song_list"])
        assertEquals(emptyList<String>(), offered["artist_albums"])
        assertEquals(emptyList<String>(), offered["artist_index"])
        assertEquals(offered.toString(), "action_search", offered["album_list"]!!.first())
        assertTrue(offered.toString(), offered["album"]!!.containsAll(listOf("action_search", "action_play_next", "action_add_to_queue", "action_download_album", "action_add_to_playlist")))
        assertTrue(offered.toString(), offered["artist"]!!.containsAll(listOf("action_search", "action_play_next", "action_add_to_queue", "action_add_to_playlist")))
        assertTrue(offered.toString(), offered["playlist"]!!.containsAll(listOf("action_search", "action_download_playlist")))
        // Exactly as it is now, so nothing comes or goes unnoticed
        assertEquals(EXPECTED, offered.toString())
    }

    @Test
    fun theUpArrowGoesBack() {
        for (name in listOf("albums", "album_list", "album", "artist", "playlist", "artist_index")) {
            val bar = open(page(name))
            bar.getChildAt((0 until bar.childCount).first { bar.getChildAt(it) is android.widget.ImageButton }).performClick()
            screen.idle()
            assertEquals(name, R.id.homeFragment, screen.destination)
        }
    }

    @Test
    fun searchOpensTheSearchFromEachPage() {
        for (name in listOf("albums", "artists", "genres", "playlists", "album_list", "artist_list", "song_list", "album", "artist", "playlist")) {
            val bar = open(page(name))
            select(bar, R.id.action_search)
            assertEquals(name, R.id.searchFragment, screen.destination)
            screen.activity.navController.popBackStack(R.id.homeFragment, false)
            screen.idle()
        }
    }

    @Test
    fun theLoginPagesAddOpensTheServerForm() {
        screen.activity.quit()
        screen.idle()
        val bar = screen.page.requireView().findViewById<Toolbar>(R.id.toolbar)
        assertEquals(listOf("action_add"), items(bar))
        shoot(bar, "login")

        select(bar, R.id.action_add)

        assertTrue(screen.activity.supportFragmentManager.fragments.any { it is com.cappielloantonio.tempo.ui.dialog.ServerSignupDialog })
    }

    private companion object {
        const val EXPECTED = "{albums=[action_search], artists=[action_search], genres=[action_search], playlists=[action_search], " +
            "album_list=[action_search], artist_list=[action_search], song_list=[action_search], " +
            "album=[action_search, action_download_album, action_add_to_playlist, action_play_next, action_add_to_queue], " +
            "artist=[action_search, action_play_next, action_add_to_queue, action_add_to_playlist], artist_albums=[], " +
            "playlist=[action_search, (action_smart_rules), action_download_playlist, action_pin_playlist, (action_unpin_playlist)], artist_index=[]}"
    }
}

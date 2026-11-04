package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowPopupMenu

/**
 * The catalogue and list pages' Sort button (code health UI-B5: pinned before the six popups became
 * one SortPopup): the orders it offers, in order, and that it then names the order chosen.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SortPopupsTest {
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

    /** Opens [destination], taps its Sort button: the popup's titles; then picks [pick] and gives the button's label. */
    private fun sort(destination: Int, args: Bundle?, button: Int, pick: Int): Pair<List<String>, String> {
        screen.open(destination, args)
        screen.idle()
        val sort = screen.page.requireView().findViewById<TextView>(button)
        sort.performClick()
        val popup = ShadowPopupMenu.getLatestPopupMenu()
        val titles = (0 until popup.menu.size()).map { popup.menu.getItem(it).title.toString() }
        org.robolectric.Shadows.shadowOf(popup).onMenuItemClickListener.onMenuItemClick(popup.menu.findItem(pick))
        screen.idle()
        return titles to sort.text.toString()
    }

    @Test
    fun albums() {
        val (titles, label) = sort(R.id.albumCatalogueFragment, null, R.id.album_list_sort_image_view, R.id.menu_album_sort_year)
        assertEquals(listOf("Name", "Artist", "Year", "Random", "Recently added", "Recently played", "Most played"), titles)
        assertEquals("Year", label)
    }

    @Test
    fun artists() {
        val (titles, label) = sort(R.id.artistCatalogueFragment, null, R.id.artist_list_sort_image_view, R.id.menu_artist_sort_random)
        assertEquals(listOf("Name", "Random"), titles)
        assertEquals("Random", label)
    }

    @Test
    fun genres() {
        val (titles, label) = sort(R.id.genreCatalogueFragment, null, R.id.genre_list_sort_image_view, R.id.menu_genre_sort_random)
        assertEquals(listOf("Name", "Random"), titles)
        assertEquals("Random", label)
    }

    @Test
    fun playlists() {
        val (titles, label) = sort(R.id.playlistCatalogueFragment, Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) },
            R.id.playlist_list_sort_image_view, R.id.menu_playlist_sort_name)
        assertEquals(listOf("Name", "Random"), titles)
        assertEquals("Name", label)
    }

    @Test
    fun starredAlbums() {
        val (titles, label) = sort(R.id.albumListPageFragment, Bundle().apply { putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED) },
            R.id.album_list_sort_image_view, R.id.menu_horizontal_album_sort_least_recently_starred)
        assertEquals(TITLES_STARRED_ALBUMS, titles.toString())
        assertEquals("Starred: oldest", label)
    }

    @Test
    fun mostPlayedAlbumsOfferTheirOwnOrderFirst() {
        val (titles, label) = sort(R.id.albumListPageFragment, Bundle().apply { putString(Constants.ALBUM_MOST_PLAYED, Constants.ALBUM_MOST_PLAYED) },
            R.id.album_list_sort_image_view, R.id.menu_ranked_album_sort_ranked)
        assertEquals(TITLES_RANKED, titles.toString())
        assertEquals(titles.first(), label)
    }

    @Test
    fun starredArtists() {
        val (titles, label) = sort(R.id.artistListPageFragment, Bundle().apply { putString(Constants.ARTIST_STARRED, Constants.ARTIST_STARRED) },
            R.id.artist_list_sort_image_view, R.id.menu_horizontal_artist_sort_name)
        assertEquals(TITLES_STARRED_ARTISTS, titles.toString())
        assertEquals("Name", label)
    }

    @Test
    fun starredSongs() {
        val (titles, label) = sort(R.id.songListPageFragment, Bundle().apply { putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED) },
            R.id.song_list_sort_image_view, R.id.menu_song_sort_most_recently_starred)
        assertEquals(TITLES_STARRED_SONGS, titles.toString())
        assertEquals(titles[1], label)
    }

    private companion object {
        const val TITLES_STARRED_ALBUMS = "[Name, Starred: newest, Starred: oldest]"
        const val TITLES_RANKED = "[Most played, Name, Artist, Year]"
        const val TITLES_STARRED_ARTISTS = "[Name, Starred: newest, Starred: oldest]"
        const val TITLES_STARRED_SONGS = "[Name, Starred: newest, Starred: oldest]"
    }
}

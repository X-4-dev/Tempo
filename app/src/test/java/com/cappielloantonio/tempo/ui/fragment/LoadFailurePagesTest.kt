package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Playlist
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.SQLiteMode

/**
 * Pages whose list couldn't be loaded say so (code health DATA-1: every read answers, null when it
 * fails). Before, the request answered nothing and each page stayed loading for good.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LoadFailurePagesTest {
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

    private fun <T : View> view(id: Int): T = screen.activity.findViewById(id)

    private fun text(id: Int) = view<TextView>(id).text?.toString().orEmpty()

    private fun string(id: Int) = screen.activity.getString(id)

    @Test
    fun aStarredSongsPageThatCantLoadSaysSo() {
        screen.open(R.id.songListPageFragment, Bundle().apply { putString(Constants.MEDIA_STARRED, Constants.MEDIA_STARRED) })
        screen.server.only("getStarred2").fail()
        screen.idle()

        assertEquals(View.VISIBLE, view<View>(R.id.song_list_error_text_view).visibility)
    }

    @Test
    fun aStarredAlbumsPageThatCantLoadSaysSo() {
        screen.open(R.id.albumListPageFragment, Bundle().apply { putString(Constants.ALBUM_STARRED, Constants.ALBUM_STARRED) })
        screen.server.only("getStarred2").fail()
        screen.idle()

        assertEquals(string(R.string.list_page_load_error), text(R.id.page_subtitle_label))
    }

    @Test
    fun aPlaylistThatCantLoadSaysSoInsteadOfLoadingForGood() {
        screen.open(R.id.playlistPageFragment, Bundle().apply {
            putParcelable(Constants.PLAYLIST_OBJECT, Playlist("p").apply { name = "Road trip" })
        })
        screen.server.last("getPlaylist").fail()
        screen.idle()

        assertEquals(View.GONE, view<View>(R.id.song_recycler_view_placeholder).visibility)
        assertEquals(View.VISIBLE, view<View>(R.id.empty_playlist_label).visibility)
        assertEquals(string(R.string.song_list_page_load_error), text(R.id.empty_playlist_label))
        assertFalse(view<View>(R.id.playlist_page_play_button).isEnabled)
    }
}

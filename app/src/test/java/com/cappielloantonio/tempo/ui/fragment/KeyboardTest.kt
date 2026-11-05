package com.cappielloantonio.tempo.ui.fragment

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode

/** What the emulator's K11 checked: the keyboard goes when it should, on the pages that show one. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class KeyboardTest {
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

    private val keyboard get() = screen.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun keyboardUp() = shadowOf(keyboard).isSoftInputVisible

    private fun showKeyboard(on: View) {
        keyboard.showSoftInput(on, 0)
        assertTrue("the keyboard is up to begin with", keyboardUp())
    }

    private fun touch(list: View) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        list.dispatchTouchEvent(down)
        down.recycle()
    }

    @Test
    fun theSearchKeyHidesTheKeyboard() {
        screen.open(R.id.searchFragment, null)
        screen.idle()
        val input = screen.page.requireView().findViewById<EditText>(R.id.search_input)
        showKeyboard(input)

        input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        screen.idle()

        assertFalse(keyboardUp())
    }

    private fun assertTouchingTheListHidesTheKeyboard(destination: Int, args: Bundle?, list: Int) {
        screen.open(destination, args)
        screen.idle()
        val rows = screen.page.requireView().findViewById<RecyclerView>(list)
        showKeyboard(rows)

        touch(rows)

        assertFalse(keyboardUp())
    }

    @Test
    fun touchingAnAlbumCatalogueHidesTheKeyboard() =
        assertTouchingTheListHidesTheKeyboard(R.id.albumCatalogueFragment, null, R.id.album_catalogue_recycler_view)

    @Test
    fun touchingAnArtistCatalogueHidesTheKeyboard() =
        assertTouchingTheListHidesTheKeyboard(R.id.artistCatalogueFragment, null, R.id.artist_catalogue_recycler_view)

    @Test
    fun touchingTheGenreCatalogueHidesTheKeyboard() =
        assertTouchingTheListHidesTheKeyboard(R.id.genreCatalogueFragment, null, R.id.genre_catalogue_recycler_view)

    @Test
    fun touchingThePlaylistCatalogueHidesTheKeyboard() = assertTouchingTheListHidesTheKeyboard(
        R.id.playlistCatalogueFragment,
        Bundle().apply { putString(Constants.PLAYLIST_ALL, Constants.PLAYLIST_ALL) },
        R.id.playlist_catalogue_recycler_view,
    )

    @Test
    fun touchingAnAlbumListHidesTheKeyboard() = assertTouchingTheListHidesTheKeyboard(
        R.id.albumListPageFragment,
        Bundle().apply { putString(Constants.ALBUM_MOST_PLAYED, Constants.ALBUM_MOST_PLAYED) },
        R.id.album_list_recycler_view,
    )
}

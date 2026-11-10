package com.cappielloantonio.tempo.ui.fragment

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.widget.EditText
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.search.SearchFilters
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.search.SearchSort
import com.cappielloantonio.tempo.search.SearchSpec
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.SearchViewModel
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
 * The search page as images (Roborazzi): the start page, "All" with a top result, one kind with its
 * summary and a filter chip, nothing found inside a scope; light, dark and Greek. What UI-D (the
 * search split into a renderer and row binders) must leave as it was. Images in src/test/screenshots/search.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SearchScreenshotTest {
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

    private fun open(qualifiers: String?, args: Bundle? = null, before: () -> Unit = {}): MainScreen {
        if (qualifiers != null) RuntimeEnvironment.setQualifiers(qualifiers)
        val screen = MainScreen().signedIn().also { screen = it }
        before()
        com.cappielloantonio.tempo.util.Preferences.setSearchRecents("""[{"kind":"QUERY","id":"coltrane","title":"coltrane"}]""")
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis", albumCount = 1))
                artist(ArtistRow(id = "nina", name = "Nina Simone", sortName = "nina simone"))
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtist = "Miles Davis", albumArtistId = "miles", maxYear = 1959))
                song(SongRow(id = "s1", albumId = "kob", title = "Blue in Green", sortTitle = "blue in green", artist = "Miles Davis", artistId = "miles", duration = 300))
                song(SongRow(id = "s2", albumId = "kob", title = "So What", sortTitle = "so what", artist = "Miles Davis", artistId = "miles", duration = 560))
                song(SongRow(id = "s3", albumId = "kob", title = "Freddie Freeloader", sortTitle = "freddie freeloader", artist = "Miles Davis", artistId = "miles", duration = 580))
            }
        }
        screen.open(R.id.searchFragment, args)
        settle()
        return screen
    }

    private fun settle() {
        repeat(4) {
            screen!!.idleFor(SearchViewModel.TYPING_DELAY_MS)
            Thread.sleep(20)
            screen!!.idle()
        }
    }

    private fun type(text: String) {
        screen!!.page.requireView().findViewById<EditText>(R.id.search_input).setText(text)
        settle()
    }

    private fun shoot(name: String) {
        val page = screen!!.page.requireView()
        // The keyboard's caret blinks: not in the image
        page.findViewById<EditText>(R.id.search_input).isCursorVisible = false
        val decor = screen!!.activity.window.decorView
        page.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(decor.height, View.MeasureSpec.EXACTLY))
        page.layout(0, 0, page.measuredWidth, page.measuredHeight)
        val image = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        // The window's background, as behind the page on the device
        image.eraseColor(com.google.android.material.color.MaterialColors.getColor(page, com.google.android.material.R.attr.colorSurface))
        page.draw(Canvas(image))
        image.captureRoboImage("src/test/screenshots/search/$name.png")
    }

    private fun overview(name: String, qualifiers: String? = null) {
        open(qualifiers)
        type("miles")
        shoot(name)
    }

    @Test
    fun start() {
        open(null)
        shoot("start")
    }

    @Test
    fun startDark() {
        open("+night")
        shoot("start_dark")
    }

    @Test
    fun all() = overview("all")

    @Test
    fun allDark() = overview("all_dark", "+night")

    @Test
    fun allGreek() = overview("all_el", "+el")

    @Test
    fun songs() {
        val preset = SearchSpec("miles", SearchType.SONGS, SearchFilters(), SearchSort.BEST_MATCH, null)
        open(null, Bundle().apply { putSerializable(Constants.SEARCH_PRESET, preset) })
        shoot("songs")
    }

    @Test
    fun songsWithAFilter() {
        val preset = SearchSpec("", SearchType.SONGS, SearchFilters(false, false, false, false, emptySet(), 1950, 1960, emptySet()), SearchSort.BEST_MATCH, null)
        open(null, Bundle().apply { putSerializable(Constants.SEARCH_PRESET, preset) })
        shoot("songs_filtered")
    }

    // ---- By sound (plan 3, boards 2 and 4) ----

    /** Search by sound with AudioMuse offered: its start page with suggestions, then, with [answer], its songs. */
    private fun bySound(name: String, qualifiers: String? = null, vararg answer: String) {
        val network = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java)
        try {
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(false)
            open(qualifiers) {
                com.cappielloantonio.tempo.util.AccountScope.switched()
                com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseClap")
            }
            screen!!.page.requireView().findViewById<View>(R.id.search_mode_sound).performClick()
            settle()
            screen!!.server.last("getSonicTextSuggestions").reply { it.suggestion = listOf("rainy night jazz piano", "upbeat funk with horns", "calm acoustic guitar") }
            settle()
            if (answer.isNotEmpty()) {
                val input = screen!!.page.requireView().findViewById<EditText>(R.id.search_input)
                input.setText("rainy night jazz piano")
                input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
                settle()
                com.cappielloantonio.tempo.testing.Sonic.answer(screen!!.server.last("searchSonicText"), *answer)
                settle()
            }
            shoot(name)
        } finally {
            network.close()
        }
    }

    @Test
    fun soundStart() = bySound("sound_start")

    @Test
    fun soundResults() = bySound("sound_results", null, "s2", "x9", "s1", "s3")

    @Test
    fun soundResultsDark() = bySound("sound_results_dark", "+night", "s2", "x9", "s1", "s3")

    @Test
    fun soundStartGreek() = bySound("sound_start_el", "+el")

    @Test
    fun nothingFoundInsideAScope() {
        open(null, Bundle().apply { putSerializable(Constants.SEARCH_SCOPE, SearchScope.downloads("Downloads")) })
        type("zzz")
        shoot("scope_no_results")
    }
}

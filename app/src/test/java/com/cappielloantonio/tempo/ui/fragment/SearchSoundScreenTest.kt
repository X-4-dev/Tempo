package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.search.SearchMode
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog
import com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.viewmodel.SearchViewModel
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode

/** Describe on the Search page (spec 2026-11-09 T4, plans 3 and 5; mockups in the spec's T4). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchSoundScreenTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var network: MockedStatic<NetworkUtil>
    private var offline = false
    private var library: InMemoryLibrary? = null

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenAnswer { offline }
        // Each test may refresh the extension list once
        AccountScope.switched()
    }

    @After
    fun tearDown() {
        library?.close()
        network.close()
        screen.close()
    }

    private fun synced() {
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue"))
                song(SongRow(id = "s1", albumId = "kob", title = "Blue in Green", sortTitle = "blue in green", artist = "Miles Davis", duration = 300))
                song(SongRow(id = "s2", albumId = "kob", title = "So What", sortTitle = "so what", artist = "Miles Davis", duration = 560))
                value("s1", SongValueRow.KIND_MOOD, "calm")
            }
        }
    }

    private fun openSearch(args: Bundle? = null) {
        screen.open(R.id.searchFragment, args)
        settle()
    }

    private fun settle() {
        repeat(4) {
            screen.idleFor(SearchViewModel.TYPING_DELAY_MS)
            Thread.sleep(20)
            screen.idle()
        }
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun viewModel(): SearchViewModel = androidx.lifecycle.ViewModelProvider(screen.page)[SearchViewModel::class.java]

    private fun shown(): List<String> {
        val list = view(R.id.search_results) as RecyclerView
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(20000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 20000)
        val texts = mutableListOf<String>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is TextView && v.text.isNotEmpty()) texts += v.text.toString()
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(list)
        return texts
    }

    private fun bySound() {
        view(R.id.search_mode_sound).performClick()
        settle()
    }

    private fun submit(words: String) {
        val input = view(R.id.search_input) as EditText
        input.setText(words)
        input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        settle()
    }

    private fun answer(vararg ids: String) {
        Sonic.answer(screen.server.last("createPromptPlaylist"), *ids)
        settle()
    }

    @Test
    fun theSoundToggleIsHiddenWithoutTheExtension() {
        Sonic.advertise()
        synced()
        openSearch()
        assertEquals(View.GONE, view(R.id.search_mode).visibility)
    }

    @Test
    fun theSoundToggleIsHiddenOffline() {
        Sonic.advertise("audioMuseClap")
        offline = true
        synced()
        openSearch()
        assertEquals(View.GONE, view(R.id.search_mode).visibility)
    }

    @Test
    fun theSoundToggleIsHiddenInsideAScope() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch(Bundle().apply { putSerializable(Constants.SEARCH_SCOPE, SearchScope.album("Kind of Blue", "kob")) })
        assertEquals(View.GONE, view(R.id.search_mode).visibility)
    }

    @Test
    fun aRefreshThatFindsTheExtensionShowsTheToggle() {
        Sonic.advertise()
        synced()
        openSearch()
        assertEquals(View.GONE, view(R.id.search_mode).visibility)
        screen.server.last("getOpenSubsonicExtensions").reply { r ->
            r.openSubsonicExtensions = listOf(OpenSubsonicExtension().apply { name = "audioMuseClap"; versions = listOf(1) })
        }
        settle()
        assertEquals(View.VISIBLE, view(R.id.search_mode).visibility)
    }

    @Test
    fun soundModeHidesTheKindChipsAndChangesTheHint() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        assertEquals(View.VISIBLE, view(R.id.search_type_chips).visibility)
        bySound()
        assertEquals(View.GONE, view(R.id.search_type_chips).visibility)
        assertEquals("Describe what you want to hear", (view(R.id.search_input) as EditText).hint.toString())
        // Typing asks nothing
        (view(R.id.search_input) as EditText).setText("rainy")
        settle()
        assertEquals(0, screen.server.count("createPromptPlaylist"))
    }

    @Test
    fun waitingShowsCancelAndCancelStops() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        submit("rainy night")
        assertTrue(shown().toString(), "Searching for songs that match your description… this can take up to two minutes so please be patient" in shown())
        view(R.id.search_results).findViewById<View>(R.id.search_status_action).performClick()
        settle()
        assertTrue(screen.server.only("createPromptPlaylist").isCanceled)
    }

    @Test
    fun unavailableShowsTryAgain() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        submit("rainy night")
        screen.server.last("createPromptPlaylist").refuse(0, "AudioMuse isn't available: down")
        settle()
        assertTrue(shown().toString(), "Searching for songs by description isn't available right now" in shown())
        view(R.id.search_results).findViewById<View>(R.id.search_status_action).performClick()
        settle()
        assertEquals(2, screen.server.count("createPromptPlaylist"))
    }

    @Test
    fun resultsHavePlayShuffleAndSaveButNoSort() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        submit("rainy night")
        answer("s2", "s1")
        assertTrue(shown().toString(), shown().containsAll(listOf("So What", "Blue in Green")))
        val list = view(R.id.search_results)
        assertEquals(View.VISIBLE, list.findViewById<View>(R.id.search_summary_play).visibility)
        assertEquals(View.VISIBLE, list.findViewById<View>(R.id.search_summary_shuffle).visibility)
        assertEquals(View.VISIBLE, list.findViewById<View>(R.id.search_summary_save).visibility)
        assertEquals(false, list.findViewById<View>(R.id.search_summary_sort).isEnabled)
    }

    @Test
    fun saveAsPlaylistOpensTheChooserWithTheShownSongs() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        submit("rainy night")
        answer("s2", "s1")
        view(R.id.search_results).findViewById<View>(R.id.search_summary_save).performClick()
        settle()
        val chooser = screen.activity.supportFragmentManager.fragments.filterIsInstance<PlaylistChooserDialog>().firstOrNull()
        assertNotNull(chooser)
    }

    @Test
    fun theNoteCountsSongsNotInTheLibrary() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        viewModel().setFilters(com.cappielloantonio.tempo.search.SearchFilters(moods = setOf("calm")))
        submit("rainy night")
        answer("x9", "s1", "x8")
        assertTrue(shown().toString(), "2 songs aren't in your library yet" in shown())
        assertTrue(shown().toString(), "Blue in Green" in shown())
    }

    @Test
    fun theFilterSheetHasNoSmartPlaylistInSoundMode() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        view(R.id.search_filters_chip).performClick()
        settle()
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_smart).visibility)
        // Nor an order: By sound keeps AudioMuse's (code review, 2026-11-10)
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_sort).visibility)
    }

    @Test
    fun theToggleHidingMidSessionGoesBackToWords() {
        Sonic.advertise("audioMuseClap")
        synced()
        openSearch()
        bySound()
        Sonic.advertise()
        screen.controller().pause().resume()
        settle()
        assertEquals(View.GONE, view(R.id.search_mode).visibility)
        assertEquals(SearchMode.WORDS, viewModel().mode.value)
        assertEquals(View.VISIBLE, view(R.id.search_type_chips).visibility)
    }

    // ---- Plan 5: Describe asks the LLM (boards 3 and 11) ----

    @Test
    fun theStartPageHasTheExampleAndNoChips() {
        Sonic.advertise("audioMuseClap", "audioMuseLlm")
        synced()
        openSearch()
        bySound()
        assertEquals("Describe what you want to hear", (view(R.id.search_input) as EditText).hint.toString())
        val texts = shown()
        assertTrue(texts.toString(), "Describe what you want to hear, then search. For example:" in texts)
        assertTrue(texts.toString(), "\u201cUpbeat 90s British guitar music\u201d" in texts)
        fun chips(v: View): Int = when (v) {
            is ChipGroup -> 1
            is ViewGroup -> (0 until v.childCount).sumOf { chips(v.getChildAt(it)) }
            else -> 0
        }
        assertEquals(0, chips(view(R.id.search_results)))
        assertEquals(0, screen.server.count("getSonicTextSuggestions"))
    }

    @Test
    fun describeIsOfferedWithTheLlmAlone() {
        Sonic.advertise("audioMuseLlm")
        synced()
        openSearch()
        assertEquals(View.VISIBLE, view(R.id.search_mode).visibility)
        bySound()
        submit("upbeat guitar")
        val call = screen.server.only("createPromptPlaylist")
        assertEquals("upbeat guitar", call.arg<String>(0))
        assertEquals(200, call.arg<Int>(1))
    }

    @Test
    fun saveAsPlaylistSuggestsTheWords() {
        Sonic.advertise("audioMuseClap", "audioMuseLlm")
        synced()
        openSearch()
        bySound()
        submit("upbeat guitar")
        answer("s2", "s1")
        view(R.id.search_results).findViewById<View>(R.id.search_summary_save).performClick()
        settle()
        val chooser = screen.activity.supportFragmentManager.fragments.filterIsInstance<PlaylistChooserDialog>().single()
        chooser.requireView().findViewById<View>(R.id.playlist_chooser_dialog_create_button).performClick()
        settle()
        val editor = screen.activity.supportFragmentManager.fragments
            .filterIsInstance<com.cappielloantonio.tempo.ui.dialog.PlaylistEditorDialog>().single()
        val name = editor.dialog!!.findViewById<EditText>(R.id.playlist_name_text_view)
        assertEquals("upbeat guitar", name.text.toString())
    }

    // Final review: Describe's box stops at 300 as Ask's does; Search's doesn't
    @Test
    fun theDescribeBoxStopsAt300Characters() {
        Sonic.advertise("audioMuseClap", "audioMuseLlm")
        synced()
        openSearch()
        val input = view(R.id.search_input) as EditText
        input.setText("w".repeat(310))
        assertEquals(310, input.text.length)
        input.setText("")
        bySound()
        input.setText("d".repeat(310))
        assertEquals(300, input.text.length)
        view(R.id.search_mode_words).performClick()
        settle()
        input.setText("w".repeat(310))
        assertEquals(310, input.text.length)
    }
}

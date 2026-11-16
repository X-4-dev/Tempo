package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.SonicMatch
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog
import com.cappielloantonio.tempo.ui.dialog.PlaylistEditorDialog
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.NetworkUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode

/** The Ask page (spec 2026-11-09 T6, plan 5; boards 4–10 of https://claude.ai/artifact/DCsJ3xZFfqrKR9dKem41ZE). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AskFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private var screen: MainScreen? = null
    private lateinit var network: MockedStatic<NetworkUtil>
    private var offline = false
    private var library: InMemoryLibrary? = null

    @Before
    fun setUp() {
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenAnswer { offline }
        start()
    }

    private fun start() {
        screen = MainScreen().signedIn()
        // Each test may refresh the extension list once
        AccountScope.switched()
        Sonic.advertise("audioMuseClap", "audioMuseLlm")
        screen!!.launch()
        library?.close()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                album(AlbumRow(id = "al1", name = "First"))
                song(SongRow(id = "s1", albumId = "al1", title = "Alright", sortTitle = "alright", artist = "Supergrass", duration = 181))
                song(SongRow(id = "s2", albumId = "al1", title = "Common People", sortTitle = "common people", artist = "Pulp", duration = 351))
                song(SongRow(id = "s3", albumId = "al1", title = "Lazy", sortTitle = "lazy", artist = "Suede", duration = 258))
            }
        }
    }

    @After
    fun tearDown() {
        library?.close()
        network.close()
        screen?.close()
    }

    private val s get() = screen!!

    private fun settle() {
        repeat(4) {
            library?.idle()
            s.idle()
        }
    }

    private fun openAsk() {
        s.open(R.id.askFragment)
        settle()
    }

    private fun view(id: Int): View = s.page.requireView().findViewById(id)

    private fun input() = view(R.id.ask_input) as EditText

    private fun type(text: String) {
        input().setText(text)
        settle()
    }

    private fun make(text: String) {
        type(text)
        view(R.id.ask_make).performClick()
        settle()
    }

    private fun answer(name: String?, vararg ids: String) {
        s.server.last("createPromptPlaylist").reply { r ->
            r.name = name
            r.sonicMatch = ids.map { id -> SonicMatch().apply { entry = Child(id = id).apply { title = id }; similarity = -1.0 } }
        }
        settle()
    }

    // The page is one list: its own rows, then the songs
    // The results heading leaves the page's list when there are none
    private fun resultsShown(): Boolean = s.page.requireView().findViewById<View?>(R.id.ask_results)?.visibility == View.VISIBLE

    private fun shownSongs(): Int = ((view(R.id.ask_list) as RecyclerView).adapter as androidx.recyclerview.widget.ConcatAdapter).adapters.last().itemCount

    private fun allFragments(fm: FragmentManager): List<Fragment> = fm.fragments.flatMap { listOf(it) + allFragments(it.childFragmentManager) }

    private fun <T> shownDialog(type: Class<T>): T? = allFragments(s.activity.supportFragmentManager)
        .filterIsInstance(type).firstOrNull { (it as DialogFragment).dialog?.isShowing == true }

    @Test
    fun anEmptyPageHasTheHintAndMakeIsDisabled() {
        openAsk()
        assertEquals("Describe what you want to hear, e.g. upbeat 90s British guitar music", input().hint.toString())
        assertFalse(view(R.id.ask_make).isEnabled)
        assertEquals("0 / 300", (view(R.id.ask_counter) as TextView).text.toString())
        type("   ")
        assertFalse(view(R.id.ask_make).isEnabled)
        type("jazz")
        assertTrue(view(R.id.ask_make).isEnabled)
        assertEquals("4 / 300", (view(R.id.ask_counter) as TextView).text.toString())
        assertFalse(resultsShown())
    }

    @Test
    fun makeAndTheDoneKeyAskOnce() {
        openAsk()
        type("jazz")
        assertEquals(0, s.server.count("createPromptPlaylist"))
        view(R.id.ask_make).performClick()
        settle()
        val call = s.server.only("createPromptPlaylist")
        assertEquals("jazz", call.arg<String>(0))
        assertEquals(200, call.arg<Int>(1))
        // While it waits, Done asks nothing more (Make queue is greyed, board 6)
        input().onEditorAction(EditorInfo.IME_ACTION_DONE)
        settle()
        assertEquals(1, s.server.count("createPromptPlaylist"))
        answer("Jazz", "s1")
        input().onEditorAction(EditorInfo.IME_ACTION_DONE)
        settle()
        assertEquals(2, s.server.count("createPromptPlaylist"))
    }

    @Test
    fun theBoxStopsAt300Characters() {
        openAsk()
        type("a".repeat(301))
        assertEquals(300, input().text.length)
        assertEquals("300 / 300", (view(R.id.ask_counter) as TextView).text.toString())
    }

    @Test
    fun askingShowsCancelAndCancelStops() {
        openAsk()
        make("jazz")
        assertEquals(View.VISIBLE, view(R.id.ask_making).visibility)
        assertEquals("Making your queue… this can take up to two minutes so please be patient",
            (view(R.id.ask_making_text) as TextView).text.toString())
        assertFalse(view(R.id.ask_make).isEnabled)
        view(R.id.ask_cancel).performClick()
        settle()
        assertTrue(s.server.only("createPromptPlaylist").isCanceled)
        assertEquals(View.GONE, view(R.id.ask_making).visibility)
        assertTrue(view(R.id.ask_make).isEnabled)
    }

    @Test
    fun theDoneKeyIsAnImeAction() {
        openAsk()
        assertEquals(EditorInfo.IME_ACTION_DONE, input().imeOptions and EditorInfo.IME_MASK_ACTION)
        // Wraps over lines (no horizontal scroll), as many as six
        assertEquals(6, input().maxLines)
        // The wrapping itself shows on AskScreenshotTest's "typed" (native graphics: Robolectric's legacy text never wraps)
        assertFalse(input().isHorizontallyScrollable)
        assertEquals(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, input().inputType)
    }

    @Test
    fun resultsShowTheNamePlayShuffleSaveNoSort() {
        openAsk()
        make("upbeat 90s British guitar music")
        answer("Drive", "s3", "x7", "s1")
        assertTrue(resultsShown())
        assertEquals("Drive", (view(R.id.ask_results_title) as TextView).text.toString())
        assertEquals("3 songs", (view(R.id.ask_results_count) as TextView).text.toString())
        assertEquals(3, shownSongs())
        for (id in listOf(R.id.ask_results_save, R.id.ask_results_shuffle, R.id.ask_results_play)) {
            assertEquals(View.VISIBLE, view(id).visibility)
        }
        // AudioMuse's order: nothing to sort by
        assertEquals(null, s.page.requireView().findViewById<View?>(R.id.search_summary_sort))
        view(R.id.ask_results_play).performClick()
        settle()
        s.media.verify {
            com.cappielloantonio.tempo.service.MediaManager.startQueue(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "x7", "s1") }, org.mockito.ArgumentMatchers.eq(0),
                org.mockito.ArgumentMatchers.argThat { it.type == com.cappielloantonio.tempo.model.QueueSource.Type.PROMPT && it.name == "Drive" })
        }
    }

    @Test
    fun saveAsPlaylistSuggestsTheName() {
        openAsk()
        make("drive")
        answer("Drive", "s3", "s1")
        view(R.id.ask_results_save).performClick()
        settle()
        val chooser = shownDialog(PlaylistChooserDialog::class.java)!!
        chooser.requireView().findViewById<View>(R.id.playlist_chooser_dialog_create_button).performClick()
        settle()
        val editor = shownDialog(PlaylistEditorDialog::class.java)!!.requireDialog()
        assertEquals("Drive", editor.findViewById<EditText>(R.id.playlist_name_text_view).text.toString())
        assertEquals("2 songs. The name is your description; change it if you like.",
            editor.findViewById<TextView>(R.id.playlist_from_description_note).text.toString())
    }

    @Test
    fun anLlmFailureShowsTryAgainAndMakeStays() {
        openAsk()
        make("drive")
        s.server.last("createPromptPlaylist").refuse(0, "AudioMuse isn't available: the prompt playlist is off")
        settle()
        assertEquals(View.VISIBLE, view(R.id.ask_unavailable).visibility)
        assertEquals("Queues from a description need AudioMuse, which isn’t available right now",
            (view(R.id.ask_unavailable_text) as TextView).text.toString())
        assertEquals(View.VISIBLE, view(R.id.ask_retry).visibility)
        assertEquals(View.VISIBLE, view(R.id.ask_make).visibility)
        assertTrue(view(R.id.ask_make).isEnabled)
        view(R.id.ask_retry).performClick()
        settle()
        assertEquals(listOf("drive", "drive"), s.server.calls("createPromptPlaylist").map { it.arg<String>(0) })
    }

    @Test
    fun offlineDisablesMake() {
        openAsk()
        make("drive")
        answer("Drive", "s1")
        offline = true
        s.controller().pause().resume()
        settle()
        type("night")
        assertEquals(View.VISIBLE, view(R.id.ask_unavailable).visibility)
        assertEquals(View.GONE, view(R.id.ask_retry).visibility)
        assertEquals(View.VISIBLE, view(R.id.ask_make).visibility)
        assertFalse(view(R.id.ask_make).isEnabled)
        // What's shown still plays
        assertTrue(resultsShown())
        assertTrue(view(R.id.ask_results_play).isEnabled)
    }

    @Test
    fun theWaitSurvivesARotation() {
        openAsk()
        make("drive")
        s.recreate()
        settle()
        assertEquals(R.id.askFragment, s.destination)
        assertEquals(View.VISIBLE, view(R.id.ask_making).visibility)
        assertEquals("drive", input().text.toString())
        assertEquals(1, s.server.count("createPromptPlaylist"))
        answer("Drive", "s1", "s2")
        assertEquals(2, shownSongs())
    }

    @Test
    fun theWaitSurvivesAnAlbumAndBack() {
        openAsk()
        make("drive")
        s.open(R.id.albumPageFragment, Bundle().apply { putParcelable(Constants.ALBUM_OBJECT, AlbumID3().apply { id = "al1"; name = "First" }) })
        settle()
        s.activity.navController.navigateUp()
        settle()
        assertEquals(R.id.askFragment, s.destination)
        assertEquals(View.VISIBLE, view(R.id.ask_making).visibility)
        // Device check 2026-11-12: the box came back empty (the list doesn't keep its rows' state)
        assertEquals("drive", input().text.toString())
        assertEquals("5 / 300", (view(R.id.ask_counter) as TextView).text.toString())
        assertEquals(1, s.server.count("createPromptPlaylist"))
        assertFalse(s.server.only("createPromptPlaylist").isCanceled)
        answer("Drive", "s1")
        assertEquals(1, shownSongs())
    }

    @Test
    fun aRestartStartsEmpty() {
        openAsk()
        make("drive")
        answer("Drive", "s1")
        s.close()
        start()
        openAsk()
        assertEquals("", input().text.toString())
        assertFalse(resultsShown())
        assertEquals(View.GONE, view(R.id.ask_making).visibility)
        assertFalse(view(R.id.ask_make).isEnabled)
    }

    // Final review: the network dropped with the page open, Make queue still looked enabled, and a tap did nothing
    @Test
    fun makeTappedAfterGoingOfflineSaysWhy() {
        openAsk()
        type("drive")
        offline = true
        view(R.id.ask_make).performClick()
        settle()
        assertEquals(0, s.server.count("createPromptPlaylist"))
        assertEquals(View.VISIBLE, view(R.id.ask_unavailable).visibility)
        assertEquals(View.GONE, view(R.id.ask_retry).visibility)
        assertFalse(view(R.id.ask_make).isEnabled)
    }

    private fun layOut(width: Int, height: Int) {
        val page = s.page.requireView()
        page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        page.layout(0, 0, width, height)
    }

    // Final review: the list sat in the page's scroll view and built all of AudioMuse's 200 rows at once
    @Test
    fun theResultsListBuildsOnlyTheRowsInSight() {
        openAsk()
        make("drive")
        answer("Drive", *Array(200) { "x$it" })
        layOut(1080, 2400)
        val list = view(R.id.ask_list) as RecyclerView
        assertEquals(200, shownSongs())
        assertTrue("built ${list.childCount} rows", list.childCount in 1..40)
        assertTrue(list.canScrollVertically(1))
    }

    // Device check 2026-11-12: with the list scrolling on its own under a fixed top, a landscape
    // screen cut off the counter, Make queue, the waiting row and the songs, with no way to reach them
    @Test
    fun aShortScreenScrollsTheWholePage() {
        openAsk()
        make("drive")
        answer("Drive", *Array(50) { "x$it" })
        layOut(2400, 900)
        val list = view(R.id.ask_list) as RecyclerView
        fun inList(v: View): Boolean = generateSequence(v.parent) { it.parent }.any { it === list }
        assertTrue(inList(view(R.id.ask_input)))
        assertTrue(inList(view(R.id.ask_make)))
        assertTrue(inList(view(R.id.ask_results)))
        assertTrue(list.canScrollVertically(1))
        list.scrollToPosition(list.adapter!!.itemCount - 1)
        layOut(2400, 900)
        assertTrue(list.findViewHolderForAdapterPosition(list.adapter!!.itemCount - 1) != null)
    }
}

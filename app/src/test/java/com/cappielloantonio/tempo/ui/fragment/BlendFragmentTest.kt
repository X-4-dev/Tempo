package com.cappielloantonio.tempo.ui.fragment

import android.view.View
import android.view.ViewGroup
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
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.QueueSource
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.sonic.BlendItem
import com.cappielloantonio.tempo.sonic.BlendSide
import com.cappielloantonio.tempo.sonic.BlendStore
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.Sonic
import com.cappielloantonio.tempo.ui.dialog.BlendPickerSheet
import com.cappielloantonio.tempo.ui.dialog.PlaylistChooserDialog
import com.cappielloantonio.tempo.util.AccountScope
import com.cappielloantonio.tempo.util.NetworkUtil
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.annotation.SQLiteMode

/** The Blend page (spec 2026-11-09 T5, plan 4; mockups https://claude.ai/artifact/4UunLWqcp99YrvTicsnHRu). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class BlendFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var network: MockedStatic<NetworkUtil>
    private lateinit var library: InMemoryLibrary

    private val s1 = BlendItem(BlendItem.Kind.SONG, "s1", "Sliver Lane", "Ana")
    private val s2 = BlendItem(BlendItem.Kind.SONG, "s2", "Deep", "Sleepwave")
    private val a1 = BlendItem(BlendItem.Kind.ARTIST, "a1", "Ana")
    private val x9 = BlendItem(BlendItem.Kind.SONG, "x9", "Gone Tomorrow")

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        network = mockStatic(NetworkUtil::class.java)
        network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
        // Each test may refresh the extension list once
        AccountScope.switched()
        Sonic.advertise("audioMuseAlchemy")
        screen.launch()
        library = InMemoryLibrary()
        library.seed {
            artist(ArtistRow(id = "a1", name = "Ana", sortName = "ana"))
            album(AlbumRow(id = "al1", name = "First", albumArtistId = "a1", albumArtist = "Ana"))
            song(SongRow(id = "s1", albumId = "al1", title = "Sliver Lane", sortTitle = "sliver lane", artist = "Ana", artistId = "a1", duration = 200))
            song(SongRow(id = "s2", albumId = "al1", title = "Deep", sortTitle = "deep", artist = "Sleepwave", duration = 210))
            song(SongRow(id = "s3", albumId = "al1", title = "Nocturne", sortTitle = "nocturne", artist = "Sleepwave", duration = 220))
        }
    }

    @After
    fun tearDown() {
        library.close()
        network.close()
        screen.close()
    }

    private fun settle() {
        repeat(4) {
            library.idle()
            screen.idle()
        }
    }

    private fun openBlend() {
        screen.open(R.id.blendFragment)
        settle()
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun chips(group: Int): List<Chip> = (view(group) as ChipGroup).let { g -> (0 until g.childCount).map { g.getChildAt(it) as Chip } }

    private fun chipTexts(group: Int) = chips(group).map { it.text.toString() }

    private fun make() {
        view(R.id.blend_make).performClick()
        settle()
    }

    private fun answer(vararg ids: String) {
        Sonic.answer(screen.server.last("createSonicAlchemy"), *ids)
        settle()
    }

    private fun shownSongs(): Int = (view(R.id.blend_results_list) as RecyclerView).adapter!!.itemCount

    private fun allFragments(fm: FragmentManager): List<Fragment> = fm.fragments.flatMap { listOf(it) + allFragments(it.childFragmentManager) }

    private fun <T> shownDialog(type: Class<T>): T? = allFragments(screen.activity.supportFragmentManager)
        .filterIsInstance(type).firstOrNull { (it as DialogFragment).dialog?.isShowing == true }

    @Test
    fun anEmptyBlendShowsTheHintAndMakeIsDisabled() {
        openBlend()
        assertEquals(View.VISIBLE, view(R.id.blend_hint).visibility)
        assertFalse(view(R.id.blend_make).isEnabled)
        assertEquals(View.VISIBLE, view(R.id.blend_add_more).visibility)
        assertEquals(View.VISIBLE, view(R.id.blend_add_less).visibility)
    }

    @Test
    fun storedItemsShowOnTheirSides() {
        BlendStore.put(s1, BlendSide.ADD)
        BlendStore.put(a1, BlendSide.ADD)
        BlendStore.put(s2, BlendSide.SUBTRACT)
        openBlend()

        assertEquals(listOf("Sliver Lane · Ana", "Ana"), chipTexts(R.id.blend_more_chips))
        assertEquals(listOf("Deep · Sleepwave"), chipTexts(R.id.blend_less_chips))
        assertNotNull(chips(R.id.blend_more_chips)[1].chipIcon)
        assertTrue(view(R.id.blend_make).isEnabled)
        assertEquals(View.GONE, view(R.id.blend_hint).visibility)
    }

    @Test
    fun aMissingItemIsMarkedAndMakeLeavesItOut() {
        BlendStore.put(s1, BlendSide.ADD)
        BlendStore.put(x9, BlendSide.ADD)
        openBlend()

        assertEquals(listOf("Sliver Lane · Ana", "Gone Tomorrow · Not in your library"), chipTexts(R.id.blend_more_chips))
        make()
        assertEquals(listOf("s1"), screen.server.last("createSonicAlchemy").arg<List<String>>(0))
    }

    @Test
    fun onlyMissingAddsDisableMake() {
        BlendStore.put(x9, BlendSide.ADD)
        openBlend()
        assertFalse(view(R.id.blend_make).isEnabled)
    }

    @Test
    fun closingAChipRemovesIt() {
        BlendStore.put(s1, BlendSide.ADD)
        BlendStore.put(a1, BlendSide.ADD)
        openBlend()
        chips(R.id.blend_more_chips)[0].performCloseIconClick()
        settle()

        assertEquals(listOf(a1), BlendStore.current().add)
        assertEquals(listOf("Ana"), chipTexts(R.id.blend_more_chips))
    }

    @Test
    fun theSliderSetsTheTemperatureSent() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        val slider = view(R.id.blend_variety) as Slider
        assertEquals(2f, slider.value, 0f)
        assertEquals("2", (view(R.id.blend_variety_value) as TextView).text.toString())

        slider.value = 5f
        settle()
        make()
        assertEquals(2.5, screen.server.last("createSonicAlchemy").arg<Double>(5), 1e-9)

        slider.value = 0f
        settle()
        make()
        assertEquals(0.0, screen.server.last("createSonicAlchemy").arg<Double>(5), 1e-9)
    }

    @Test
    fun makingShowsCancelAndCancelStops() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()

        assertEquals(View.VISIBLE, view(R.id.blend_making).visibility)
        assertEquals("Making your blend… this can take a while so please be patient",
            (view(R.id.blend_making_text) as TextView).text.toString())
        assertFalse(view(R.id.blend_make).isEnabled)
        view(R.id.blend_cancel).performClick()
        settle()

        assertTrue(screen.server.last("createSonicAlchemy").isCanceled)
        assertEquals(View.GONE, view(R.id.blend_making).visibility)
    }

    @Test
    fun resultsHavePlayShuffleAndSaveButNoSort() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        answer("s3", "s1")

        assertEquals(View.VISIBLE, view(R.id.blend_results).visibility)
        assertEquals("2 songs", (view(R.id.blend_results_count) as TextView).text.toString())
        assertEquals(2, shownSongs())
        for (id in listOf(R.id.blend_results_save, R.id.blend_results_shuffle, R.id.blend_results_play)) {
            assertEquals(View.VISIBLE, view(id).visibility)
        }

        view(R.id.blend_results_play).performClick()
        settle()
        screen.media.verify {
            MediaManager.startQueue(any(), argThat<List<Child>> { songs -> songs.map { it.id } == listOf("s3", "s1") }, eq(0),
                argThat<QueueSource> { it.type == QueueSource.Type.ALCHEMY && it.id != null && it.name == "Sliver Lane" })
        }
    }

    @Test
    fun saveAsPlaylistOpensTheChooserWithTheShownSongs() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        answer("s3", "s1")
        view(R.id.blend_results_save).performClick()
        settle()

        assertNotNull(shownDialog(PlaylistChooserDialog::class.java))
    }

    @Test
    fun anEmptyAnswerSaysSo() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        answer()
        assertEquals(View.VISIBLE, view(R.id.blend_none).visibility)
        assertEquals(View.GONE, view(R.id.blend_results).visibility)
    }

    @Test
    fun unavailableShowsTryAgain() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        screen.server.last("createSonicAlchemy").fail()
        settle()

        assertEquals(View.VISIBLE, view(R.id.blend_unavailable).visibility)
        view(R.id.blend_retry).performClick()
        settle()
        assertEquals(2, screen.server.count("createSonicAlchemy"))
    }

    @Test
    fun withoutTheExtensionMakeAndAddHideButTheBlendStays() {
        Sonic.advertise("sonicSimilarity")
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()

        assertEquals(View.GONE, view(R.id.blend_make).visibility)
        assertEquals(View.GONE, view(R.id.blend_add_more).visibility)
        assertEquals(View.GONE, view(R.id.blend_add_less).visibility)
        assertEquals(View.VISIBLE, view(R.id.blend_unavailable).visibility)
        assertEquals(View.GONE, view(R.id.blend_retry).visibility)
        assertEquals(listOf("Sliver Lane · Ana"), chipTexts(R.id.blend_more_chips))
        assertEquals(0, screen.server.count("createSonicAlchemy"))
    }

    @Test
    fun thePickerAddsToItsSideAndStaysOpen() {
        openBlend()
        view(R.id.blend_add_less).performClick()
        settle()
        val sheet = shownDialog(BlendPickerSheet::class.java)!!
        val root = sheet.requireDialog().window!!.decorView
        (root.findViewById<View>(R.id.blend_picker_input) as EditText).setText("ana")
        settle()

        val list = root.findViewById<RecyclerView>(R.id.blend_picker_list)
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 4000)
        val row = (0 until list.childCount).map { list.getChildAt(it) }
            .first { (it.findViewById<TextView>(R.id.blend_picker_title)).text.toString() == "Ana" }
        row.performClick()
        settle()

        assertEquals(listOf(a1.copy(coverArt = BlendStore.current().subtract.single().coverArt)), BlendStore.current().subtract)
        assertNotNull(shownDialog(BlendPickerSheet::class.java))
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY))
        list.layout(0, 0, 1080, 4000)
        val checked = (0 until list.childCount).map { list.getChildAt(it) }
            .first { (it.findViewById<TextView>(R.id.blend_picker_title)).text.toString() == "Ana" }
        assertEquals(View.VISIBLE, checked.findViewById<View>(R.id.blend_picker_check).visibility)
        // The page shows it too, behind the sheet
        assertEquals(listOf("Ana"), chipTexts(R.id.blend_less_chips))
    }

    @Test
    fun theResultsSurviveARotation() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        answer("s3", "s1")
        screen.recreate()
        settle()

        assertEquals(R.id.blendFragment, screen.destination)
        assertEquals(2, shownSongs())
        assertEquals(1, screen.server.count("createSonicAlchemy"))
    }

    @Test
    fun clearEmptiesTheBlendAfterAConfirm() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        view(R.id.blend_clear).performClick()
        settle()
        val confirm = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
        assertTrue(confirm.isShowing)
        assertFalse(BlendStore.current().isEmpty())
        confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        settle()

        assertTrue(BlendStore.current().isEmpty())
        assertTrue(chipTexts(R.id.blend_more_chips).isEmpty())
        assertEquals(View.GONE, view(R.id.blend_clear).visibility)
    }

    // Device check 2026-11-11: "50 songs" sat 4dp right of the covers under it (the panel's 16dp line)
    @Test
    fun theResultsCountLinesUpWithTheSongs() {
        BlendStore.put(s1, BlendSide.ADD)
        openBlend()
        make()
        answer("s3", "s1")
        val page = screen.page.requireView()
        page.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY))
        page.layout(0, 0, 1080, 6000)
        val list = view(R.id.blend_results_list) as RecyclerView
        val cover = list.getChildAt(0).findViewById<View>(R.id.song_cover_image_view)
        fun left(v: View) = IntArray(2).also { v.getLocationInWindow(it) }[0]
        assertEquals(left(cover), left(view(R.id.blend_results_count)))
    }

    // Board 4: a song chip shows its cover (a note until it loads); an artist chip the person icon
    @Test
    fun songChipsCarryACover() {
        BlendStore.put(s1, BlendSide.ADD)
        BlendStore.put(a1, BlendSide.ADD)
        openBlend()
        val chips = chips(R.id.blend_more_chips)
        assertNotNull(chips[0].chipIcon)
        assertTrue(chips[0].isChipIconVisible)
        assertNotNull(chips[1].chipIcon)
    }
}

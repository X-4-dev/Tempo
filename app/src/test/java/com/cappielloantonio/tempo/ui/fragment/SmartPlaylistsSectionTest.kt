package com.cappielloantonio.tempo.ui.fragment

import android.app.Application
import android.view.View
import android.widget.EditText
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.LibraryRearrangementViewModel
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.cappielloantonio.tempo.ui.dialog.ActionSheet
import java.util.concurrent.Executor

/** The Smart playlists section on Library, the full list, and their ⋮ menu (spec §1–2; mockup builder.html panels 1–2). */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistsSectionTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private val fake = FakeNavidrome()

    private fun rules(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    private val tango = rules(
        """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
        {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random"}"""
    )

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        val api = fake.nativeApi()
        val direct = Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ api }, direct, direct, { 0L }))
    }

    @After
    fun tearDown() {
        fake.close()
        screen.close()
    }

    private fun openLibrary() {
        screen.launch()
        screen.open(R.id.libraryFragment)
        screen.idle()
    }

    private fun <V : View> view(id: Int): V = screen.page.requireView().findViewById(id)

    private fun rows(list: Int = R.id.smart_playlist_recycler_view) = view<RecyclerView>(list)

    private fun row(index: Int, list: Int = R.id.smart_playlist_recycler_view): View {
        val recycler = rows(list)
        recycler.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST))
        recycler.layout(0, 0, 1080, 4000)
        return recycler.findViewHolderForAdapterPosition(index)!!.itemView
    }

    private fun text(row: View, id: Int) = row.findViewById<TextView>(id).text.toString()

    /** A row's ⋮ sheet (an ActionSheet since the UI polish, 2026-10-28). */
    private fun menuOf(index: Int): BottomSheetDialog {
        row(index).findViewById<View>(R.id.smart_playlist_more).performClick()
        screen.idle()
        return ShadowDialog.getLatestDialog() as BottomSheetDialog
    }

    private fun sheetRows(sheet: BottomSheetDialog): List<TextView> {
        val items = sheet.findViewById<ViewGroup>(R.id.action_sheet_items)!!
        return (0 until items.childCount).map { items.getChildAt(it) }.filterIsInstance<TextView>()
    }

    private fun shownItems(sheet: BottomSheetDialog) = sheetRows(sheet).map { it.text.toString() }

    private fun row(sheet: BottomSheetDialog, id: Int): TextView {
        val title = ActionSheet.menu(screen.activity, R.menu.smart_playlist_row_menu).findItem(id).title.toString()
        return sheetRows(sheet).single { it.text.toString() == title }
    }

    private fun pick(sheet: BottomSheetDialog, id: Int) {
        row(sheet, id).performClick()
        screen.idle()
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    @Test
    fun theSectionListsSmartPlaylistsWithTheirSummaries() {
        fake.playlists += fake.playlist("p1", "Tango 1941–1973", rules = tango)
        openLibrary()

        val first = row(0)
        assertEquals("Tango 1941–1973", text(first, R.id.smart_playlist_name))
        assertEquals("Genre · Year · 2 exclusions · view only", text(first, R.id.smart_playlist_summary))
    }

    @Test
    fun anotherUsersPlaylistSaysWhose() {
        fake.playlists += fake.playlist("p1", "Jazz 50s", rules = rules("""{"all":[{"is":{"genre":"Jazz"}}]}"""), owner = "admin", public = true)
        openLibrary()

        assertEquals("Genre · by admin · view only", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun plusOpensAnEmptyBuilder() {
        openLibrary()

        view<View>(R.id.smart_playlist_add).performClick()
        screen.idle()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertNull(screen.activity.navController.currentBackStackEntry!!.arguments?.getString(Constants.SMART_PLAYLIST_ID))
    }

    @Test
    fun seeAllOpensTheFullListWithTheNewButton() {
        fake.playlists += fake.playlist("p1", "Tango", rules = tango)
        fake.playlists += fake.playlist("p2", "Loved", rules = rules("""{"all":[{"is":{"loved":true}}]}"""))
        openLibrary()

        view<View>(R.id.smart_playlist_see_all).performClick()
        screen.idle()

        assertEquals(R.id.smartPlaylistsFragment, screen.destination)
        assertEquals(2, rows(R.id.smart_playlists_recycler_view).adapter!!.itemCount)
        view<View>(R.id.smart_playlists_new).performClick()
        screen.idle()
        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
    }



    // ---- Generators (spec §10.2–10.3) -----------------------------------------------------------

    private val tangoRules = """{"all":[{"is":{"genre":"Tango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random","limit":200}"""

    // Y4: with none made, the full list has to say so, as the Library section does
    @Test
    fun anEmptyFullListSaysSo() {
        screen.launch()
        screen.open(R.id.smartPlaylistsFragment)
        screen.idle()

        val message = view<TextView>(R.id.smart_playlists_message)
        assertEquals(View.VISIBLE, message.visibility)
        assertEquals(screen.activity.getString(R.string.smart_section_empty), message.text.toString())
    }

    private fun generator(name: String, waiting: Boolean = false): Long =
        screen.database.db.generatorDao().insert(com.cappielloantonio.tempo.model.GeneratorRow(serverId = "srv-1", user = "test", name = name, rules = tangoRules, waiting = waiting))

    /** The generator's queue, with [songs] songs. */
    private fun queueOf(generatorId: Long, songs: Int, id: String = "gq$generatorId") {
        screen.database.db.queueListDao().insert(com.cappielloantonio.tempo.model.QueueInfo(id).apply { sourceType = "GENERATOR"; sourceId = generatorId.toString(); name = "Gen" })
        screen.database.db.queueDao().replaceAll(id, (1..songs).map { com.cappielloantonio.tempo.model.Queue("s$it").apply { trackOrder = it - 1 } })
    }

    private lateinit var runners: org.mockito.MockedStatic<com.cappielloantonio.tempo.smartplaylist.GeneratorRunner>

    private fun withRunner(test: () -> Unit) {
        runners = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        try {
            test()
        } finally {
            runners.close()
        }
    }

    private fun runner(): com.cappielloantonio.tempo.smartplaylist.GeneratorRunner {
        val runner = org.mockito.Mockito.mock(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        runners.`when`<com.cappielloantonio.tempo.smartplaylist.GeneratorRunner> { com.cappielloantonio.tempo.testing.callStatic(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java, "get") }.thenReturn(runner)
        return runner
    }

    // Kotlin checks a captor's null for a parameter that may not be null: the calls are read instead
    private fun later(runner: com.cappielloantonio.tempo.smartplaylist.GeneratorRunner) =
        org.mockito.Mockito.mockingDetails(runner).invocations.filter { it.method.name == "later" }

    /** What the screen asked the runner to do, run against [into]. */
    @Suppress("UNCHECKED_CAST")
    private fun asked(runner: com.cappielloantonio.tempo.smartplaylist.GeneratorRunner, into: com.cappielloantonio.tempo.smartplaylist.GeneratorRunner) {
        val call = later(runner).single()
        (call.arguments[0] as java.util.function.Consumer<com.cappielloantonio.tempo.smartplaylist.GeneratorRunner>).accept(into)
    }

    @Test
    fun generatorsComeFirstThenServerPlaylists() {
        generator("b")
        generator("A")
        fake.playlists += fake.playlist("p1", "Alpha", rules = tango)
        openLibrary()

        assertEquals(listOf("A", "b", "Alpha"), (0..2).map { text(row(it), R.id.smart_playlist_name) })
    }

    @Test
    fun aGeneratorRowSaysHowManySongs() {
        queueOf(generator("Tango"), songs = 2)
        openLibrary()

        assertEquals("Genre · 1 exclusion · 2 songs", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun aGeneratorRowSaysWhenItIsNotGeneratedYet() {
        generator("Tango")
        openLibrary()

        assertEquals("Genre · 1 exclusion · not generated yet", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun aGeneratorRowSaysWhenItWaitsForTheLibrary() {
        generator("Tango", waiting = true)
        openLibrary()

        assertEquals("Genre · 1 exclusion · waiting for the library", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun aGeneratorsMenuOffersItsActions() {
        generator("Tango")
        openLibrary()

        val menu = menuOf(0)
        assertEquals(listOf("Play", "Shuffle", "Regenerate", "Save as playlist…", "Edit rules", "Rename", "Delete"), shownItems(menu))
        assertEquals("nothing to save before it has a queue", false, row(menu, R.id.smart_save).isEnabled)
    }

    @Test
    fun aGeneratorWithAQueueCanBeSaved() {
        queueOf(generator("Tango"), songs = 2)
        openLibrary()

        assertEquals(true, row(menuOf(0), R.id.smart_save).isEnabled)
    }

    @Test
    fun aServerPlaylistsMenuIsViewOnly() {
        fake.playlists += fake.playlist("p1", "Mine", rules = tango)
        fake.playlists += fake.playlist("p2", "Theirs", rules = tango, owner = "admin", public = true)
        openLibrary()

        assertEquals(listOf("Play", "Shuffle", "View rules"), shownItems(menuOf(0)))
        assertEquals(listOf("Play", "Shuffle", "View rules"), shownItems(menuOf(1)))
        assertEquals("Genre · Year · 2 exclusions · view only", text(row(0), R.id.smart_playlist_summary))
    }

    @Test
    fun tappingAGeneratorPlaysIt() = withRunner {
        val runner = runner()
        val id = generator("Tango")
        openLibrary()

        row(0).performClick()
        screen.idle()

        val into = org.mockito.Mockito.mock(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        asked(runner, into)
        org.mockito.Mockito.verify(into).playOrGenerate(id, false)
    }

    @Test
    fun longPressingAGeneratorOpensItsBuilder() {
        val id = generator("Tango")
        openLibrary()

        row(0).performLongClick()
        screen.idle()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertEquals(id, screen.activity.navController.currentBackStackEntry!!.arguments!!.getLong(Constants.GENERATOR_ID))
    }

    @Test
    fun regenerateOnThePlayingQueueAsksFirst() = withRunner {
        val runner = runner()
        val id = generator("Tango")
        queueOf(id, songs = 2)
        screen.store.edit().putString("current_queue_id", "gq$id").apply()
        openLibrary()

        pick(menuOf(0), R.id.smart_regenerate)
        assertTrue("nothing runs before the answer", later(runner).isEmpty())
        assertEquals(screen.activity.getString(R.string.generator_replace_playing), dialog().findViewById<TextView>(android.R.id.message)!!.text.toString())

        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        val into = org.mockito.Mockito.mock(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        asked(runner, into)
        org.mockito.Mockito.verify(into).run(id, com.cappielloantonio.tempo.smartplaylist.GeneratorRunner.Trigger.REGENERATE, true)
    }

    @Test
    fun regenerateElsewhereRunsAtOnce() = withRunner {
        val runner = runner()
        val id = generator("Tango")
        queueOf(id, songs = 2)
        openLibrary()

        pick(menuOf(0), R.id.smart_regenerate)

        val into = org.mockito.Mockito.mock(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        asked(runner, into)
        org.mockito.Mockito.verify(into).run(id, com.cappielloantonio.tempo.smartplaylist.GeneratorRunner.Trigger.REGENERATE, false)
    }

    @Test
    fun deletingAGeneratorDeletesItsQueue() = withRunner {
        val runner = runner()
        val id = generator("Tango")
        openLibrary()

        pick(menuOf(0), R.id.smart_delete)
        assertEquals(screen.activity.getString(R.string.generator_delete_title, "Tango"), dialog().findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        // The runner deletes it behind any generation in line, then hands back the queue it has by then
        val into = org.mockito.Mockito.mock(com.cappielloantonio.tempo.smartplaylist.GeneratorRunner::class.java)
        org.mockito.Mockito.`when`(into.delete(id)).thenReturn(com.cappielloantonio.tempo.model.QueueInfo("gq$id"))
        asked(runner, into)
        screen.media.verify { com.cappielloantonio.tempo.service.MediaManager.deleteQueue(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq("gq$id"), org.mockito.ArgumentMatchers.any()) }
    }

    @Test
    fun renamingAGeneratorStoresTheName() {
        val id = generator("Tango")
        openLibrary()

        pick(menuOf(0), R.id.smart_rename)
        dialog().findViewById<EditText>(R.id.chip_input)!!.setText(" Milonga ")
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()
        com.cappielloantonio.tempo.database.DatabaseWorker.read({ null }, null)

        assertEquals("Milonga", screen.database.db.generatorDao().get(id).name)
    }

    @Test
    fun anotherLoginsGeneratorsAreNotShown() {
        screen.database.db.generatorDao().insert(com.cappielloantonio.tempo.model.GeneratorRow(serverId = "srv-1", user = "someone", name = "Theirs", rules = tangoRules))
        openLibrary()

        assertEquals("No smart playlists yet", view<TextView>(R.id.smart_playlist_message).text.toString())
    }

    @Test
    fun aFailedLoadSaysSoAndThePageStillWorks() {
        fake.rejectTokens = true
        openLibrary()

        assertEquals("Couldn't load smart playlists", view<TextView>(R.id.smart_playlist_message).text.toString())
        assertEquals(View.VISIBLE, view<View>(R.id.smart_playlist_message).visibility)
        // The rest of Library is still there, Playlists included
        assertTrue(view<View>(R.id.library_playlist_sector).parent != null)
    }

    @Test
    fun aFreshInstallPutsTheSectionAbovePlaylists() {
        val ids = LibraryRearrangementViewModel.arrangement(ApplicationProvider.getApplicationContext<Application>()).map { it.id }

        assertEquals(ids.indexOf(Constants.LIBRARY_SECTOR_PLAYLISTS) - 1, ids.indexOf(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS))
    }

    @Test
    fun aSavedArrangementGetsTheSectionAtTheEnd() {
        Preferences.setLibrarySectorList(saved(smartShown = null))

        val ids = LibraryRearrangementViewModel.arrangement(ApplicationProvider.getApplicationContext<Application>()).map { it.id }

        // Shares, newer still, follows it
        assertEquals(listOf(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, Constants.LIBRARY_SECTOR_SHARES), ids.takeLast(2))
    }

    @Test
    fun aHiddenSectionAsksTheServerNothing() {
        // Playlists hidden too: it asks for the smart ids, to leave smart playlists out of its own list
        Preferences.setLibrarySectorList(saved(smartShown = false, playlistsShown = false))
        openLibrary()

        assertEquals(0, fake.requests("/api/playlist").size)
    }

    /** The five sections saved before smart playlists existed, plus the smart one when [smartShown] isn't null. */
    private fun saved(smartShown: Boolean?, playlistsShown: Boolean = true): List<HomeSector> {
        val sectors = mutableListOf(
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS, "Artists", true, 3),
            HomeSector(Constants.LIBRARY_SECTOR_GENRES, "Genres", true, 4),
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", playlistsShown, 5),
        )
        if (smartShown != null) sectors += HomeSector(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, "Smart playlists", smartShown, 6)
        return sectors
    }
}

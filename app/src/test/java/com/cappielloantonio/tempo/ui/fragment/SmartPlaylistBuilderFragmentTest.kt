package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.model.GeneratorRow
import com.cappielloantonio.tempo.model.QueueInfo
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.smartplaylist.Card
import com.cappielloantonio.tempo.smartplaylist.CardValue
import com.cappielloantonio.tempo.smartplaylist.GeneratorRules
import com.cappielloantonio.tempo.smartplaylist.GeneratorRunner
import com.cappielloantonio.tempo.smartplaylist.Match
import com.cappielloantonio.tempo.smartplaylist.Order
import com.cappielloantonio.tempo.smartplaylist.Refresh
import com.cappielloantonio.tempo.smartplaylist.RulesForm
import com.cappielloantonio.tempo.smartplaylist.RulesReader
import com.cappielloantonio.tempo.smartplaylist.SmartFields
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.testing.callStatic
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.viewmodel.SmartPlaylistBuilderViewModel
import com.google.android.material.chip.ChipGroup
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.ExperimentalOkHttpApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor

/** The builder: generators made and edited on the device; Navidrome smart playlists view-only (spec §10.4–10.6). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistBuilderFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary
    private lateinit var runners: MockedStatic<GeneratorRunner>
    private val runner: GeneratorRunner = mock(GeneratorRunner::class.java)
    private val fake = FakeNavidrome()

    private val tango: JsonObject = JsonParser.parseString(
        """{"all":[{"any":[{"is":{"genre":"Latin"}},{"is":{"genre":"Tango"}},{"is":{"genre":"Milonga"}}]},
        {"inTheRange":{"year":[1941,1973]}},{"isNot":{"genre":"Electrotango"}},{"isNot":{"artist":"Gotan Project"}}],"sort":"random","limit":200}"""
    ).asJsonObject

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        library = InMemoryLibrary()
        library.answerInPlace()
        val api = fake.nativeApi()
        val direct = Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ api }, direct, direct, { 0L }))
        runners = mockStatic(GeneratorRunner::class.java)
        runners.`when`<GeneratorRunner> { callStatic(GeneratorRunner::class.java, "get") }.thenReturn(runner)
    }

    @After
    fun tearDown() {
        runners.close()
        fake.close()
        library.close()
        screen.close()
    }

    private fun f(key: String) = SmartFields.byKey(key)!!

    /** Runs the main thread's queue (a dialog's click lands there), waits for the database thread, then for what it posted. */
    private fun settle() {
        screen.idle()
        DatabaseWorker.read({ null }, null)
        screen.idle()
    }

    private fun open(args: Bundle? = null) {
        screen.launch()
        screen.open(R.id.smartPlaylistBuilderFragment, args)
        settle()
    }

    private fun openGenerator(id: Long) = open(Bundle().apply { putLong(Constants.GENERATOR_ID, id) })

    private fun openServer(id: String) = open(Bundle().apply { putString(Constants.SMART_PLAYLIST_ID, id) })

    private fun <V : View> view(id: Int): V = screen.page.requireView().findViewById(id)

    private fun viewModel() = ViewModelProvider(screen.page)[SmartPlaylistBuilderViewModel::class.java]

    private fun cards() = view<RecyclerView>(R.id.builder_conditions).adapter!!.itemCount

    private fun save() {
        view<View>(R.id.builder_save).performClick()
        settle()
    }

    private fun close() {
        view<View>(R.id.builder_close).performClick()
        screen.idle()
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun mine(rules: JsonObject = tango, public: Boolean = false, owner: String = "test", path: String = "") {
        fake.playlists += fake.playlist("p1", "Tango", rules = rules, owner = owner, path = path, public = public)
    }

    private val tangoForm = RulesForm(listOf(Card(SmartFields.byKey("genre")!!, Match.IS_ANY_OF, CardValue.Texts(listOf("Tango")))), Order.RANDOM, 200, Refresh.DEFAULT)

    private fun generator(name: String = "Tango", refresh: String = "START"): Long =
        screen.database.db.generatorDao().insert(GeneratorRow(serverId = "srv-1", user = "test", name = name, rules = GeneratorRules.write(tangoForm), refresh = refresh))

    private fun stored(id: Long) = screen.database.db.generatorDao().get(id)

    /** What the builder asked the runner, run against a fresh mock. */
    @Suppress("UNCHECKED_CAST")
    private fun asked(): GeneratorRunner {
        val into = mock(GeneratorRunner::class.java)
        mockingDetails(runner).invocations.filter { it.method.name == "later" }
            .forEach { (it.arguments[0] as java.util.function.Consumer<GeneratorRunner>).accept(into) }
        return into
    }

    private fun fillTango() {
        val vm = viewModel()
        vm.setName("Tango 1941–1973")
        vm.addCard(Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Latin", "Tango", "Milonga"))))
        vm.addCard(Card(f("year"), Match.BETWEEN, CardValue.Range(1941, 1973)))
        vm.addCard(Card(f("genre"), Match.IS_NONE_OF, CardValue.Texts(listOf("Electrotango"))))
        vm.addCard(Card(f("artist"), Match.IS_NONE_OF, CardValue.Texts(listOf("Gotan Project"))))
        screen.idle()
    }

    // ---- A new generator -------------------------------------------------------------------------

    @Test
    fun aNewPlaylistStartsEmptyWithRandomAndTwoHundred() {
        open()

        assertEquals("New smart playlist", view<TextView>(R.id.builder_title).text.toString())
        assertEquals(0, cards())
        assertEquals("Random", view<AutoCompleteTextView>(R.id.builder_order).text.toString())
        assertEquals("200 songs", view<AutoCompleteTextView>(R.id.builder_limit).text.toString())
        assertFalse(view<View>(R.id.builder_save).isEnabled)
    }

    @Test
    fun noVisibilitySwitch() {
        open()

        fun switches(view: View): Int = (view as? android.widget.CompoundButton)?.takeIf { it is androidx.appcompat.widget.SwitchCompat }?.let { 1 }
            ?: (view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).sumOf { switches(group.getChildAt(it)) } } ?: 0
        assertEquals("no Visible to other users switch", 0, switches(screen.page.requireView()))
    }

    @Test
    fun refreshDefaultsToEachStart() {
        open()

        assertEquals("Each time Tempo starts", view<AutoCompleteTextView>(R.id.builder_refresh).text.toString())
        val refresh = view<AutoCompleteTextView>(R.id.builder_refresh)
        assertEquals(listOf("When I ask", "Each time Tempo starts", "Once a day", "Once a week"), (0 until refresh.adapter.count).map { refresh.adapter.getItem(it).toString() })
    }

    @Test
    fun saveStaysDisabledUntilThereIsANameAndACompleteCard() {
        open()
        val vm = viewModel()

        vm.setName("Tango")
        screen.idle()
        assertFalse(view<View>(R.id.builder_save).isEnabled)

        view<View>(R.id.builder_add_condition).performClick()
        screen.idle()
        assertEquals(1, cards())
        assertFalse(view<View>(R.id.builder_save).isEnabled)

        vm.updateCard(0, Card(f("genre"), Match.IS_ANY_OF, CardValue.Texts(listOf("Tango"))))
        screen.idle()
        assertTrue(view<View>(R.id.builder_save).isEnabled)
    }

    @Test
    fun savingANewGeneratorStoresAndGeneratesIt() {
        open()
        fillTango()

        save()

        val row = screen.database.db.generatorDao().all("srv-1", "test").single()
        assertEquals("Tango 1941–1973", row.name)
        assertEquals("START", row.refresh)
        val sent = JsonParser.parseString(row.rules).asJsonObject
        assertEquals(tango, sent)
        assertTrue("nothing goes to the server", fake.requests("/api/playlist").none { it.method == "POST" })
        org.mockito.Mockito.verify(asked()).run(row.id, GeneratorRunner.Trigger.SAVED_NEW, false)
        assertNotEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
    }

    @Test
    fun limitOtherIsCappedAt5000() {
        open()
        val limit = view<AutoCompleteTextView>(R.id.builder_limit)

        limit.onItemClickListener.onItemClick(null, null, limit.adapter.count - 1, 0)
        screen.idle()
        dialog().findViewById<EditText>(R.id.chip_input)!!.setText("9000")
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        assertEquals(5000, viewModel().generatorState!!.form.limit)
    }

    @Test
    fun genreChipsOfferTheLibrarysGenres() {
        library.seed {
            genre("g1", "Tango")
            genre("g2", "Milonga")
        }
        open()
        view<View>(R.id.builder_add_condition).performClick()
        screen.idle()
        val card = view<RecyclerView>(R.id.builder_conditions).findViewHolderForAdapterPosition(0)!!.itemView

        card.findViewById<ChipGroup>(R.id.condition_chips).findViewById<View>(R.id.condition_add_chip).performClick()
        library.idle()
        screen.idle()

        val input = dialog().findViewById<AutoCompleteTextView>(R.id.chip_input)!!
        val offered = (0 until input.adapter.count).map { input.adapter.getItem(it).toString() }
        assertEquals(listOf("Milonga", "Tango"), offered)
    }

    @Test
    fun aValueTypedBeforeTheMatchChangesIsKept() {
        // Review finding 2: the card's own copy wasn't updated by typing, so a new match wrote the old (empty) value
        open()
        viewModel().addCard(Card(f("year"), Match.IS, null))
        screen.idle()
        val card = view<RecyclerView>(R.id.builder_conditions).findViewHolderForAdapterPosition(0)!!.itemView

        card.findViewById<TextView>(R.id.condition_text).text = "1950"
        val match = card.findViewById<AutoCompleteTextView>(R.id.condition_match)
        match.onItemClickListener.onItemClick(null, null, f("year").matches.indexOf(Match.AFTER), 0)
        screen.idle()

        assertEquals(Card(f("year"), Match.AFTER, CardValue.Number(1950)), viewModel().generatorState!!.form.cards.single())
    }

    @Test
    fun theOrderAndLimitMenusAlwaysOfferEveryChoice() {
        // Review finding 4: a menu filtered by its own text (restored after rotation) mapped a tap on the
        // one entry left to the first choice
        open()
        val limit = view<AutoCompleteTextView>(R.id.builder_limit)
        val order = view<AutoCompleteTextView>(R.id.builder_order)

        (limit.adapter as android.widget.Filterable).filter.filter("200 songs")
        (order.adapter as android.widget.Filterable).filter.filter("Random")
        screen.idle()

        assertEquals(7, limit.adapter.count)
        // The 8 orders of spec §10.4 (not Navidrome's "as the server sorts")
        assertEquals(8, order.adapter.count)
    }

    @Test
    fun editsSurviveRotation() {
        open()
        fillTango()

        screen.recreate()
        settle()

        assertEquals("Tango 1941–1973", view<TextView>(R.id.builder_name_input).text.toString())
        assertEquals(4, cards())
    }

    // ---- The prompts after a rotation (v1 review FRAG-6) ----------------------------------------
    // Plain dialogs were gone after a rotation, the text typed with them; the date picker came back
    // without its listener and dropped the date

    @Test
    fun aValueBeingTypedSurvivesARotationAndIsAdded() {
        open()
        viewModel().addCard(Card(f("genre"), f("genre").matches.first(), null))
        screen.idle()
        view<RecyclerView>(R.id.builder_conditions).findViewHolderForAdapterPosition(0)!!.itemView
            .findViewById<ChipGroup>(R.id.condition_chips).findViewById<View>(R.id.condition_add_chip).performClick()
        screen.idle()
        dialog().findViewById<AutoCompleteTextView>(R.id.chip_input)!!.setText("Tango")

        screen.recreate()
        settle()

        val input = dialog().findViewById<AutoCompleteTextView>(R.id.chip_input)!!
        assertEquals("Tango", input.text.toString())
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()
        assertEquals(CardValue.Texts(listOf("Tango")), viewModel().generatorState!!.form.cards.single().value)
    }

    @Test
    fun aLimitBeingTypedSurvivesARotation() {
        open()
        val limit = view<AutoCompleteTextView>(R.id.builder_limit)
        limit.onItemClickListener.onItemClick(null, null, limit.adapter.count - 1, 0)
        screen.idle()
        dialog().findViewById<EditText>(R.id.chip_input)!!.setText("300")

        screen.recreate()
        settle()

        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()
        assertEquals(300, viewModel().generatorState!!.form.limit)
    }

    @Test
    fun theDiscardPromptSurvivesARotationAndStillLeaves() {
        openGenerator(generator())
        viewModel().setName("Changed")
        screen.idle()
        close()

        screen.recreate()
        settle()

        assertTrue(dialog().isShowing)
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()
        assertTrue(screen.destination != R.id.smartPlaylistBuilderFragment)
    }

    @Test
    fun aDatePickedAfterARotationIsKept() {
        open()
        val card = Card(f("dateadded"), Match.AFTER_DATE, CardValue.Date(java.time.LocalDate.of(2020, 1, 1)))
        viewModel().addCard(card)
        screen.idle()
        (screen.page as com.cappielloantonio.tempo.ui.fragment.SmartPlaylistBuilderFragment).onPickDate(0, card)
        screen.idle()
        // So only the picker's answer can bring 2020 back
        viewModel().updateCard(0, Card(f("dateadded"), Match.AFTER_DATE, CardValue.Date(java.time.LocalDate.of(2024, 6, 1))))

        screen.recreate()
        settle()

        val picker = screen.page.childFragmentManager.findFragmentByTag("smart_date") as com.google.android.material.datepicker.MaterialDatePicker<*>
        picker.requireDialog().findViewById<View>(com.google.android.material.R.id.confirm_button).performClick()
        screen.idle()
        assertEquals(CardValue.Date(java.time.LocalDate.of(2020, 1, 1)), viewModel().generatorState!!.form.cards.single().value)
    }

    // ---- Editing a generator ---------------------------------------------------------------------

    @Test
    fun editingOpensTheGeneratorsRules() {
        val id = generator(refresh = "WEEKLY")
        openGenerator(id)

        assertEquals("Edit smart playlist", view<TextView>(R.id.builder_title).text.toString())
        assertEquals("Tango", view<TextView>(R.id.builder_name_input).text.toString())
        assertEquals(1, cards())
        assertEquals("Once a week", view<AutoCompleteTextView>(R.id.builder_refresh).text.toString())
        assertEquals(View.GONE, view<View>(R.id.builder_locked_reason).visibility)
    }

    @Test
    fun closingAnUntouchedGeneratorAsksNothing() {
        openGenerator(generator())

        close()

        assertNotEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun closingAfterAChangeAsksToDiscard() {
        openGenerator(generator())
        viewModel().setName("Changed")
        screen.idle()

        close()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test
    fun renamingOnlyDoesntRegenerate() {
        val id = generator()
        openGenerator(id)
        viewModel().setName("Milonga")
        viewModel().setGeneratorRefresh(com.cappielloantonio.tempo.smartplaylist.GeneratorRefresh.DAILY)
        screen.idle()

        save()

        assertEquals("Milonga", stored(id).name)
        assertEquals("DAILY", stored(id).refresh)
        assertTrue(mockingDetails(runner).invocations.none { it.method.name == "later" })
        screen.media.verify { MediaManager.runInBackground(org.mockito.ArgumentMatchers.any()) }
    }

    @Test
    fun savingChangedRulesElsewhereRegeneratesAtOnce() {
        val id = generator()
        openGenerator(id)
        viewModel().addCard(Card(f("year"), Match.AFTER, CardValue.Number(1950)))
        screen.idle()

        save()

        assertEquals(2, RulesReader.readGenerator(stored(id).rules).cards.size)
        org.mockito.Mockito.verify(asked()).run(id, GeneratorRunner.Trigger.SAVED_EDIT, false)
    }

    @Test
    fun savingChangedRulesOfThePlayingQueueAsksFirst() {
        val id = generator()
        screen.database.db.queueListDao().insert(QueueInfo("gq").apply { sourceType = "GENERATOR"; sourceId = id.toString() })
        screen.store.edit().putString("current_queue_id", "gq").apply()
        openGenerator(id)
        viewModel().addCard(Card(f("year"), Match.AFTER, CardValue.Number(1950)))
        screen.idle()

        save()

        assertTrue(dialog().isShowing)
        assertEquals(1, RulesReader.readGenerator(stored(id).rules).cards.size)
        assertTrue(mockingDetails(runner).invocations.none { it.method.name == "later" })

        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()

        assertEquals(2, RulesReader.readGenerator(stored(id).rules).cards.size)
        org.mockito.Mockito.verify(asked()).run(id, GeneratorRunner.Trigger.SAVED_EDIT, true)
    }

    @Test
    fun cancellingTheReplaceKeepsTheBuilderOpenWithTheEdits() {
        val id = generator()
        screen.database.db.queueListDao().insert(QueueInfo("gq").apply { sourceType = "GENERATOR"; sourceId = id.toString() })
        screen.store.edit().putString("current_queue_id", "gq").apply()
        openGenerator(id)
        viewModel().addCard(Card(f("year"), Match.AFTER, CardValue.Number(1950)))
        screen.idle()
        save()

        dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        settle()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertEquals(2, cards())
        assertEquals(1, RulesReader.readGenerator(stored(id).rules).cards.size)
    }

    // ---- Navidrome smart playlists: view-only ----------------------------------------------------

    @Test
    fun aServerPlaylistOpensViewOnly() {
        mine()
        openServer("p1")

        assertEquals("Smart playlist", view<TextView>(R.id.builder_title).text.toString())
        assertEquals("Made in another app. View only.", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertEquals("Tango", view<TextView>(R.id.builder_name_input).text.toString())
        assertFalse(view<View>(R.id.builder_name_input).isEnabled)
        assertFalse(view<View>(R.id.builder_add_condition).isEnabled)
        assertFalse(view<View>(R.id.builder_order).isEnabled)
        assertEquals(View.GONE, view<View>(R.id.builder_save).visibility)
        assertEquals(4, cards())
    }

    @Test
    fun anotherUsersPlaylistSaysWhose() {
        mine(owner = "admin")
        openServer("p1")

        assertEquals("Owned by admin", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertFalse(view<View>(R.id.builder_name_input).isEnabled)
    }

    @Test
    fun aFileMadePlaylistSaysToEditItOnTheServer() {
        mine(path = "/music/playlists/tango.nsp")
        openServer("p1")

        assertEquals("Can only be edited on the server", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertFalse(view<View>(R.id.builder_name_input).isEnabled)
    }

    @Test
    fun rulesThatDontFitShowTheOutline() {
        mine(rules = JsonParser.parseString("""{"any":[{"is":{"genre":"Tango"}},{"is":{"artist":"Pugliese"}}]}""").asJsonObject)
        openServer("p1")

        assertEquals(View.GONE, view<View>(R.id.builder_conditions).visibility)
        val outline = view<TextView>(R.id.builder_outline)
        assertEquals(View.VISIBLE, outline.visibility)
        assertTrue(outline.text.toString(), outline.text.contains("Any of") && outline.text.contains("Genre is Tango"))
    }

    @Test
    fun closingAServerPlaylistAsksNothing() {
        mine()
        openServer("p1")

        close()

        assertNotEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun theBuilderShowsTheRulesAsTheyAreNowOnTheServer() {
        // Review finding 9: a kept list could be days behind another app's edit
        mine()
        SmartPlaylistRepository.get().whenIdsKnown { }
        fake.playlists.single().add("rules", JsonParser.parseString("""{"all":[{"is":{"loved":true}}]}"""))

        openServer("p1")

        assertEquals(1, cards())
    }
}

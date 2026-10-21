package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.widget.AutoCompleteTextView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.library.db.GenreRow
import com.cappielloantonio.tempo.navidrome.Credentials
import com.cappielloantonio.tempo.navidrome.NativeApi
import com.cappielloantonio.tempo.navidrome.NativeApiTest
import com.cappielloantonio.tempo.smartplaylist.Card
import com.cappielloantonio.tempo.smartplaylist.CardValue
import com.cappielloantonio.tempo.smartplaylist.Match
import com.cappielloantonio.tempo.smartplaylist.SmartFields
import com.cappielloantonio.tempo.smartplaylist.SmartPlaylistRepository
import com.cappielloantonio.tempo.subsonic.BackgroundLane
import com.cappielloantonio.tempo.subsonic.SubsonicHttpClient
import com.cappielloantonio.tempo.testing.FakeNavidrome
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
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
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor

/** The smart playlist builder (spec §4, §6; mockup builder.html panel 3). */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@OptIn(ExperimentalOkHttpApi::class)
class SmartPlaylistBuilderFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary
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
        val api = NativeApi(
            client = SubsonicHttpClient.nativeClient(SubsonicHttpClient.connections(), BackgroundLane()),
            baseUrl = { fake.baseUrl },
            credentials = { Credentials("test", "test") },
            tokens = NativeApiTest.MemoryTokens(),
            subsonicParams = { emptyMap() },
            serverVersion = { "dev" },
        )
        val direct = Executor { it.run() }
        SmartPlaylistRepository.install(SmartPlaylistRepository({ api }, direct, direct, { 0L }, { }))
    }

    @After
    fun tearDown() {
        fake.close()
        library.close()
        screen.close()
    }

    private fun f(key: String) = SmartFields.byKey(key)!!

    private fun open(id: String? = null) {
        screen.launch()
        screen.open(R.id.smartPlaylistBuilderFragment, id?.let { Bundle().apply { putString(Constants.SMART_PLAYLIST_ID, it) } })
        screen.idle()
    }

    private fun <V : View> view(id: Int): V = screen.page.requireView().findViewById(id)

    private fun viewModel() = ViewModelProvider(screen.page)[SmartPlaylistBuilderViewModel::class.java]

    private fun cards() = view<RecyclerView>(R.id.builder_conditions).adapter!!.itemCount

    private fun save() {
        view<View>(R.id.builder_save).performClick()
        screen.idle()
    }

    private fun close() {
        view<View>(R.id.builder_close).performClick()
        screen.idle()
    }

    private fun snackbar(): String? =
        screen.activity.window.decorView.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()

    private fun mine(rules: JsonObject = tango, public: Boolean = false, owner: String = "test", path: String = "") {
        fake.playlists += fake.playlist("p1", "Tango", rules = rules, owner = owner, path = path, public = public)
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
    fun savingTheTangoExamplePostsTheSpecsRulesAndOpensThePlaylist() {
        open()
        fillTango()

        save()

        val sent = JsonParser.parseString(fake.requests("/api/playlist").single { it.method == "POST" }.body.clone().readUtf8()).asJsonObject
        assertEquals(tango, sent["rules"])
        assertEquals("Tango 1941–1973", sent["name"].asString)
        assertEquals(R.id.playlistPageFragment, screen.destination)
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

        val input = (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<AutoCompleteTextView>(R.id.chip_input)!!
        val offered = (0 until input.adapter.count).map { input.adapter.getItem(it).toString() }
        assertEquals(listOf("Milonga", "Tango"), offered)
    }

    @Test
    fun editingOpensTheCardsFromTheServersRules() {
        mine()
        open("p1")

        assertEquals("Edit smart playlist", view<TextView>(R.id.builder_title).text.toString())
        assertEquals("Tango", view<TextView>(R.id.builder_name_input).text.toString())
        assertEquals(4, cards())
        assertEquals(View.GONE, view<View>(R.id.builder_locked_reason).visibility)
    }

    @Test
    fun closingAnUntouchedPlaylistAsksNothing() {
        mine()
        open("p1")

        close()

        assertNotEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun closingAfterAChangeAsksToDiscard() {
        mine()
        open("p1")
        viewModel().setName("Changed")
        screen.idle()

        close()

        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
    }

    @Test
    fun aRefusedSaveKeepsEverythingAndSaysWhy() {
        mine()
        open("p1")
        viewModel().setName("Changed")
        screen.idle()
        fake.refuseNext("/api/playlist/p1", 404, """{"error":"playlist not found"}""")

        save()

        assertTrue(snackbar()!!.contains("playlist not found"))
        assertEquals(R.id.smartPlaylistBuilderFragment, screen.destination)
        assertEquals("Changed", view<TextView>(R.id.builder_name_input).text.toString())
        assertEquals(4, cards())
    }

    @Test
    fun anotherUsersPlaylistIsReadOnlyAndSaysWhose() {
        mine(owner = "admin")
        open("p1")

        assertEquals("Owned by admin", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertFalse(view<View>(R.id.builder_name_input).isEnabled)
        assertFalse(view<View>(R.id.builder_add_condition).isEnabled)
        assertFalse(view<View>(R.id.builder_order).isEnabled)
        assertFalse(view<View>(R.id.builder_save).isEnabled)
        assertEquals(4, cards())
    }

    @Test
    fun aFileMadePlaylistSaysToEditItOnTheServer() {
        mine(path = "/music/playlists/tango.nsp")
        open("p1")

        assertEquals("Made from a file on the server; edit it there", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertFalse(view<View>(R.id.builder_name_input).isEnabled)
    }

    @Test
    fun rulesThatDontFitShowTheOutlineButStillAllowRename() {
        mine(rules = JsonParser.parseString("""{"any":[{"is":{"genre":"Tango"}},{"is":{"artist":"Pugliese"}}]}""").asJsonObject)
        open("p1")

        assertEquals("Uses rules Tempo can't edit", view<TextView>(R.id.builder_locked_reason).text.toString())
        assertTrue(view<View>(R.id.builder_name_input).isEnabled)
        assertEquals(View.GONE, view<View>(R.id.builder_conditions).visibility)
        val outline = view<TextView>(R.id.builder_outline)
        assertEquals(View.VISIBLE, outline.visibility)
        assertTrue(outline.text.toString(), outline.text.contains("Any of") && outline.text.contains("Genre is Tango"))
    }

    @Test
    fun thePrivacyNoteShowsForAPublicPlaylistUsingRatings() {
        mine(rules = JsonParser.parseString("""{"all":[{"gt":{"rating":3}}]}""").asJsonObject, public = true)
        open("p1")

        assertEquals(View.VISIBLE, view<View>(R.id.builder_privacy_note).visibility)

        viewModel().setPublic(false)
        screen.idle()
        assertEquals(View.GONE, view<View>(R.id.builder_privacy_note).visibility)
    }
}

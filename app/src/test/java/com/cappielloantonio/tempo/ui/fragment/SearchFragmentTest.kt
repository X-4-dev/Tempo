package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.database.DatabaseWorker
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.model.Download
import com.cappielloantonio.tempo.search.SearchScope
import com.cappielloantonio.tempo.search.SearchType
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.smartplaylist.GeneratorStore
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.SearchFilterSheet
import com.cappielloantonio.tempo.ui.dialog.SearchSmartSheet
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.SearchViewModel
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.eq
import org.robolectric.annotation.SQLiteMode
import org.robolectric.fakes.RoboMenuItem

/** The unified search page in the running app (Robolectric, MainActivity) over a synced library. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class SearchFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private var library: InMemoryLibrary? = null

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
    }

    @After
    fun tearDown() {
        library?.close()
        screen.close()
    }

    /** Kind of Blue (Blue in Green, So What) by Miles Davis, and Nina Simone. */
    private fun synced() {
        screen.launch()
        library = InMemoryLibrary().also { lib ->
            lib.seed {
                artist(ArtistRow(id = "miles", name = "Miles Davis", sortName = "miles davis", albumCount = 1))
                artist(ArtistRow(id = "nina", name = "Nina Simone", sortName = "nina simone"))
                album(AlbumRow(id = "kob", name = "Kind of Blue", sortName = "kind of blue", albumArtist = "Miles Davis", albumArtistId = "miles"))
                song(SongRow(id = "s1", albumId = "kob", title = "Blue in Green", sortTitle = "blue in green", artist = "Miles Davis", artistId = "miles", duration = 300))
                song(SongRow(id = "s2", albumId = "kob", title = "So What", sortTitle = "so what", artist = "Miles Davis", artistId = "miles", duration = 560))
            }
        }
    }

    private fun openSearch(args: Bundle? = null) {
        screen.open(R.id.searchFragment, args)
        settle()
    }

    // The list adapters filter on a background thread and post back: a few rounds of idling
    private fun settle() {
        repeat(4) {
            screen.idleFor(SearchViewModel.TYPING_DELAY_MS)
            Thread.sleep(20)
            screen.idle()
        }
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun type(text: String) {
        (view(R.id.search_input) as EditText).setText(text)
        settle()
    }

    /** Every text the result list shows, top to bottom. */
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

    /** The row of the list showing [text]. */
    private fun row(text: String): View {
        val list = view(R.id.search_results) as RecyclerView
        shown()
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            fun has(v: View): Boolean = (v is TextView && v.text.toString() == text) || (v is ViewGroup && (0 until v.childCount).any { has(v.getChildAt(it)) })
            if (has(child)) return child
        }
        throw AssertionError("no row shows \"$text\" in ${shown()}")
    }

    private fun chip(group: Int, text: String): Chip {
        val chips = view(group) as ChipGroup
        return (0 until chips.childCount).map { chips.getChildAt(it) as Chip }.first { it.text.toString() == text }
    }

    /** Y7: the page's rows were recycled with the activity already destroyed, and Glide threw. */
    @Test
    fun aRotationWithSongResultsShownKeepsThem() {
        synced()
        openSearch()
        type("blue")
        // Drawn, so the list has rows to recycle when the page goes
        assertTrue(shown().toString(), "Blue in Green" in shown())

        screen.recreate()
        settle()

        assertTrue(shown().toString(), "Blue in Green" in shown())
    }

    @Test
    fun typingShowsLiveResultsFromTheLocalCopy() {
        synced()
        openSearch()

        type("blue")

        val texts = shown()
        assertTrue(texts.toString(), texts.containsAll(listOf("Albums", "Kind of Blue", "Songs", "Blue in Green")))
        assertFalse("Nina Simone" in texts)
        assertEquals("nothing asked of the server", 0, screen.server.count("search3"))
    }

    @Test
    fun aNameTypedInFullIsTheTopResult() {
        synced()
        openSearch()

        type("miles davis")

        val texts = shown()
        assertEquals("TOP RESULT", texts.first().uppercase())
        assertEquals("Miles Davis", texts[1])
    }

    @Test
    fun theStartPageShowsRecentSearchesAndWaysToBrowse() {
        synced()
        com.cappielloantonio.tempo.util.Preferences.setSearchRecents("""[{"kind":"QUERY","id":"zappa","title":"zappa"}]""")
        openSearch()

        val texts = shown()
        assertTrue(texts.toString(), texts.containsAll(listOf("Recent", "zappa", "Browse", "Starred", "Downloaded")))
    }

    // P10: a tapped song is remembered, and a new recent rebuilt the results: the list went back to its top
    @Test
    fun aSongTappedInTheResultsLeavesTheListAsItIs() {
        synced()
        openSearch()
        type("blue")
        val adapter = (view(R.id.search_results) as RecyclerView).adapter

        row("Blue in Green").performClick()
        settle()

        assertTrue(Preferences.getSearchRecents()!!.contains("\"s1\""))
        org.junit.Assert.assertSame(adapter, (view(R.id.search_results) as RecyclerView).adapter)
    }

    // The same for the top genres, which only the start page shows: a late answer rebuilt the results
    @Test
    fun theTopGenresAnsweringLateLeaveTheResultsAsTheyAre() {
        synced()
        openSearch()
        type("blue")
        val adapter = (view(R.id.search_results) as RecyclerView).adapter
        val model = SearchFragment::class.java.getDeclaredField("viewModel").apply { isAccessible = true }.get(screen.page)
        val genres = SearchViewModel::class.java.getDeclaredField("topGenres").apply { isAccessible = true }.get(model)

        @Suppress("UNCHECKED_CAST")
        (genres as androidx.lifecycle.MutableLiveData<List<String>>).value = listOf("Jazz")
        settle()

        org.junit.Assert.assertSame(adapter, (view(R.id.search_results) as RecyclerView).adapter)
    }

    @Test
    fun anAlbumOpenedFromTheResultsIsRemembered() {
        synced()
        openSearch()
        type("kind")

        row("Kind of Blue").performClick()
        screen.idle()

        assertEquals(R.id.albumPageFragment, screen.destination)
        assertTrue(Preferences.getSearchRecents()!!.contains("\"kob\""))
    }

    // ---- Back from a result (v1 review FRAG-5) -----------------------------------------------------

    private fun keyboardUp(): Boolean {
        val keyboard = screen.activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        return org.robolectric.Shadows.shadowOf(keyboard).isSoftInputVisible
    }

    @Test
    fun comingBackFromAResultDoesNotOpenTheKeyboardAgain() {
        synced()
        openSearch()
        assertTrue("the first opening asks for the keyboard", keyboardUp())
        type("kind")

        row("Kind of Blue").performClick()
        screen.idle()
        assertEquals(R.id.albumPageFragment, screen.destination)
        assertFalse(keyboardUp())

        screen.activity.onBackPressedDispatcher.onBackPressed()
        settle()

        assertEquals(R.id.searchFragment, screen.destination)
        assertFalse(keyboardUp())
    }

    @Test
    fun comingBackFromAResultDoesNotOpenTheFilterSheetAgain() {
        synced()
        openSearch(Bundle().apply {
            putSerializable(Constants.SEARCH_PRESET, com.cappielloantonio.tempo.search.SearchSpec())
            putBoolean(Constants.SEARCH_OPEN_FILTERS, true)
        })
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        sheet.dismiss()
        settle()
        type("kind")

        row("Kind of Blue").performClick()
        screen.idle()
        screen.activity.onBackPressedDispatcher.onBackPressed()
        settle()

        assertEquals(R.id.searchFragment, screen.destination)
        assertEquals(null, screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG))
    }

    @Test
    fun theSongsChipListsSongsAndPlaysThemAll() {
        synced()
        openSearch()
        type("blue")

        chip(R.id.search_type_chips, "Songs").performClick()
        settle()
        assertTrue(shown().toString(), shown().contains("1 song · Best match"))

        view(R.id.search_results).findViewById<View>(R.id.search_summary_play).performClick()
        settle()

        screen.media.verify { MediaManager.startQueue(any(), anyList<Child>(), eq(0), any()) }
    }

    @Test
    fun theDownloadsSearchLooksOnlyAtTheDownloadsUntilTheChipIsRemoved() {
        screen.database.db.downloadDao().insert(Download("s2").apply { downloadState = 1 })
        DatabaseWorker.read({ null }, null)
        synced()
        openSearch(Bundle().apply { putSerializable(Constants.SEARCH_SCOPE, SearchScope.downloads("Downloads")) })

        val scope = view(R.id.search_scope_chip) as Chip
        assertEquals(View.VISIBLE, scope.visibility)
        assertEquals("Downloads", scope.text.toString())

        type("what")
        assertTrue(shown().toString(), "So What" in shown())
        type("blue")
        assertFalse("Blue in Green" in shown())
        assertTrue(shown().toString(), "Search “blue” in the whole library" in shown())

        scope.performCloseIconClick()
        settle()
        assertEquals(View.GONE, scope.visibility)
        assertTrue(shown().toString(), "Blue in Green" in shown())
    }

    @Test
    fun theFilterSheetAppliesItsChoicesAsRemovableChips() {
        synced()
        openSearch()
        type("blue")

        view(R.id.search_filters_chip).performClick()
        settle()
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        val starred = (sheet.requireView().findViewById<ChipGroup>(R.id.filters_show_only)).getChildAt(0) as Chip
        starred.performClick()
        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()

        assertEquals(View.VISIBLE, view(R.id.search_active_filters_scroll).visibility)
        assertEquals("Starred", chip(R.id.search_active_filters, "Starred").text.toString())
        assertEquals("Filters · 1", (view(R.id.search_filters_chip) as Chip).text.toString())

        chip(R.id.search_active_filters, "Starred").performCloseIconClick()
        settle()
        assertEquals(View.GONE, view(R.id.search_active_filters_scroll).visibility)
    }

    private fun sheetChip(sheet: SearchFilterSheet, group: Int, text: String): Chip {
        val chips = sheet.requireView().findViewById<ChipGroup>(group)
        return (0 until chips.childCount).map { chips.getChildAt(it) as Chip }.first { it.text.toString() == text }
    }

    @Test
    fun moodVocalsAndBpmSetFilters() {
        // AudioMuse's mood, vocals and BPM filters (spec 2026-11-09 T2): moods from the local copy, vocals, a BPM preset
        synced()
        library!!.seed { value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_MOOD, "happy") }
        openSearch()
        type("blue")
        view(R.id.search_filters_chip).performClick()
        settle()
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        assertEquals(View.VISIBLE, sheet.requireView().findViewById<View>(R.id.filters_moods).visibility)
        // Each of the three has its own title (owner, 2026-11-10: "Mood", not "Sound")
        fun title(id: Int) = sheet.requireView().findViewById<android.widget.TextView>(id)
        assertEquals(listOf("Mood", "Vocals", "BPM"), listOf(R.id.filters_moods_title, R.id.filters_vocals_title, R.id.filters_bpm_title).map { title(it).text.toString() })
        assertEquals(View.VISIBLE, title(R.id.filters_moods_title).visibility)

        sheetChip(sheet, R.id.filters_moods, "Happy").performClick()
        sheetChip(sheet, R.id.filters_vocals, "Female").performClick()
        sheetChip(sheet, R.id.filters_bpm, "Medium (90–120)").performClick()
        assertEquals("90", sheet.requireView().findViewById<EditText>(R.id.filters_bpm_from).text.toString())
        // Another choice after them keeps them
        (sheet.requireView().findViewById<ChipGroup>(R.id.filters_show_only).getChildAt(0) as Chip).performClick()
        // A second preset replaces the first
        sheetChip(sheet, R.id.filters_bpm, "Fast (over 120)").performClick()
        sheetChip(sheet, R.id.filters_bpm, "Medium (90–120)").performClick()
        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()

        val filters = androidx.lifecycle.ViewModelProvider(screen.page).get(SearchViewModel::class.java).current().filters
        assertEquals(setOf("happy"), filters.moods)
        assertEquals(setOf("female"), filters.vocals)
        assertEquals(90 to 120, filters.bpmFrom to filters.bpmTo)
        assertTrue(filters.starred)
        assertEquals("90–120 BPM", chip(R.id.search_active_filters, "90–120 BPM").text.toString())
    }

    private fun openSheet(): SearchFilterSheet {
        openSearch()
        type("blue")
        view(R.id.search_filters_chip).performClick()
        settle()
        return screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
    }

    private fun chipTexts(group: ViewGroup): List<String> =
        (0 until group.childCount).mapNotNull { (group.getChildAt(it) as? Chip)?.text?.toString() }

    /** Every chip text in the open family's panel, in order. */
    private fun panelChips(sheet: SearchFilterSheet): List<String> {
        val panel = sheet.requireView().findViewById<ViewGroup>(R.id.filters_genre_panel)
        return (0 until panel.childCount).map { panel.getChildAt(it) }.filterIsInstance<ChipGroup>().flatMap(::chipTexts)
    }

    @Test
    fun soundGenresShowTheFamiliesThenTheOpenOnesSubgenres() {
        // Layout A (owner 2026-11-22): families; tapping one opens it; a chosen subgenre shows its specifics
        synced()
        library!!.seed {
            genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false), Triple("Hard Bop", "Bebop", false), Triple("Blues", null, false), Triple("Polka", null, false))
            soundGenres("s1", "Jazz", "Bebop", "Hard Bop")
            soundGenres("s2", "Blues")
            soundSource()
        }
        library!!.db.syncDao().recountGenres()
        val sheet = openSheet()
        val genres = sheet.requireView().findViewById<ChipGroup>(R.id.filters_genres)
        // Families in name order, none without songs (Polka)
        assertEquals(listOf("Blues", "Jazz"), chipTexts(genres))
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_genre_panel).visibility)

        sheetChip(sheet, R.id.filters_genres, "Jazz").performClick()
        settle()
        assertEquals(listOf("All Jazz", "Bebop"), panelChips(sheet))

        val panel = sheet.requireView().findViewById<ViewGroup>(R.id.filters_genre_panel)
        ((0 until panel.childCount).map { panel.getChildAt(it) }.filterIsInstance<ChipGroup>().first().let { g ->
            (0 until g.childCount).map { g.getChildAt(it) as Chip }.first { it.text.toString() == "Bebop" }
        }).performClick()
        settle()
        assertEquals(listOf("All Jazz", "Bebop", "Hard Bop"), panelChips(sheet))
        assertEquals("Bebop", sheet.requireView().findViewById<TextView>(R.id.filters_genre_chosen).text.toString())
        assertEquals(listOf("Blues", "Jazz •"), chipTexts(genres))

        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()
        val filters = androidx.lifecycle.ViewModelProvider(screen.page).get(SearchViewModel::class.java).current().filters
        assertEquals(setOf("Bebop"), filters.genres)
    }

    @Test
    fun beforeTheSwitchTheGenresAreFlat() {
        synced()
        library!!.seed {
            genre("g-jazz", "Jazz")
            genreTree(Triple("Jazz", null, false), Triple("Bebop", "Jazz", false))
        }
        val sheet = openSheet()
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_genre_panel).visibility)
        val chips = sheet.requireView().findViewById<ChipGroup>(R.id.filters_genres)
        assertTrue(chipTexts(chips).none { it.endsWith("•") })
        assertTrue((0 until chips.childCount).all { !(chips.getChildAt(it) as Chip).isCloseIconVisible })
    }

    @Test
    fun instrumentsAreTheTwelveMostCommonThenMore() {
        synced()
        library!!.seed {
            for (i in 1..13) {
                label(com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT, "Instrument $i", songCount = 100 - i)
                value("s1", com.cappielloantonio.tempo.library.db.SongValueRow.KIND_INSTRUMENT, "instrument $i")
            }
        }
        val sheet = openSheet()
        val group = sheet.requireView().findViewById<ChipGroup>(R.id.filters_instruments)
        assertEquals(View.VISIBLE, sheet.requireView().findViewById<View>(R.id.filters_instruments_title).visibility)
        assertEquals((1..12).map { "Instrument $it" } + "More instruments", chipTexts(group))

        sheetChip(sheet, R.id.filters_instruments, "More instruments").performClick()
        assertEquals((1..13).map { "Instrument $it" }, chipTexts(group))
        sheetChip(sheet, R.id.filters_instruments, "Instrument 13").performClick()
        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()

        val filters = androidx.lifecycle.ViewModelProvider(screen.page).get(SearchViewModel::class.java).current().filters
        assertEquals(setOf("instrument 13"), filters.instruments)
        assertEquals("Instrument 13", chip(R.id.search_active_filters, "Instrument 13").text.toString())
    }

    @Test
    fun aBpmRangeTypedInTheSheetIsTurnedRoundWhenShown() {
        synced()
        openSearch()
        type("blue")
        view(R.id.search_filters_chip).performClick()
        settle()
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        // No mood in the library: the mood chips aren't shown
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_moods).visibility)
        // and nor is their title; vocals and BPM keep theirs
        assertEquals(View.GONE, sheet.requireView().findViewById<View>(R.id.filters_moods_title).visibility)
        assertEquals(View.VISIBLE, sheet.requireView().findViewById<View>(R.id.filters_vocals_title).visibility)

        sheet.requireView().findViewById<EditText>(R.id.filters_bpm_from).setText("130")
        sheet.requireView().findViewById<EditText>(R.id.filters_bpm_to).setText("100")
        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()

        assertEquals("100–130 BPM", chip(R.id.search_active_filters, "100–130 BPM").text.toString())
    }

    @Test
    fun aYearRangeTypedInTheSheetFiltersAndShowsAsOneChip() {
        synced()
        openSearch()
        type("blue")

        view(R.id.search_filters_chip).performClick()
        settle()
        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        // Typed the wrong way round: turned round when shown
        sheet.requireView().findViewById<EditText>(R.id.filters_year_from).setText("1989")
        sheet.requireView().findViewById<EditText>(R.id.filters_year_to).setText("1950")
        sheet.requireView().findViewById<View>(R.id.filters_show).performClick()
        settle()

        assertEquals("1950–1989", chip(R.id.search_active_filters, "1950–1989").text.toString())
        assertEquals("Filters · 1", (view(R.id.search_filters_chip) as Chip).text.toString())
    }

    @Test
    fun aHintGoesAsSoonAsTheWordsItAskedForAreBeingSearched() {
        synced()
        openSearch()
        chip(R.id.search_type_chips, "Songs").performClick()
        settle()
        assertTrue(shown().toString(), screen.activity.getString(R.string.search_hint_songs) in shown())

        // Typed but not yet searched (the typing pause): the hint about no words is gone already
        library!!.holdReads()
        (view(R.id.search_input) as EditText).setText("blue")
        screen.idleFor(SearchViewModel.TYPING_DELAY_MS)
        screen.idle()
        assertFalse(shown().toString(), screen.activity.getString(R.string.search_hint_songs) in shown())
    }

    @Test
    fun artistRowsCountTheirAlbumsInTheAppsLanguage() {
        synced()
        openSearch()
        chip(R.id.search_type_chips, "Artists").performClick()
        settle()

        assertTrue(shown().toString(), "1 album" in shown())
    }

    @Test
    fun keepingASearchSavesASmartPlaylistOnThePhone() {
        synced()
        openSearch()
        type("blue")
        view(R.id.search_filters_chip).performClick()
        settle()
        val filters = screen.page.childFragmentManager.findFragmentByTag(SearchFilterSheet.TAG) as SearchFilterSheet
        filters.requireView().findViewById<View>(R.id.filters_smart).performClick()
        settle()

        val sheet = screen.page.childFragmentManager.findFragmentByTag(SearchSmartSheet.TAG) as SearchSmartSheet
        sheet.requireView().findViewById<View>(R.id.smart_save).performClick()
        DatabaseWorker.read({ null }, null)
        settle()

        val saved = GeneratorStore.get().all()
        assertEquals(listOf("blue"), saved.map { it.name })
        assertTrue(saved.single().rules, saved.single().rules.contains("\"title\":\"blue\""))
    }

    @Test
    fun aGenrePageSearchesTheWholeGenreNotTheSongsLoaded() {
        synced()
        screen.open(R.id.songListPageFragment, Bundle().apply {
            putString(Constants.MEDIA_BY_GENRE, Constants.MEDIA_BY_GENRE)
            putParcelable(Constants.GENRE_OBJECT, com.cappielloantonio.tempo.subsonic.models.Genre().apply { genre = "Jazz" })
        })
        screen.idle()

        screen.activity.onMenuItemSelected(android.view.Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.action_search))
        screen.idle()

        assertEquals(R.id.searchFragment, screen.destination)
        val preset = screen.activity.navController.currentBackStackEntry!!.arguments!!.getSerializable(Constants.SEARCH_PRESET) as com.cappielloantonio.tempo.search.SearchSpec
        assertEquals(setOf("Jazz"), preset.filters.genres)
        assertEquals(null, preset.scope)
    }

    @Test
    fun aPagesSearchIconOpensTheSearchOnItsKind() {
        synced()
        screen.open(R.id.albumCatalogueFragment)
        screen.idle()

        screen.activity.onMenuItemSelected(android.view.Window.FEATURE_OPTIONS_PANEL, RoboMenuItem(R.id.action_search))
        screen.idle()

        assertEquals(R.id.searchFragment, screen.destination)
        assertEquals(SearchType.ALBUMS.name, screen.activity.navController.currentBackStackEntry!!.arguments!!.getString(Constants.SEARCH_TYPE))
    }

    // ---- What the plays queue (pinned before playback moved into the view model, UI-D) ----

    private fun queued(): Triple<List<String>, Int, com.cappielloantonio.tempo.model.QueueSource> {
        @Suppress("UNCHECKED_CAST")
        val songs = org.mockito.ArgumentCaptor.forClass(List::class.java) as org.mockito.ArgumentCaptor<List<Child>>
        val start = org.mockito.ArgumentCaptor.forClass(Int::class.java)
        val source = org.mockito.ArgumentCaptor.forClass(com.cappielloantonio.tempo.model.QueueSource::class.java)
        screen.media.verify { MediaManager.startQueue(any(), songs.capture(), start.capture(), source.capture()) }
        return Triple(songs.value.map { it.id }, start.value, source.value)
    }

    @Test
    fun aSongResultPlaysTheResultsFromItAndIsRemembered() {
        synced()
        openSearch()
        type("blue")
        chip(R.id.search_type_chips, "Songs").performClick()
        settle()

        row("Blue in Green").performClick()
        settle()

        val (ids, start, source) = queued()
        assertEquals(listOf("s1"), ids)
        assertEquals(0, start)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource.Type.SEARCH_SONG, source.type)
        assertTrue(Preferences.getSearchRecents()!!.contains("\"s1\""))
        assertEquals(View.VISIBLE, screen.activity.findViewById<View>(R.id.player_bottom_sheet).visibility)
    }

    @Test
    fun anArtistTopResultsPlayShufflesTheArtistsSongs() {
        synced()
        openSearch()
        type("miles davis")

        view(R.id.search_results).findViewById<View>(R.id.search_top_play).performClick()
        settle()

        val (ids, start, source) = queued()
        assertEquals(setOf("s1", "s2"), ids.toSet())
        assertEquals(0, start)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource.Type.ARTIST_SHUFFLE, source.type)
        assertEquals("miles", source.id)
        assertEquals("Miles Davis", source.name)
    }

    @Test
    fun anAlbumTopResultsPlayPlaysTheAlbumInOrder() {
        synced()
        openSearch()
        type("kind of blue")

        view(R.id.search_results).findViewById<View>(R.id.search_top_play).performClick()
        settle()

        val (ids, start, source) = queued()
        assertEquals(2, ids.size)
        assertEquals(0, start)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.ALBUM, "kob", "Kind of Blue"), source)
    }

    @Test
    fun shuffleOnTheSongsListPlaysWhatWasFoundNamedForTheWords() {
        synced()
        openSearch()
        type("blue")
        chip(R.id.search_type_chips, "Songs").performClick()
        settle()

        view(R.id.search_results).findViewById<View>(R.id.search_summary_shuffle).performClick()
        settle()

        val (ids, _, source) = queued()
        assertEquals(listOf("s1"), ids)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.SONG_LIST, null, "blue"), source)
    }

    @Test
    fun aRememberedSongPlaysAsTheLocalCopyHasIt() {
        synced()
        openSearch()
        type("blue")
        row("Blue in Green").performClick()
        settle()
        screen.media.clearInvocations()
        (view(R.id.search_input) as EditText).setText("")
        settle()

        row("Blue in Green").performClick()
        settle()

        // One song, as the local copy has it, named for itself
        val source = org.mockito.ArgumentCaptor.forClass(com.cappielloantonio.tempo.model.QueueSource::class.java)
        val song = org.mockito.ArgumentCaptor.forClass(Child::class.java)
        screen.media.verify { MediaManager.startQueue(any(), song.capture(), source.capture()) }
        assertEquals("s1", song.value.id)
        assertEquals(com.cappielloantonio.tempo.model.QueueSource.Type.SEARCH_SONG, source.value.type)
    }
}

package com.cappielloantonio.tempo.ui.fragment

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.databinding.FragmentLibraryBinding
import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.ArtistRow
import com.cappielloantonio.tempo.model.HomeSector
import com.cappielloantonio.tempo.service.MediaManager
import com.cappielloantonio.tempo.subsonic.models.AlbumWithSongsID3
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.InMemoryLibrary
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.LibraryRearrangementDialog
import com.cappielloantonio.tempo.util.Constants
import com.cappielloantonio.tempo.util.Preferences
import com.cappielloantonio.tempo.viewmodel.MainViewModel
import com.cappielloantonio.tempo.viewmodel.loadSharesWith
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.never
import org.robolectric.annotation.SQLiteMode
import java.util.function.Consumer

/** The Library tab's way into the artist browser (UI refresh §3a), where Music folders was. */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LibraryFragmentTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private lateinit var library: InMemoryLibrary

    @Before
    fun setUp() {
        screen = MainScreen().signedIn()
        library = InMemoryLibrary()
    }

    @After
    fun tearDown() {
        library.close()
        screen.close()
    }

    /** Three album artists with five albums between them. */
    private fun synced() = library.seed {
        listOf("Kenny Dorham" to 3, "Miles Davis" to 1, "Art Blakey" to 1).forEach { (name, albums) ->
            val id = name.lowercase().replace(' ', '-')
            artist(ArtistRow(id = id, name = name, sortName = name.lowercase(), albumCount = albums))
            (1..albums).forEach { album(AlbumRow(id = "$id-$it", name = "$name $it", albumArtistId = id)) }
        }
    }

    private fun open() {
        screen.launch()
        screen.open(R.id.libraryFragment)
        library.idle()
        screen.idle()
    }

    private fun view(id: Int): View = screen.page.requireView().findViewById(id)

    private fun arguments() = screen.activity.navController.currentBackStackEntry!!.arguments!!

    // A Library on the back stack kept its adapters, and through them its whole old view tree
    @Test
    fun leavingLibraryLetsGoOfItsLists() {
        synced()
        open()
        val adapter = view(R.id.album_recycler_view).let { it as androidx.recyclerview.widget.RecyclerView }.adapter!!

        screen.open(R.id.downloadFragment)
        screen.idle()

        assertTrue(!adapter.hasObservers())
    }

    @Test
    fun theCardCountsTheLibrary() {
        synced()
        open()

        assertEquals(View.VISIBLE, view(R.id.library_music_folder_sector).visibility)
        assertEquals("3\u00A0artists\u00A0· 5\u00A0albums", (view(R.id.library_artists_caption) as TextView).text.toString())
    }

    // P9: with the page open, the albums and artists followed the new library and the card kept the old counts
    @Test
    fun aLibraryChosenWithThePageOpenCountsAgain() {
        synced()
        open()
        // A choice that isn't a synced library is dropped, so this one has to be real
        library.seed {
            library(2)
            artist(ArtistRow(id = "nina", name = "Nina Simone", sortName = "nina simone", albumCount = 1))
            album(AlbumRow(id = "nina-1", name = "Nina Simone 1", albumArtistId = "nina", libraryId = 2))
        }
        library.idle()

        ViewModelProvider(screen.activity)[MainViewModel::class.java].setActiveMusicFolderId("2")
        library.idle()
        screen.idle()

        assertEquals("4 artists · 6 albums", (view(R.id.library_artists_caption) as TextView).text.toString())
    }

    @Test
    fun theCardRemembersTheCountsForNextTime() {
        synced()
        open()

        assertEquals(3, Preferences.getSectionRows("LIBRARY_ARTIST_COUNT", -1))
        assertEquals(5, Preferences.getSectionRows("LIBRARY_ALBUM_COUNT", -1))
    }

    @Test
    fun theCardShowsTheLastCountsUntilTheLibraryAnswers() {
        // Counting a large library takes a moment, and the card used to appear only then, pushing the page down
        Preferences.setSectionRows("LIBRARY_ARTIST_COUNT", 3)
        Preferences.setSectionRows("LIBRARY_ALBUM_COUNT", 5)
        library.holdReads()
        open()

        assertEquals(View.VISIBLE, view(R.id.library_music_folder_sector).visibility)
        assertEquals("3\u00A0artists\u00A0· 5\u00A0albums", (view(R.id.library_artists_caption) as TextView).text.toString())
    }

    private fun dp(value: Int) = Math.round(value * screen.activity.resources.displayMetrics.density)

    private fun footSpace() = view(R.id.library_linear_layout_container).paddingBottom

    private fun sheet() = com.google.android.material.bottomsheet.BottomSheetBehavior.from(screen.activity.findViewById<View>(R.id.player_bottom_sheet))

    @Test
    fun withNoPlayerThePageEndsJustAboveTheBottomBar() {
        // It kept room for the mini-player too, a gap under Reorganize (owner, 2026-10-22)
        open()
        screen.idleFor(200)

        assertEquals(dp(80 + 16), footSpace())
    }

    @Test
    fun theMiniPlayerPushesTheEndOfThePageUp() {
        screen.queued("Afrodisia")
        open()
        screen.idleFor(1_000)

        assertEquals(dp(136 + 16), footSpace())
    }

    @Test
    fun closingThePlayerTakesItsSpaceAway() {
        screen.queued("Afrodisia")
        open()
        screen.idleFor(1_000)

        sheet().state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN
        screen.idleFor(1_000)

        assertEquals(dp(80 + 16), footSpace())
    }

    @Test
    fun theCardOpensTheArtists() {
        synced()
        open()

        view(R.id.library_artists_card).performClick()
        screen.idle()

        assertEquals(R.id.artistIndexFragment, screen.destination)
    }

    @Test
    fun aLetterOpensTheArtistsAtIt() {
        synced()
        open()
        val letters = view(R.id.library_letters_row) as ViewGroup

        (0 until letters.childCount).map { letters.getChildAt(it) as TextView }.single { it.text == "K" }.performClick()
        screen.idle()

        assertEquals(R.id.artistIndexFragment, screen.destination)
        assertEquals("K", arguments().getString(Constants.ARTIST_INDEX_LETTER))
    }

    @Test
    fun everyLetterIsOffered() {
        synced()
        open()
        val letters = view(R.id.library_letters_row) as ViewGroup

        assertEquals(listOf("#") + ('A'..'W').map { "$it" } + "X-Z", (0 until letters.childCount).map { (letters.getChildAt(it) as TextView).text.toString() })
    }

    @Test
    fun theSearchBarOpensTheSearchEverywhere() {
        synced()
        open()

        // The search bar took the place of the artist browser's own filter (unified search, board 1)
        view(R.id.toolbar_search_bar).performClick()
        screen.idle()

        assertEquals(R.id.searchFragment, screen.destination)
        assertEquals(null, arguments().getSerializable(Constants.SEARCH_SCOPE))
    }

    @Test
    fun theHiddenSectionStaysHidden() {
        synced()
        screen.store.edit().putBoolean("music_directory_section_visibility", false).apply()
        open()

        assertEquals(View.GONE, view(R.id.library_music_folder_sector).visibility)
    }

    @Test
    fun anEmptyLibraryHasNoCard() {
        open()

        assertEquals(View.GONE, view(R.id.library_music_folder_sector).visibility)
    }

    // The page's sections, top to bottom, by id
    private fun shownSections(): List<Int> {
        val container = view(R.id.library_linear_layout_container) as ViewGroup
        return (0 until container.childCount).map { container.getChildAt(it).id }
    }

    @Test
    fun withNothingSavedTheSectionsKeepTheirOrderAndReorganizeComesLast() {
        open()

        assertEquals(listOf(R.id.library_music_folder_sector, R.id.library_blend_sector, R.id.library_ask_sector, R.id.library_album_sector,
            R.id.library_artist_sector, R.id.library_genres_sector, R.id.library_smart_playlist_sector, R.id.library_playlist_sector, R.id.library_shares_sector,
            R.id.library_sector_rearrangement_button), shownSections())
    }

    @Test
    fun aSavedArrangementOrdersThePageAndLeavesOutTheUnticked() {
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_GENRES, "Genres", false, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 3),
        ))
        open()

        // The six left out of the saved list (saved before they existed) follow, shown
        assertEquals(listOf(R.id.library_playlist_sector, R.id.library_album_sector, R.id.library_music_folder_sector,
            R.id.library_blend_sector, R.id.library_ask_sector, R.id.library_artist_sector, R.id.library_smart_playlist_sector, R.id.library_shares_sector,
            R.id.library_sector_rearrangement_button), shownSections())
    }

    @Test
    fun sharesComeBelowPlaylistsInAnArrangementSavedBeforeTheyMoved() {
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS, "Artists", true, 3),
            HomeSector(Constants.LIBRARY_SECTOR_GENRES, "Genres", true, 4),
            HomeSector(Constants.LIBRARY_SECTOR_SMART_PLAYLISTS, "Smart playlists", true, 5),
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", true, 6),
        ))
        open()

        assertEquals(listOf(R.id.library_playlist_sector, R.id.library_shares_sector, R.id.library_sector_rearrangement_button),
            shownSections().takeLast(3))
    }

    private fun openCountingShares(): Int {
        screen.store.edit().putBoolean("share", true).apply()
        open()
        // Its onResume refresh is posted 100 ms on
        screen.idleFor(500)
        return screen.server.count("getShares")
    }

    @Test
    fun aShownSharesSectionAsksForTheShares() {
        assertTrue(openCountingShares() >= 1)
        assertNotNull(binding().sharesRecyclerView.adapter)
    }

    // Shares refreshes itself each time the page resumes, and on Home used to whether shown or not
    @Test
    fun aHiddenSharesSectionAsksTheServerForNothing() {
        hidden(Constants.LIBRARY_SECTOR_SHARES)

        assertEquals(0, openCountingShares())
        assertNull(binding().sharesRecyclerView.adapter)
    }

    private fun tapShare(vararg entries: Child): MutableList<Pair<String, Consumer<Share?>>> {
        val loads = mutableListOf<Pair<String, Consumer<Share?>>>()
        open()
        ViewModelProvider(screen.activity)[MainViewModel::class.java].loadSharesWith { id, onDone -> loads += id to onDone }
        val share = Share().apply { id = "sh-1"; description = "Shared"; this.entries = entries.toList() }
        screen.page<LibraryFragment>().onShareClick(Bundle().apply { putParcelable(Constants.SHARE_OBJECT, share) })
        screen.idle()
        return loads
    }

    private fun startedQueueOf(ids: List<String>) = screen.media.verify {
        MediaManager.startQueue(any(), argThat<List<Child>> { it.map(Child::id) == ids }, eq(0), any())
    }

    // getShares lists an album share's albums, not its songs (Navidrome's buildShare): the album's id
    // was queued as a song, and the player stopped with "No longer on the server"
    @Test
    fun anAlbumSharePlaysTheAlbumsSongsInsteadOfTheAlbum() {
        val loads = tapShare(Child("album-1", isDir = true, title = "An album"))

        screen.media.verify({ MediaManager.startQueue(any(), anyList(), anyInt(), any()) }, never())
        screen.server.only("getAlbum").reply { it.album = AlbumWithSongsID3().apply { songs = listOf(Child("song-1"), Child("song-2")) } }
        screen.idle()

        startedQueueOf(listOf("song-1", "song-2"))
        // With the user's login: not the share's public page, which refuses an expired share
        assertTrue(loads.isEmpty())
    }

    @Test
    fun aSongShareStillPlaysItsEntriesAtOnce() {
        val loads = tapShare(Child("song-1"), Child("song-2"))

        assertTrue(loads.isEmpty())
        startedQueueOf(listOf("song-1", "song-2"))
    }

    @Test
    fun savingTheDialogRearrangesThePageAtOnce() {
        open()
        view(R.id.library_sector_rearrangement_button).performClick()
        screen.idle()
        val dialog = screen.page.childFragmentManager.fragments.filterIsInstance<LibraryRearrangementDialog>().single()
        val alert = dialog.dialog as AlertDialog
        val rows = alert.findViewById<RecyclerView>(R.id.home_sector_item_recycler_view)!!
        rows.measure(0, 0)
        rows.layout(0, 0, 1000, 2000)

        // Untick Albums, the fourth row (under Artists A–Z, Blend and Ask)
        (rows.findViewHolderForAdapterPosition(3)!!.itemView.findViewById<CheckBox>(R.id.home_sector_title_check_box)).performClick()
        alert.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        screen.idle()

        assertTrue(R.id.library_album_sector !in shownSections())
        assertEquals(R.id.library_sector_rearrangement_button, shownSections().last())
    }

    private fun hidden(vararg ids: String) = Preferences.setLibrarySectorList(ids.mapIndexed { i, id -> HomeSector(id, id, false, i + 1) })

    // A hidden section is off the page, out of reach of findViewById
    private fun binding() = LibraryFragment::class.java.getDeclaredField("bind").apply { isAccessible = true }.get(screen.page) as FragmentLibraryBinding

    // Home's pinned playlists ask for the server's playlists too, and Library's then reuse that
    // answer: hidden, so that Library alone asks
    private fun openCountingPlaylists(): Int {
        Preferences.setHomeSectorList(listOf(HomeSector(Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", false, 1)))
        open()
        // Its onResume refresh is posted 100 ms on
        screen.idleFor(500)
        return screen.server.count("getPlaylists")
    }

    @Test
    fun aHiddenPlaylistsSectionAsksTheServerForNothing() {
        hidden(Constants.LIBRARY_SECTOR_PLAYLISTS)

        assertEquals(0, openCountingPlaylists())
        assertNull(binding().playlistRecyclerView.adapter)
    }

    @Test
    fun aShownPlaylistsSectionAsksForItsPlaylists() {
        assertTrue(openCountingPlaylists() >= 1)
        assertNotNull(binding().playlistRecyclerView.adapter)
    }

    @Test
    fun hiddenSectionsAreNotSetUp() {
        synced()
        hidden(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, Constants.LIBRARY_SECTOR_ALBUMS, Constants.LIBRARY_SECTOR_ARTISTS, Constants.LIBRARY_SECTOR_GENRES)
        open()

        assertNull(binding().albumRecyclerView.adapter)
        assertNull(binding().artistRecyclerView.adapter)
        assertNull(binding().genreRecyclerView.adapter)
        assertEquals(0, binding().libraryLettersRow.childCount)
    }

    @Test
    fun aSectionTickedBackOnIsSetUpWhenSaved() {
        synced()
        hidden(Constants.LIBRARY_SECTOR_ALBUMS)
        open()
        assertNull(binding().albumRecyclerView.adapter)

        view(R.id.library_sector_rearrangement_button).performClick()
        screen.idle()
        val dialog = screen.page.childFragmentManager.fragments.filterIsInstance<LibraryRearrangementDialog>().single()
        val alert = dialog.dialog as AlertDialog
        val rows = alert.findViewById<RecyclerView>(R.id.home_sector_item_recycler_view)!!
        rows.measure(0, 0)
        rows.layout(0, 0, 1000, 2000)
        // Albums comes first, as the saved list put it
        (rows.findViewHolderForAdapterPosition(0)!!.itemView.findViewById<CheckBox>(R.id.home_sector_title_check_box)).performClick()
        alert.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        library.idle()
        screen.idle()

        assertNotNull(binding().albumRecyclerView.adapter)
        assertEquals(R.id.library_album_sector, shownSections().first())
        assertEquals(View.VISIBLE, view(R.id.library_album_sector).visibility)
        // Set up once: the artist card's letters are not added again
        assertEquals(25, (view(R.id.library_letters_row) as ViewGroup).childCount)
    }

    @Test
    fun aResetBringsBackTheStandardOrder() {
        Preferences.setLibrarySectorList(listOf(HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", false, 1)))
        open()
        view(R.id.library_sector_rearrangement_button).performClick()
        screen.idle()
        val dialog = screen.page.childFragmentManager.fragments.filterIsInstance<LibraryRearrangementDialog>().single()

        (dialog.dialog as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        screen.idle()

        assertEquals(10, shownSections().size)
        assertEquals(R.id.library_album_sector, shownSections()[3])
    }

    // ---- The Blend card (spec 2026-11-09 T5, owner 2026-11-11) ---------------------------------

    private fun withNetwork(offline: Boolean, block: () -> Unit) {
        val network = org.mockito.Mockito.mockStatic(com.cappielloantonio.tempo.util.NetworkUtil::class.java)
        try {
            network.`when`<Boolean> { com.cappielloantonio.tempo.util.NetworkUtil.isOffline() }.thenReturn(offline)
            block()
        } finally {
            network.close()
        }
    }

    @Test
    fun theBlendCardShowsWithTheExtension() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        synced()
        open()

        assertEquals(View.VISIBLE, view(R.id.library_blend_sector).visibility)
        view(R.id.library_blend_card).performClick()
        screen.idle()
        assertEquals(R.id.blendFragment, screen.destination)
    }

    @Test
    fun theBlendCardShowsWithoutTheArtistsCard() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        open()

        // Its own section: shown without the Artists A–Z one
        assertEquals(View.GONE, view(R.id.library_music_folder_sector).visibility)
        assertEquals(View.VISIBLE, view(R.id.library_blend_sector).visibility)
    }

    @Test
    fun theBlendCardHidesWithoutItOrOffline() {
        withNetwork(offline = false) {
            com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity")
            synced()
            open()
            assertEquals(View.GONE, view(R.id.library_blend_sector).visibility)
        }
        withNetwork(offline = true) {
            com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
            screen.open(R.id.downloadFragment)
            screen.idle()
            screen.open(R.id.libraryFragment)
            library.idle()
            screen.idle()
            assertEquals(View.GONE, view(R.id.library_blend_sector).visibility)
        }
    }

    // Owner 2026-11-11: Blend and Artists A–Z are reorganized and turned off independently
    @Test
    fun blendIsItsOwnSectionInReorganize() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", false, 2),
            HomeSector(Constants.LIBRARY_SECTOR_BLEND, "Blend", true, 3),
        ))
        synced()
        open()

        assertEquals(listOf(R.id.library_album_sector, R.id.library_blend_sector), shownSections().take(2))
        assertTrue(R.id.library_music_folder_sector !in shownSections())
        assertEquals(View.VISIBLE, view(R.id.library_blend_sector).visibility)
    }

    @Test
    fun blendUntickedLeavesArtistsAZ() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy")
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_BLEND, "Blend", false, 2),
        ))
        synced()
        open()

        assertEquals(R.id.library_music_folder_sector, shownSections().first())
        assertTrue(R.id.library_blend_sector !in shownSections())
    }

    // An arrangement saved before Blend existed gets it right under Artists A–Z, where the owner put it
    @Test
    fun aSavedArrangementGetsBlendUnderArtistsAZ() {
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", true, 3),
        ))
        open()

        assertEquals(listOf(R.id.library_album_sector, R.id.library_music_folder_sector, R.id.library_blend_sector,
            R.id.library_ask_sector, R.id.library_playlist_sector), shownSections().take(5))
    }

    // The Blend panel sits as the Artists A–Z one does: same side and top spacing, no extra margin of its own
    @Test
    fun theBlendSectionIsSpacedAsArtistsAZ() {
        open()
        val artists = view(R.id.library_music_folder_sector)
        val blend = view(R.id.library_blend_sector)
        assertEquals(artists.paddingTop, blend.paddingTop)
        assertEquals(artists.paddingStart, blend.paddingStart)
        assertEquals(artists.paddingEnd, blend.paddingEnd)
        val artistsCard = view(R.id.library_artists_card).layoutParams as ViewGroup.MarginLayoutParams
        val blendCard = view(R.id.library_blend_card).layoutParams as ViewGroup.MarginLayoutParams
        assertEquals(artistsCard.topMargin, blendCard.topMargin)
    }

    // ---- The Ask card (spec 2026-11-09 T6, plan 5, board 1) ---------------------------------

    @Test
    fun theAskCardShowsWithTextSearch() = withNetwork(offline = false) {
        // CLAP alone: AudioMuse falls back to it when its LLM fails, so Ask never hides for the LLM
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseClap")
        synced()
        open()

        assertEquals(View.VISIBLE, view(R.id.library_ask_sector).visibility)
        assertEquals(View.GONE, view(R.id.library_blend_sector).visibility)
        view(R.id.library_ask_card).performClick()
        screen.idle()
        assertEquals(R.id.askFragment, screen.destination)
    }

    @Test
    fun theAskCardHidesOfflineOrWithoutAudioMuse() {
        withNetwork(offline = false) {
            com.cappielloantonio.tempo.testing.Sonic.advertise("sonicSimilarity", "audioMuseAlchemy")
            synced()
            open()
            assertEquals(View.GONE, view(R.id.library_ask_sector).visibility)
        }
        withNetwork(offline = true) {
            com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseLlm")
            screen.open(R.id.downloadFragment)
            screen.idle()
            screen.open(R.id.libraryFragment)
            library.idle()
            screen.idle()
            assertEquals(View.GONE, view(R.id.library_ask_sector).visibility)
        }
    }

    // An arrangement saved before Ask existed gets it right under the Blend
    @Test
    fun askSitsUnderTheBlendInAnOldArrangement() {
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ALBUMS, "Albums", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_BLEND, "Blend", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", true, 3),
            HomeSector(Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", true, 4),
        ))
        open()

        assertEquals(listOf(R.id.library_album_sector, R.id.library_blend_sector, R.id.library_ask_sector,
            R.id.library_music_folder_sector, R.id.library_playlist_sector), shownSections().take(5))
    }

    @Test
    fun askCanBeTurnedOffAlone() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise("audioMuseAlchemy", "audioMuseLlm")
        Preferences.setLibrarySectorList(listOf(
            HomeSector(Constants.LIBRARY_SECTOR_ARTISTS_ENTRY, "Artists A–Z", true, 1),
            HomeSector(Constants.LIBRARY_SECTOR_BLEND, "Blend", true, 2),
            HomeSector(Constants.LIBRARY_SECTOR_ASK, "Ask", false, 3),
        ))
        synced()
        open()

        assertTrue(R.id.library_ask_sector !in shownSections())
        assertEquals(View.VISIBLE, view(R.id.library_blend_sector).visibility)
    }

    @Test
    fun oneExtensionRefreshPerResumeForBoth() = withNetwork(offline = false) {
        com.cappielloantonio.tempo.testing.Sonic.advertise()
        com.cappielloantonio.tempo.util.AccountScope.switched()
        synced()
        screen.launch()
        library.idle()
        screen.idle()
        // The session's own read at start-up
        val atLaunch = screen.server.count("getOpenSubsonicExtensions")
        screen.open(R.id.libraryFragment)
        library.idle()
        screen.idle()

        // Library's: one, though both sections want it
        assertEquals(atLaunch + 1, screen.server.count("getOpenSubsonicExtensions"))
        assertEquals(View.GONE, view(R.id.library_blend_sector).visibility)
        assertEquals(View.GONE, view(R.id.library_ask_sector).visibility)
        screen.server.last("getOpenSubsonicExtensions").reply { r ->
            r.openSubsonicExtensions = listOf("audioMuseAlchemy", "audioMuseLlm").map { name ->
                com.cappielloantonio.tempo.subsonic.models.OpenSubsonicExtension().apply { this.name = name; versions = listOf(1) }
            }
        }
        library.idle()
        screen.idle()
        assertEquals(View.VISIBLE, view(R.id.library_blend_sector).visibility)
        assertEquals(View.VISIBLE, view(R.id.library_ask_sector).visibility)
    }

    @Test
    fun theAskSectionIsSpacedAsTheBlends() {
        open()
        val blend = view(R.id.library_blend_sector)
        val ask = view(R.id.library_ask_sector)
        assertEquals(blend.paddingTop, ask.paddingTop)
        assertEquals(blend.paddingStart, ask.paddingStart)
        assertEquals(blend.paddingEnd, ask.paddingEnd)
    }
}

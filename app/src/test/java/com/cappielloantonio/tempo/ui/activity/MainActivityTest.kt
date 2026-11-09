package com.cappielloantonio.tempo.ui.activity

import android.view.View
import com.cappielloantonio.tempo.service.MediaManager
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.models.Child
import com.cappielloantonio.tempo.subsonic.models.Share
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.util.NetworkUtil
import com.cappielloantonio.tempo.viewmodel.MainViewModel
import com.cappielloantonio.tempo.viewmodel.loadSharesWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.argThat
import org.mockito.ArgumentMatchers.eq
import java.util.function.Consumer
import com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_COLLAPSED
import com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app starting (Robolectric, the real MainActivity): where it lands, signed in or not. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
class MainActivityTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen

    @Before
    fun setUp() {
        screen = MainScreen()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    @Test
    fun signedOutTheAppOpensOnTheLoginPage() {
        screen.launch()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals(View.GONE, screen.activity.bind.bottomNavigation.visibility)
    }

    @Test
    fun signedInTheAppOpensOnHomeAndAsksTheServer() {
        screen.signedIn().launch()

        assertEquals(R.id.homeFragment, screen.destination)
        assertEquals(View.VISIBLE, screen.activity.bind.bottomNavigation.visibility)
        assertTrue("pinged at start", screen.server.count("ping") >= 1)
        assertTrue("OpenSubsonic extensions asked for", screen.server.count("getOpenSubsonicExtensions") >= 1)
    }

    // Library's album and artist samples come from the local copy (plan Task 3.7): its prefetch on
    // Home's first frame no longer asks the server for random albums
    @Test
    fun theLibraryPrefetchAsksTheServerForNoAlbumSample() {
        // Robolectric's network has no internet capability, and the prefetch skips itself offline
        mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
            network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
            screen.signedIn().launch()
            screen.idle()
        }

        assertEquals(0, screen.server.calls("getAlbumList2").count { it.arg<String>(0) == "random" })
    }

    // Only the playlist sample is prefetched (owner, 2026-10-17): the other samples read the local
    // copy when Library opens, so none is taken early (an early read once kept an empty library's)
    @Test
    fun aSyncedLibrarysPlaylistSampleIsPrefetchedAtStartUp() {
        val library = com.cappielloantonio.tempo.testing.InMemoryLibrary()
        try {
            library.seed { (1..12).forEach { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a$it", name = "Album $it")) } }
            mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
                network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
                screen.signedIn().launch()
                library.idle()
                screen.idle()
            }
            val sent = screen.server.count("getPlaylists")

            val viewModel = androidx.lifecycle.ViewModelProvider(screen.activity).get(com.cappielloantonio.tempo.viewmodel.LibraryViewModel::class.java)
            viewModel.getPlaylistSample()
            screen.idle()

            assertTrue("asked for at start-up: $sent", sent >= 1)
            assertEquals("already asked for: the page asks for nothing more", sent, screen.server.count("getPlaylists"))
        } finally {
            library.close()
        }
    }

    // Nor when the user hid Library's playlists with Reorganize
    @Test
    fun aHiddenPlaylistSampleIsNotPrefetched() {
        assertEquals(0, playlistRequestsAtStartUp(libraryPlaylistsShown = false))
    }

    @Test
    fun aShownPlaylistSampleIsPrefetched() {
        assertEquals(1, playlistRequestsAtStartUp(libraryPlaylistsShown = true))
    }

    private fun playlistRequestsAtStartUp(libraryPlaylistsShown: Boolean): Int {
        val library = com.cappielloantonio.tempo.testing.InMemoryLibrary()
        try {
            library.seed { (1..12).forEach { album(com.cappielloantonio.tempo.library.db.AlbumRow(id = "a$it", name = "Album $it")) } }
            com.cappielloantonio.tempo.util.Preferences.setLibrarySectorList(listOf(
                com.cappielloantonio.tempo.model.HomeSector(com.cappielloantonio.tempo.util.Constants.LIBRARY_SECTOR_PLAYLISTS, "Playlists", libraryPlaylistsShown, 1)))
            // Home's pinned playlists ask for the server's playlists too
            com.cappielloantonio.tempo.util.Preferences.setHomeSectorList(listOf(
                com.cappielloantonio.tempo.model.HomeSector(com.cappielloantonio.tempo.util.Constants.HOME_SECTOR_PINNED_PLAYLISTS, "Pinned", false, 1)))
            mockStatic(NetworkUtil::class.java, CALLS_REAL_METHODS).use { network ->
                network.`when`<Boolean> { NetworkUtil.isOffline() }.thenReturn(false)
                screen.signedIn().launch()
                library.idle()
                screen.idle()
            }

            return screen.server.count("getPlaylists")
        } finally {
            library.close()
        }
    }

    private fun sheet() = com.google.android.material.bottomsheet.BottomSheetBehavior.from(screen.activity.findViewById<View>(R.id.player_bottom_sheet))

    /** Signed in with a song queued, so the mini-player shows, then the player opened full size. */
    private fun playerOpen() {
        screen.queued("Afrodisia")
        screen.signedIn().launch()
        screen.idleFor(200)
        screen.activity.expandBottomSheet()
        screen.idleFor(1_000)
        assertEquals(STATE_EXPANDED, sheet().state)
    }

    // Turning the phone recreates the activity, and its start-up check used to collapse the player
    // a moment later (emulator, 2026-10-20)
    @Test
    fun theOpenPlayerStaysOpenWhenThePhoneTurns() {
        playerOpen()

        screen.recreate()
        screen.idleFor(1_000)

        assertEquals(STATE_EXPANDED, sheet().state)
        assertEquals("the bottom navigation stays out of the way", screen.activity.bind.bottomNavigation.height.toFloat(), screen.activity.bind.bottomNavigation.translationY)
    }

    // FRAG-8 (code review): the sheet's slide skips the mini player while the player has no view, so
    // a player replaced while open (as at login) must start with its mini player out of the way
    @Test
    fun aPlayerReplacedWhileOpenHidesItsMiniPlayer() {
        playerOpen()

        screen.activity.supportFragmentManager.beginTransaction()
            .replace(R.id.player_bottom_sheet, com.cappielloantonio.tempo.ui.fragment.PlayerBottomSheetFragment(), "PlayerBottomSheet")
            .commitNow()
        screen.idleFor(1_000)

        assertEquals(STATE_EXPANDED, sheet().state)
        val header = screen.activity.findViewById<View>(R.id.player_header_layout)
        assertEquals(View.GONE, header.visibility)
        assertEquals(0f, header.alpha)
    }

    // FRAG-3: the start-up checks ran in every onCreate, so a rotation asked about the battery
    // again after "Not now", and stacked a second prompt over one left open
    @Test
    fun theBatteryPromptIsAskedOnceAcrossRotations() {
        screen.store.edit().putBoolean("battery_optimization", true).apply()
        screen.signedIn().launch()
        assertEquals(1, batteryPrompts())

        screen.recreate()
        assertEquals("the open prompt is restored, not doubled", 1, batteryPrompts())

        (screen.activity.supportFragmentManager.findFragmentByTag(com.cappielloantonio.tempo.ui.dialog.BatteryOptimizationDialog.TAG)
                as androidx.fragment.app.DialogFragment).dismiss()
        screen.idle()
        screen.recreate()
        assertEquals("answered, not asked again on a rotation", 0, batteryPrompts())
    }

    private fun batteryPrompts() = screen.activity.supportFragmentManager.fragments
        .count { it is com.cappielloantonio.tempo.ui.dialog.BatteryOptimizationDialog }

    @Test
    fun theMiniPlayerStaysCollapsedWhenThePhoneTurns() {
        screen.queued("Afrodisia")
        screen.signedIn().launch()
        screen.idleFor(200)

        screen.recreate()
        screen.idleFor(1_000)

        assertEquals(STATE_COLLAPSED, sheet().state)
    }

    @Test
    fun theServersQueueLoadsIntoFromServer() {
        screen.store.edit().putBoolean("queue_syncing", true).apply()
        playerOpen()
        screen.server.calls("getPlayQueue").last().reply {
            it.playQueue = com.cappielloantonio.tempo.subsonic.models.PlayQueue().apply {
                entries = listOf(com.cappielloantonio.tempo.subsonic.models.Child("x"), com.cappielloantonio.tempo.subsonic.models.Child("y"))
                current = "y"
            }
        }
        screen.idle()

        screen.activity.findViewById<View>(R.id.player_header_bookmark_media_button).performClick()
        screen.idle()

        val source = com.cappielloantonio.tempo.model.QueueSource(com.cappielloantonio.tempo.model.QueueSource.Type.SERVER, "server", screen.activity.getString(R.string.queue_name_server))
        screen.media.verify { MediaManager.startQueue(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.eq(1), org.mockito.ArgumentMatchers.eq(source)) }
    }

    /** Opens a share link by hand: the loader's ids, and its answers when the test gives them. */
    private fun openShareLink(): MutableList<Pair<String, Consumer<Share?>>> {
        val loads = mutableListOf<Pair<String, Consumer<Share?>>>()
        screen.signedIn().launch()
        val viewModel = ViewModelProvider(screen.activity)[MainViewModel::class.java]
        viewModel.loadSharesWith { id, onDone -> loads += id to onDone }
        viewModel.openShareLink("sh-link")
        screen.idle()
        return loads
    }

    private fun linkShare(vararg entries: Child) = Share().apply { id = "sh-link"; description = "Linked"; this.entries = entries.toList() }

    // The Shares section opens an album share's albums itself (getShares lists their albums, not
    // their songs); a link's own answer still plays as it comes
    @Test
    fun aShareLinksSongsPlayAsTheyCome() {
        val loads = openShareLink()

        loads.single().second.accept(linkShare(Child("song-1"), Child("song-2")))
        screen.idle()

        screen.media.verify { MediaManager.startQueue(any(), argThat<List<Child>> { it.map(Child::id) == listOf("song-1", "song-2") }, eq(0), any()) }
        assertEquals(1, loads.size)
    }

    @Test
    fun aShareLinksAnswerIsNeverSentBackToALoader() {
        val loads = openShareLink()

        // The page names songs only; were an album ever among them, it mustn't load the share again
        loads.single().second.accept(linkShare(Child("album-1", isDir = true)))
        screen.idle()

        assertEquals(1, loads.size)
        assertEquals(0, screen.server.count("getAlbum"))
    }

    @Test
    fun loggingOutForgetsEveryQueue() {
        screen.signedIn().launch()

        screen.activity.quit()
        screen.idle()

        screen.media.verify { MediaManager.forgetAllQueues() }
    }

    // DATA-1 (v1 review): the next login's start-up replay sent the last account's stars and unstars
    // with the new account. Since version 20 each change keeps its login and waits for it to come back;
    // only rows with no login (from before 20, never claimed) are dropped, as the next login would claim them
    @Test
    fun loggingOutKeepsTheLoginsStarChangesAndDropsTheUnowned() {
        screen.signedIn().launch()
        val serverId = com.cappielloantonio.tempo.util.Preferences.getServerId()!!
        val user = com.cappielloantonio.tempo.util.Preferences.getUser()!!
        val mine = com.cappielloantonio.tempo.model.Favorite(1L, "s1", null, null, true, serverId, user)
        screen.database.db.favoriteDao().insert(mine)
        screen.database.db.favoriteDao().insert(com.cappielloantonio.tempo.model.Favorite(2L, "s2", null, null, true))

        screen.activity.quit()
        screen.idle()
        screen.settleDatabase()

        assertEquals(listOf(mine), screen.database.db.favoriteDao().takeAll(serverId, user))
    }

    // FRAG-1 (v1 review): "Server unreachable → Go to login" can come over any page; goToLogin only
    // knew Landing, Settings and Home, so from anywhere else the user was left on a dead page
    @Test
    fun loggingOutFromAnyPageOpensTheLoginPageAlone() {
        screen.signedIn().launch()
        screen.open(R.id.downloadFragment)
        screen.idle()

        screen.activity.quit()
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals("nothing of the old login to go Back to", null, screen.activity.navController.previousBackStackEntry)
    }

    // FRAG-1: Settings' action popped up to Home, which isn't on the stack while the library setup
    // page is the root, so Back from the login page went to the logged-out pages
    @Test
    fun loggingOutFromSettingsOverTheLibrarySetupLeavesNothingBehindTheLogin() {
        screen.signedIn().launch()
        // The setup page as the root, as goToLibrarySetup leaves it during a first sync
        screen.activity.navController.navigate(
            R.id.librarySetupFragment, null,
            androidx.navigation.NavOptions.Builder().setPopUpTo(R.id.nav_graph, true).build()
        )
        screen.idle()
        screen.open(R.id.settingsFragment)
        screen.idle()

        screen.activity.quit()
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals(null, screen.activity.navController.previousBackStackEntry)
    }

    private fun playerSheet() =screen.activity.supportFragmentManager.findFragmentByTag("PlayerBottomSheet") as com.cappielloantonio.tempo.ui.fragment.PlayerBottomSheetFragment
    private fun coverOrLyrics() = screen.activity.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.player_media_cover_view_pager)
    private fun controllerOrQueue() = screen.activity.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.player_body_layout)

    // The player was rebuilt from scratch on every rotation, back on the cover (emulator, 2026-10-20)
    @Test
    fun theLyricsStayWhenThePhoneTurns() {
        playerOpen()
        playerSheet().goToLyricsPage()
        screen.idleFor(1_000)
        assertEquals(1, coverOrLyrics().currentItem)

        screen.recreate()
        screen.idleFor(1_000)

        assertEquals("still on the lyrics", 1, coverOrLyrics().currentItem)
        assertEquals("the lyrics scroll, so the sheet doesn't drag", false, sheet().isDraggable)
        // The Lyrics button still turns back to the cover in the rebuilt player
        playerSheet().goToControllerPage()
        screen.idleFor(1_000)
        assertEquals(0, coverOrLyrics().currentItem)
        assertEquals(true, sheet().isDraggable)
    }

    @Test
    fun theQueueStaysWhenThePhoneTurns() {
        playerOpen()
        screen.idleFor(1_000)
        playerSheet().goToQueuePage()
        screen.idleFor(1_000)
        assertEquals(1, controllerOrQueue().currentItem)

        screen.recreate()
        screen.idleFor(1_000)

        assertEquals("still on the queue", 1, controllerOrQueue().currentItem)
    }

    // In landscape the camera cutout shows the window background beside the player; the player
    // tints it while open (PlayerTintApplier.systemBars) and closing gives the app's back
    @Test
    fun closingThePlayerGivesTheWindowItsBackgroundBack() {
        playerOpen()
        val window = screen.activity.window
        val before = window.decorView.background

        com.cappielloantonio.tempo.ui.player.PlayerTintApplier.systemBars(window, com.cappielloantonio.tempo.ui.player.PlayerColors(1, 2, 3, 4, 5, 6, 7), false)
        sheet().state = STATE_COLLAPSED
        screen.idleFor(1_000)

        assertEquals(STATE_COLLAPSED, sheet().state)
        assertTrue("the window's own background is back", before === window.decorView.background)
    }

    // The listening check keeps Home's listening sections fresh: queued at every start, but only once
    // there is a synced library to check (FOLLOWUPS 1.13, 2 and 8)
    @Test
    fun aSetUpLibraryQueuesTheListeningCheckOnceStartUpHasSettled() {
        screen.signedIn().launch()
        screen.idle()
        assertEquals("not while start-up loads", 0, screen.work.enqueued.count { it.name.startsWith("listening-check-") })

        screen.idleFor(35_000)

        assertEquals(1, screen.work.enqueued.count { it.name.startsWith("listening-check-") })
    }

    @Test
    fun beforeTheFirstSyncNoListeningCheckIsQueued() {
        screen.signedIn(setUp = false).launch()
        screen.idleFor(35_000)

        assertEquals(0, screen.work.enqueued.count { it.name.startsWith("listening-check-") })
    }
}

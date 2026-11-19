package com.cappielloantonio.tempo.ui.activity

import android.content.Intent
import android.net.Uri
import android.view.View
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.subsonic.ServerAddress
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.MainScreen
import com.cappielloantonio.tempo.ui.dialog.ServerUnreachableDialog
import com.cappielloantonio.tempo.ui.dialog.SignInAgainDialog
import com.cappielloantonio.tempo.ui.dialog.TailscaleOffDialog
import com.cappielloantonio.tempo.testing.TailscaleFakes
import com.cappielloantonio.tempo.service.TailscaleOffNotice
import com.cappielloantonio.tempo.util.TailscaleStatus
import com.cappielloantonio.tempo.util.Preferences
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.SQLiteMode
import org.robolectric.shadows.ShadowToast

/**
 * What MainActivity's parts do (code health UI-D: pinned before they left the activity for
 * PlayerSheetController, ServerReachability, ShareLinkHandler and SessionController): the server
 * check on start, share links, the player sheet and Back, logging out.
 */
@RunWith(AndroidJUnit4::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MainActivityPartsTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private lateinit var screen: MainScreen
    private val SERVER_UNREACHABLE = "server_unreachable"

    @Before
    fun setUp() {
        screen = MainScreen()
        // Asked at most once an hour: the clock here starts near 0, so "never asked" is long before it
        screen.store.edit().putLong(SERVER_UNREACHABLE, -2 * 86_400_000L).putLong("sign_in_again_asked", -2 * 86_400_000L).apply()
    }

    @After
    fun tearDown() {
        screen.close()
    }

    private fun unreachableDialogs() =
        screen.activity.supportFragmentManager.fragments.filterIsInstance<ServerUnreachableDialog>()

    private fun sheet() = BottomSheetBehavior.from(screen.activity.findViewById<View>(R.id.player_bottom_sheet))

    // ---- Tabs and Back ----

    private fun tab(id: Int) {
        screen.activity.findViewById<BottomNavigationView>(R.id.bottom_navigation).selectedItemId = id
        screen.idle()
    }

    private fun back() {
        screen.activity.onBackPressedDispatcher.onBackPressed()
        screen.idle()
    }

    // Each tab tap used to stay on the back stack: 21 Back presses after 10 Home and Library rounds
    @Test
    fun tabsDontPileUpOnTheBackStack() {
        screen.signedIn().launch()

        repeat(3) {
            tab(R.id.libraryFragment)
            tab(R.id.homeFragment)
        }
        tab(R.id.libraryFragment)
        back()

        assertEquals(R.id.homeFragment, screen.activity.navController.currentDestination?.id)
        assertNull(screen.activity.navController.previousBackStackEntry)
    }

    @Test
    fun aTabTappedOnADeepPageGoesBackToHome() {
        screen.signedIn().launch()
        screen.open(R.id.settingsFragment)

        tab(R.id.libraryFragment)
        back()

        assertEquals(R.id.homeFragment, screen.activity.navController.currentDestination?.id)
        assertNull(screen.activity.navController.previousBackStackEntry)
    }

    // The setup page is the root until the first sync ends: Home isn't there to go back to
    @Test
    fun homeTappedAfterTheFirstSyncIsTheRoot() {
        screen.signedIn().launch()
        screen.activity.navController.navigate(
            R.id.librarySetupFragment, null,
            androidx.navigation.NavOptions.Builder().setPopUpTo(R.id.nav_graph, true).build()
        )
        screen.idle()
        tab(R.id.downloadFragment)

        tab(R.id.homeFragment)

        assertEquals(R.id.homeFragment, screen.activity.navController.currentDestination?.id)
        assertNull(screen.activity.navController.previousBackStackEntry)
    }

    // The page on show, its scroll and all, stays: popping to Home first rebuilt it on every tap
    @Test
    fun theTabOnShowTappedAgainStaysAsItIs() {
        screen.signedIn().launch()
        tab(R.id.libraryFragment)
        val page = screen.activity.navController.currentBackStackEntry

        tab(R.id.libraryFragment)

        assertSame(page, screen.activity.navController.currentBackStackEntry)
    }

    // Library opens once the first sync has ended, on a stack that doesn't have Home yet
    @Test
    fun tabsDontPileUpAboveTheSetupPage() {
        screen.signedIn().launch()
        screen.activity.navController.navigate(
            R.id.librarySetupFragment, null,
            androidx.navigation.NavOptions.Builder().setPopUpTo(R.id.nav_graph, true).build()
        )
        screen.idle()

        tab(R.id.downloadFragment)
        tab(R.id.libraryFragment)
        tab(R.id.downloadFragment)
        back()

        assertEquals(R.id.librarySetupFragment, screen.activity.navController.currentDestination?.id)
    }

    // The style set "background", which a TextView ignores: dark text straight on the dark page
    @Test
    fun theOfflineLineHasItsBackground() {
        screen.signedIn().launch()

        assertNotNull(screen.activity.findViewById<View>(R.id.offline_mode_text_view).background)
    }

    // ---- The server check ----

    @Test
    fun aServerThatDoesntAnswerSaysSo() {
        screen.signedIn().launch()

        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, unreachableDialogs().size)
    }

    @Test
    fun aNavidromeAnswerKeepsItsVersionAndOpenSubsonic() {
        screen.signedIn().launch()

        screen.server.last("ping").reply { it.type = "navidrome"; it.serverVersion = "0.53.3"; it.openSubsonic = true }
        screen.idle()

        assertEquals("0.53.3", Preferences.getServerVersion())
        assertTrue(Preferences.isOpenSubsonic())
        assertTrue(unreachableDialogs().isEmpty())
        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun aServerThatIsntNavidromeLogsOut() {
        screen.signedIn().launch()

        screen.server.last("ping").reply { it.type = "gonic" }
        screen.idle()

        assertEquals(R.id.loginFragment, screen.destination)
        assertNull(Preferences.getPassword())
        assertTrue(ShadowToast.getTextOfLatestToast().contains("gonic"))
    }

    // v1 review FRAG-9: a local-address probe answering after a rotation reached the destroyed
    // activity too, which logged out a second time on the dead activity (its quit() cleared the view
    // models the new one had inherited)
    @Test
    fun aProbeAnsweringAfterARotationIsHandledByTheNewActivityOnly() {
        val probes = mutableListOf<(SubsonicResponse?) -> Unit>()
        ServerAddress.probe = ServerAddress.Probe { _, answer -> probes += answer }
        try {
            screen.signedIn()
            Preferences.setLocalAddress("http://192.168.1.10:4533")
            screen.launch()
            assertEquals("the start's check probes the local address", 1, probes.size)

            screen.recreate()
            screen.idle()

            probes.single()(SubsonicResponse().apply { status = "ok"; type = "gonic" })
            screen.idle()

            assertEquals(R.id.loginFragment, screen.destination)
            assertEquals("one refusal, from the new activity", 1, ShadowToast.shownToastCount())
        } finally {
            ServerAddress.reset()
        }
    }

    // Bug fix (UI-D): back from another app with the question still up, a second failed check
    // put a second question over it
    @Test
    fun aSecondFailedCheckDoesntStackASecondQuestion() {
        screen.signedIn().launch()
        screen.server.last("ping").fail()
        screen.idle()

        screen.controller().pause().stop()
        screen.controller().start().resume()
        screen.idle()
        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, unreachableDialogs().size)
    }

    // ---- The Tailscale check (docs/superpowers/specs/2026-11-19-tailscale-off-alert-design.md) ----

    private fun tailscaleDialogs() =
        screen.activity.supportFragmentManager.fragments.filterIsInstance<TailscaleOffDialog>()

    private fun pressTailscale(button: Int) {
        (tailscaleDialogs().single().dialog as androidx.appcompat.app.AlertDialog).getButton(button).performClick()
        screen.idle()
    }

    // The activities started for Tailscale (the notification permission is asked at launch too)
    private fun tailscaleStarts(): Int =
        generateSequence { shadowOf(screen.activity).nextStartedActivity }
            .count { (it.component?.packageName ?: it.`package`) == TailscaleStatus.PACKAGE }

    /** Signed in, online, Tailscale installed and off, and the server not answering. */
    private fun serverDownWithTailscaleOff() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.off()
        screen.signedIn().launch()
        screen.server.last("ping").fail()
        screen.idle()
    }

    @Test
    fun aServerThatDoesntAnswerWithTailscaleOffSaysTailscaleIsOff() {
        serverDownWithTailscaleOff()

        assertEquals(1, tailscaleDialogs().size)
        assertTrue(unreachableDialogs().isEmpty())
    }

    @Test
    fun withTailscaleOnTheGenericQuestionStays() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.on()
        screen.signedIn().launch()

        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, unreachableDialogs().size)
        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun withoutTailscaleInstalledTheGenericQuestionStays() {
        TailscaleFakes.online()
        TailscaleFakes.off()
        screen.signedIn().launch()

        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, unreachableDialogs().size)
        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun offlineTheGenericQuestionStays() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.off()
        screen.signedIn().launch()
        TailscaleFakes.offline()

        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, unreachableDialogs().size)
        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun continueAnywayQuietsBothQuestionsForAnHour() {
        serverDownWithTailscaleOff()

        pressTailscale(android.content.DialogInterface.BUTTON_NEGATIVE)
        assertTrue(tailscaleDialogs().isEmpty())
        assertTrue(!Preferences.showServerUnreachableDialog())

        screen.controller().pause().stop()
        screen.controller().start().resume()
        screen.idle()
        screen.server.last("ping").fail()
        screen.idle()

        assertTrue(tailscaleDialogs().isEmpty())
        assertTrue(unreachableDialogs().isEmpty())
    }

    @Test
    fun openTailscaleStartsTailscaleAndDoesntQuiet() {
        serverDownWithTailscaleOff()

        pressTailscale(android.content.DialogInterface.BUTTON_POSITIVE)

        assertEquals(1, tailscaleStarts())
        assertTrue(tailscaleDialogs().isEmpty())
        assertTrue(Preferences.showServerUnreachableDialog())
    }

    @Test
    fun openTailscaleAfterItWasUninstalledJustCloses() {
        serverDownWithTailscaleOff()
        TailscaleFakes.uninstalled()

        pressTailscale(android.content.DialogInterface.BUTTON_POSITIVE)

        assertEquals(0, tailscaleStarts())
        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun goToLoginFromTheTailscaleQuestionLogsOut() {
        serverDownWithTailscaleOff()

        pressTailscale(android.content.DialogInterface.BUTTON_NEUTRAL)

        assertEquals(R.id.loginFragment, screen.destination)
    }

    @Test
    fun aSecondFailedCheckDoesntStackASecondTailscaleQuestion() {
        serverDownWithTailscaleOff()

        screen.controller().pause().stop()
        screen.controller().start().resume()
        screen.idle()
        screen.server.last("ping").fail()
        screen.idle()

        assertEquals(1, tailscaleDialogs().size)
        assertTrue(unreachableDialogs().isEmpty())
    }

    // ---- Playback stopped by Tailscale being off: the question in the app ----

    private val appContext: android.content.Context get() = screen.activity.applicationContext

    /** Signed in, online, Tailscale off, and the server answering the start's check. */
    private fun playingWithTheServerAnswering() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.off()
        screen.signedIn().launch()
        screen.server.last("ping").reply { it.type = "navidrome"; it.serverVersion = "0.53.3" }
        screen.idle()
    }

    private fun playbackStops() {
        TailscaleOffNotice.show(appContext, gaveUp = false)
        screen.idle()
    }

    private fun tailscaleNotificationUp() =
        shadowOf(appContext.getSystemService(android.app.NotificationManager::class.java)).activeNotifications
            .any { it.id == TailscaleOffNotice.NOTIFICATION_ID }

    @Test
    fun playbackStoppingByTailscaleAsksInTheApp() {
        playingWithTheServerAnswering()

        playbackStops()

        assertEquals(1, tailscaleDialogs().size)
    }

    @Test
    fun thePlaybackQuestionIgnoresTheQuietHour() {
        playingWithTheServerAnswering()
        Preferences.setServerUnreachableDatetime()

        playbackStops()

        assertEquals(1, tailscaleDialogs().size)
    }

    @Test
    fun musicPlayingAgainClosesThePlaybackQuestion() {
        playingWithTheServerAnswering()
        playbackStops()

        TailscaleOffNotice.clear(appContext)
        screen.idle()

        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun musicPlayingAgainLeavesTheOpeningQuestionUp() {
        serverDownWithTailscaleOff()

        playbackStops()
        assertEquals(1, tailscaleDialogs().size)
        TailscaleOffNotice.clear(appContext)
        screen.idle()

        assertEquals(1, tailscaleDialogs().size)
    }

    @Test
    fun continueAnywayOnThePlaybackQuestionDoesntComeBackOnRotation() {
        playingWithTheServerAnswering()
        playbackStops()

        pressTailscale(android.content.DialogInterface.BUTTON_NEGATIVE)
        screen.recreate()

        assertTrue(tailscaleDialogs().isEmpty())
        assertTrue(tailscaleNotificationUp())
        assertTrue("the playback question sets no quiet", Preferences.showServerUnreachableDialog())
    }

    @Test
    fun retriesAfterContinueAnywayDontAskAgain() {
        playingWithTheServerAnswering()
        playbackStops()
        pressTailscale(android.content.DialogInterface.BUTTON_NEGATIVE)

        playbackStops()
        TailscaleOffNotice.show(appContext, gaveUp = true)
        screen.idle()

        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun aPlaybackAlertOverTheGenericQuestionDoesntStack() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.on()
        screen.signedIn().launch()
        screen.server.last("ping").fail()
        screen.idle()

        playbackStops()

        assertEquals(1, unreachableDialogs().size)
        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun aSkippedPlaybackAlertDoesntComeBackAfterRotation() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.on()
        screen.signedIn().launch()
        screen.server.last("ping").fail()
        screen.idle()
        playbackStops()

        (unreachableDialogs().single().dialog as androidx.appcompat.app.AlertDialog).getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        screen.idle()
        screen.recreate()

        assertTrue(tailscaleDialogs().isEmpty())
    }

    @Test
    fun anUnansweredPlaybackQuestionStaysUpAcrossRotation() {
        playingWithTheServerAnswering()
        playbackStops()

        screen.recreate()
        screen.idle()

        assertEquals(1, tailscaleDialogs().size)
        assertEquals(true, TailscaleOffNotice.playbackStopped.value)
    }

    @Test
    fun aRestoredPlaybackQuestionClosesIfMusicCameBack() {
        playingWithTheServerAnswering()
        playbackStops()

        screen.controller().pause().stop()
        TailscaleOffNotice.clear(appContext)
        screen.recreate()

        assertTrue(tailscaleDialogs().isEmpty())
    }

    // NET-6: a password changed on the server made every page load nothing, and nothing said why

    private fun signInAgainDialogs() =
        screen.activity.supportFragmentManager.fragments.filterIsInstance<SignInAgainDialog>()

    private fun refusingTheLogin() {
        screen.server.last("ping").reply {
            it.type = "navidrome"
            it.status = "failed"
            it.error = com.cappielloantonio.tempo.subsonic.models.Error().apply { code = 40; message = "Wrong username or password" }
        }
        screen.idle()
    }

    private fun press(button: Int) {
        (signInAgainDialogs().single().dialog as androidx.appcompat.app.AlertDialog).getButton(button).performClick()
        screen.idle()
    }

    @Test
    fun aServerThatRefusesTheLoginAsksToSignInAgain() {
        screen.signedIn().launch()

        refusingTheLogin()

        assertEquals(1, signInAgainDialogs().size)
        assertTrue(unreachableDialogs().isEmpty())
        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun goingToLoginFromTheQuestionLogsOut() {
        screen.signedIn().launch()
        refusingTheLogin()

        press(android.content.DialogInterface.BUTTON_POSITIVE)

        assertEquals(R.id.loginFragment, screen.destination)
        assertNull(Preferences.getPassword())
    }

    @Test
    fun notNowIsntAskedAgainTheSameDay() {
        screen.signedIn().launch()
        refusingTheLogin()
        press(android.content.DialogInterface.BUTTON_NEGATIVE)
        assertTrue(signInAgainDialogs().isEmpty())

        screen.controller().pause().stop()
        screen.controller().start().resume()
        screen.idle()
        refusingTheLogin()

        assertTrue(signInAgainDialogs().isEmpty())
        assertEquals(R.id.homeFragment, screen.destination)
    }

    // ---- Share links ----

    @Test
    fun textSentToTempoThatIsntAShareLinkSaysSo() {
        screen.signedIn().launch()

        screen.controller().newIntent(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "just some words"))
        screen.idle()

        assertEquals(screen.activity.getString(R.string.share_link_not_a_share), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aShareLinkOpenedSignedOutAsksToLogIn() {
        screen.launch()

        screen.controller().newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.example.com/share/abc123")))
        screen.idle()

        assertEquals(screen.activity.getString(R.string.share_link_login), ShadowToast.getTextOfLatestToast())
    }

    // ---- The player sheet ----

    @Test
    fun backWithThePlayerOpenClosesItToTheMiniPlayer() {
        screen.signedIn().launch()
        screen.activity.setBottomSheetInPeek(true)
        screen.activity.expandBottomSheet()
        screen.idle()
        assertEquals(BottomSheetBehavior.STATE_EXPANDED, sheet().state)

        screen.activity.onBackPressed()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))

        assertEquals(BottomSheetBehavior.STATE_COLLAPSED, sheet().state)
        assertEquals(R.id.homeFragment, screen.destination)
    }

    @Test
    fun noQueueHidesTheMiniPlayer() {
        screen.signedIn().launch()
        screen.activity.setBottomSheetInPeek(true)

        screen.activity.setBottomSheetInPeek(false)
        screen.idle()

        assertEquals(BottomSheetBehavior.STATE_HIDDEN, sheet().state)
    }

    // ---- Logging out ----

    @Test
    fun loggingOutForgetsTheLoginAndOpensTheLoginPage() {
        screen.signedIn().launch()

        screen.activity.quit()
        screen.idle()

        assertNull(Preferences.getPassword())
        assertNull(Preferences.getServer())
        assertEquals(R.id.loginFragment, screen.destination)
        assertEquals(View.GONE, screen.activity.bind.bottomNavigation.visibility)
    }

    // Logging out clears the activity's view models: what the activity's parts and the player
    // follow must be the ones the pages get afterwards (code review of UI-D; before, the sheet, the
    // share links, the server check and the player kept the cleared ones, so after logging in again
    // the player's colours went to a model nothing watched)
    @Test
    fun afterLoggingOutAndInThePlayerAndTheSheetFollowTheNewViewModels() {
        screen.signedIn().launch()
        screen.activity.quit()
        screen.idle()
        screen.signedIn()
        screen.activity.goFromLogin()
        screen.idle()

        val tint = androidx.lifecycle.ViewModelProvider(screen.activity)[com.cappielloantonio.tempo.viewmodel.PlayerTintViewModel::class.java]
        assertTrue("the sheet and the player watch the new colours", tint.colors.hasObservers())

        screen.activity.setBottomSheetInPeek(true)
        screen.idle()
        val main = androidx.lifecycle.ViewModelProvider(screen.activity)[com.cappielloantonio.tempo.viewmodel.MainViewModel::class.java]
        assertEquals(sheet().peekHeight.coerceAtLeast(screen.activity.bind.bottomNavigation.layoutParams.height), main.bottomCover.value)
    }
}

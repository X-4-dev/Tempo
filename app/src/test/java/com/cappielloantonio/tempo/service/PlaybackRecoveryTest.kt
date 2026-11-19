package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.subsonic.ServerAddress
import com.cappielloantonio.tempo.subsonic.models.SubsonicResponse
import com.cappielloantonio.tempo.testing.AppRule
import com.cappielloantonio.tempo.testing.TailscaleFakes
import com.cappielloantonio.tempo.util.TailscaleStatus
import com.cappielloantonio.tempo.util.Preferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * After a network error the player is prepared again on a growing delay (2 s, 5 s, 10 s, 20 s, 30 s,
 * then 60 s four times: about five minutes), at once when a network comes back, and not at all for
 * errors that aren't the network's. Characterises the behaviour before the playback refactor
 * (archive/handoff/CODE_HEALTH_ROADMAP.md, PB-11 will widen what is retried).
 */
@RunWith(AndroidJUnit4::class)
class PlaybackRecoveryTest {
    @get:Rule
    val app = AppRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val player: Player = mock(Player::class.java)
    private lateinit var recovery: PlaybackRecovery

    @Before
    fun setUp() {
        recovery = PlaybackRecovery(context, player)
    }

    @After
    fun tearDown() {
        recovery.release()
        ServerAddress.reset()
    }

    private fun error(code: Int) = PlaybackException("test", null, code)

    private val networkError get() = error(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)

    /** The player is still in its error state, so a retry prepares it. */
    private fun failing() {
        `when`(player.playerError).thenReturn(networkError)
    }

    private fun after(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun connectivity() = shadowOf(context.getSystemService(ConnectivityManager::class.java))

    @Test
    fun aNetworkErrorPreparesThePlayerAgainAfterTwoSeconds() {
        failing()
        recovery.onPlayerError(networkError)

        after(1_999)
        verify(player, never()).prepare()
        after(1)
        verify(player).prepare()
    }

    @Test
    fun aRetryOnTheLocalAddressDecidesTheAddressAgainFirst() {
        // NET-2: started at home on the local address, playback retried it for ever after leaving
        Preferences.setServer("https://music.example")
        Preferences.setLocalAddress("http://192.168.1.2:4533")
        Preferences.setInUseServerAddress("http://192.168.1.2:4533")
        val probed = mutableListOf<(SubsonicResponse?) -> Unit>()
        ServerAddress.probe = ServerAddress.Probe { _, answer -> probed += answer }
        failing()
        recovery.onPlayerError(networkError)

        after(2_000)
        assertEquals(1, probed.size)
        verify(player, never()).prepare()

        // The local address doesn't answer: the stream opens again on the public one
        probed.single()(null)
        verify(player).prepare()
        assertEquals("https://music.example", Preferences.getInUseServerAddress())
    }

    @Test
    fun aRetryAnsweredAfterTheServiceWentPreparesNothing() {
        Preferences.setServer("https://music.example")
        Preferences.setLocalAddress("http://192.168.1.2:4533")
        val probed = mutableListOf<(SubsonicResponse?) -> Unit>()
        ServerAddress.probe = ServerAddress.Probe { _, answer -> probed += answer }
        failing()
        recovery.onPlayerError(networkError)
        after(2_000)

        recovery.release()
        probed.single()(null)

        verify(player, never()).prepare()
    }

    @Test
    fun eachFurtherErrorWaitsLongerThanTheOneBefore() {
        failing()
        recovery.onPlayerError(networkError)
        after(2_000)
        verify(player, times(1)).prepare()

        // The retry failed: the next one is 5 s away
        recovery.onPlayerError(networkError)
        after(4_999)
        verify(player, times(1)).prepare()
        after(1)
        verify(player, times(2)).prepare()

        recovery.onPlayerError(networkError)
        after(10_000)
        verify(player, times(3)).prepare()
    }

    @Test
    fun itGivesUpAfterNineRetries() {
        failing()
        val delays = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000, 60_000, 60_000, 60_000, 60_000)
        for ((i, delay) in delays.withIndex()) {
            recovery.onPlayerError(networkError)
            after(delay)
            verify(player, times(i + 1)).prepare()
        }

        recovery.onPlayerError(networkError)
        after(10 * 60_000)
        verify(player, times(delays.size)).prepare()
    }

    @Test
    fun aTimeoutAndAnUnspecifiedReadErrorAreRetriedToo() {
        failing()
        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        after(2_000)
        verify(player, times(1)).prepare()

        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        after(5_000)
        verify(player, times(2)).prepare()
    }

    private fun httpError(status: Int) = PlaybackException(
        "test",
        androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(
            status, null, null, emptyMap(), androidx.media3.datasource.DataSpec(android.net.Uri.parse("https://music.example/rest/stream")), ByteArray(0)
        ),
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    )

    @Test
    fun aBusyServerIsRetriedWithTheBackOff() {
        // PB-11: Navidrome restarting, a transcoder busy (HTTP 502, 503, 504)
        for (status in listOf(502, 503, 504)) {
            org.mockito.Mockito.clearInvocations(player)
            failing()
            recovery.onPlayerError(httpError(status))
            after(2_000)
            verify(player).prepare()
            recovery.onPlaybackStateChanged(Player.STATE_READY)
        }
    }

    @Test
    fun anotherServerErrorIsNotRetried() {
        failing()
        recovery.onPlayerError(httpError(500))
        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        after(10 * 60_000)
        verify(player, never()).prepare()
    }

    @Test
    fun anUnreadableSongIsSkippedForTheNext() {
        `when`(player.hasNextMediaItem()).thenReturn(true)

        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))

        verify(player).seekToNextMediaItem()
        verify(player).prepare()
    }

    // A truncated file: the extractor runs out of bytes, reported as a plain read error, and it was
    // retried for five minutes (H13). A cut stream with no length looks the same, so it gets one try
    private fun endOfFile() = PlaybackException("test", java.io.EOFException(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    @Test
    fun aFileThatEndsTooSoonIsTriedOnceMore() {
        `when`(player.hasNextMediaItem()).thenReturn(true)

        recovery.onPlayerError(endOfFile())

        verify(player, never()).seekToNextMediaItem()
    }

    @Test
    fun aFileThatEndsTooSoonTwiceIsSkipped() {
        `when`(player.hasNextMediaItem()).thenReturn(true)

        recovery.onPlayerError(endOfFile())
        recovery.onPlayerError(endOfFile())

        verify(player).seekToNextMediaItem()
    }

    // The place in the queue is another song's by then, or the same song much later (repeat all):
    // one cut stream isn't a truncated file
    @Test
    fun aSongEndingTooSoonAfterThePlayerMovedOnGetsItsOwnTry() {
        `when`(player.hasNextMediaItem()).thenReturn(true)
        recovery.onPlayerError(endOfFile())
        recovery.onMediaItemTransition(null, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)

        recovery.onPlayerError(endOfFile())

        verify(player, never()).seekToNextMediaItem()
    }

    @Test
    fun theNextSongEndingTooSoonGetsItsOwnTry() {
        `when`(player.hasNextMediaItem()).thenReturn(true)
        recovery.onPlayerError(endOfFile())
        recovery.onPlayerError(endOfFile())
        `when`(player.currentMediaItemIndex).thenReturn(1)

        recovery.onPlayerError(endOfFile())

        verify(player).seekToNextMediaItem()
    }

    @Test
    fun unreadableSongsAreSkippedAtMostThreeInARowUntilOnePlays() {
        `when`(player.hasNextMediaItem()).thenReturn(true)
        val decoding = error(PlaybackException.ERROR_CODE_DECODING_FAILED)

        repeat(5) { recovery.onPlayerError(decoding) }
        verify(player, times(PlaybackRecovery.MAX_SKIPS)).seekToNextMediaItem()

        recovery.onPlaybackStateChanged(Player.STATE_READY)
        recovery.onPlayerError(decoding)
        verify(player, times(PlaybackRecovery.MAX_SKIPS + 1)).seekToNextMediaItem()
    }

    @Test
    fun theLastSongUnreadableStaysPut() {
        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED))

        verify(player, never()).seekToNextMediaItem()
        verify(player, never()).prepare()
    }

    @Test
    fun anErrorThatIsNotTheNetworksStopsARecoveryUnderWay() {
        failing()
        recovery.onPlayerError(networkError)
        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_DECODING_FAILED))

        after(10 * 60_000)
        verify(player, never()).prepare()
    }

    @Test
    fun theRetryIsDroppedOnceThePlayerIsReadyAgain() {
        failing()
        recovery.onPlayerError(networkError)
        recovery.onPlaybackStateChanged(Player.STATE_READY)

        after(10 * 60_000)
        verify(player, never()).prepare()
    }

    @Test
    fun aRecoveryAfterTheReadyStateStartsAgainFromTheShortestDelay() {
        failing()
        recovery.onPlayerError(networkError)
        after(2_000)
        recovery.onPlayerError(networkError)
        recovery.onPlaybackStateChanged(Player.STATE_READY)

        recovery.onPlayerError(networkError)
        after(2_000)
        verify(player, times(2)).prepare()
    }

    @Test
    fun aRetryFindsThePlayerFineAndLeavesItAlone() {
        // Something else (the user's Play) cleared the error before the retry came round
        `when`(player.playerError).thenReturn(null)
        recovery.onPlayerError(networkError)
        after(2_000)
        verify(player, never()).prepare()
    }

    @Test
    fun aNetworkComingBackRetriesAtOnce() {
        failing()
        recovery.onPlayerError(networkError)
        val callbacks = connectivity().networkCallbacks
        assertEquals(1, callbacks.size)

        callbacks.single().onAvailable(mock(android.net.Network::class.java))
        after(0)
        verify(player, times(1)).prepare()

        // and the timed retry it replaced doesn't come as well
        after(1_999)
        verify(player, times(1)).prepare()
    }

    @Test
    fun aNetworkComingBackWithNothingToRecoverDoesNothing() {
        failing()
        connectivity().networkCallbacks.single().onAvailable(mock(android.net.Network::class.java))
        after(0)
        verify(player, never()).prepare()
    }

    @Test
    fun releaseLetsGoOfThePlayerAndTheNetworkAndCancelsTheRetry() {
        failing()
        recovery.onPlayerError(networkError)
        recovery.release()

        verify(player).removeListener(recovery)
        assertTrue(connectivity().networkCallbacks.isEmpty())
        after(10 * 60_000)
        verify(player, never()).prepare()
    }

    @Test
    fun itListensToThePlayerItWasGiven() {
        verify(player).addListener(recovery)
    }

    // ---- Tailscale off (docs/superpowers/specs/2026-11-19-tailscale-off-alert-design.md) ----

    private val notifications get() = shadowOf(context.getSystemService(android.app.NotificationManager::class.java))

    private fun tailscaleNotice(): android.app.Notification? =
        notifications.activeNotifications.firstOrNull { it.id == TailscaleOffNotice.NOTIFICATION_ID }?.notification

    private fun noticeText() = tailscaleNotice()?.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()

    /** Online, Tailscale installed and off. */
    private fun tailscaleOff() {
        TailscaleFakes.online()
        TailscaleFakes.installed()
        TailscaleFakes.off()
    }

    /** A local address whose probes wait for the test to answer them. */
    private fun withLocalAddress(): MutableList<(SubsonicResponse?) -> Unit> {
        Preferences.setServer("https://music.example")
        Preferences.setLocalAddress("http://192.168.1.2:4533")
        val probed = mutableListOf<(SubsonicResponse?) -> Unit>()
        ServerAddress.probe = ServerAddress.Probe { _, answer -> probed += answer }
        return probed
    }

    private fun clearTailscale() {
        TailscaleOffNotice.clear(context)
        TailscaleOffNotice.reset()
        TailscaleStatus.reset()
    }

    @Test
    fun theFirstErrorAloneRaisesNoTailscaleNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(1_999)

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun aRetryWithTailscaleOffRaisesTheNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            assertNotNull(tailscaleNotice())
            assertEquals(true, TailscaleOffNotice.playbackStopped.value)
            verify(player).prepare()
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun atHomeWithTheLocalAddressAnsweringNoNotice() {
        tailscaleOff()
        val probed = withLocalAddress()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            probed.single()(SubsonicResponse().apply { status = "ok"; type = "navidrome" })

            assertNull(tailscaleNotice())
            verify(player).prepare()
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun theLocalAddressNotAnsweringRaisesIt() {
        tailscaleOff()
        val probed = withLocalAddress()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            assertNull("not before the local address has answered", tailscaleNotice())

            probed.single()(null)

            assertNotNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun withTailscaleOnNoNotice() {
        tailscaleOff()
        TailscaleFakes.on()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun offlineNoNotice() {
        tailscaleOff()
        TailscaleFakes.offline()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun playingSteadilyForThirtySecondsClearsTheNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            recovery.onPlaybackStateChanged(Player.STATE_READY)
            after(29_999)
            assertNotNull("a few seconds of cached audio aren't the music back", tailscaleNotice())

            after(1)
            assertNull(tailscaleNotice())
            assertEquals(false, TailscaleOffNotice.playbackStopped.value)
        } finally {
            clearTailscale()
        }
    }

    // Device check 2026-11-19: a partly cached song played a few seconds, failed, played again...
    // and each "ready" ended the outage, so the alert came back with sound every 15-30 s
    @Test
    fun aStutterOnCachedAudioStaysOneOutage() {
        tailscaleOff()
        failing()
        val raised = mutableListOf<Boolean>()
        val observer = androidx.lifecycle.Observer<Boolean> { if (it) raised += it }
        TailscaleOffNotice.playbackStopped.observeForever(observer)
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            assertEquals(1, raised.size)

            repeat(3) {
                recovery.onPlaybackStateChanged(Player.STATE_READY)
                after(8_000)
                recovery.onPlayerError(networkError)
                after(2_000)
            }

            assertNotNull(tailscaleNotice())
            assertEquals("asked once for the whole stutter", 1, raised.size)
            // and the error after each short play stops the wait: no clear 30 s after the first ready
            after(30_000)
            assertNotNull(tailscaleNotice())
        } finally {
            TailscaleOffNotice.playbackStopped.removeObserver(observer)
            clearTailscale()
        }
    }

    @Test
    fun releaseDuringTheSteadyWaitClearsAtOnce() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            recovery.onPlaybackStateChanged(Player.STATE_READY)

            recovery.release()

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun givingUpChangesTheText() {
        tailscaleOff()
        failing()
        try {
            val delays = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000, 60_000, 60_000, 60_000, 60_000)
            for (delay in delays) {
                recovery.onPlayerError(networkError)
                after(delay)
            }
            assertEquals(context.getString(com.cappielloantonio.tempo.R.string.tailscale_off_notification_text), noticeText())

            recovery.onPlayerError(networkError)

            assertEquals(context.getString(com.cappielloantonio.tempo.R.string.tailscale_off_notification_text_gave_up), noticeText())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun releaseClearsTheNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            recovery.release()

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun aProbeAnsweringAfterReleasePostsNothing() {
        tailscaleOff()
        val probed = withLocalAddress()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            recovery.release()
            probed.single()(null)

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun tailscaleOnAtALaterRetryClearsTheNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            assertNotNull(tailscaleNotice())

            // Tailscale on, the server still down for another reason
            TailscaleFakes.on()
            recovery.onPlayerError(networkError)
            after(5_000)
            assertNull(tailscaleNotice())

            for (delay in longArrayOf(10_000, 20_000, 30_000, 60_000, 60_000, 60_000, 60_000)) {
                recovery.onPlayerError(networkError)
                after(delay)
            }
            recovery.onPlayerError(networkError)
            assertNull("no stale \"Turn Tailscale on\" at the give-up", tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun aDeadZoneDuringTheOutageKeepsTheNoticeAndDoesntAskAgain() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)
            TailscaleOffNotice.acknowledge()

            TailscaleFakes.offline()
            recovery.onPlayerError(networkError)
            after(5_000)
            assertNotNull("offline says nothing of Tailscale", tailscaleNotice())

            TailscaleFakes.online()
            recovery.onPlayerError(networkError)
            after(10_000)
            assertNotNull(tailscaleNotice())
            assertEquals("the answered question isn't asked again", false, TailscaleOffNotice.playbackStopped.value)
        } finally {
            clearTailscale()
        }
    }

    @Test
    fun anEmptiedQueueClearsTheNotice() {
        tailscaleOff()
        failing()
        try {
            recovery.onPlayerError(networkError)
            after(2_000)

            recovery.onTimelineChanged(androidx.media3.common.Timeline.EMPTY, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED)

            assertNull(tailscaleNotice())
        } finally {
            clearTailscale()
        }
    }
}

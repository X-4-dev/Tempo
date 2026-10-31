package com.cappielloantonio.tempo.service

import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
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
 * (handoff/CODE_HEALTH_ROADMAP.md, PB-11 will widen what is retried).
 */
@RunWith(AndroidJUnit4::class)
class PlaybackRecoveryTest {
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

    @Test
    fun aServerErrorIsNotRetriedToday() {
        // Today: an HTTP 5xx (Navidrome restarting, a transcoder failing) leaves the player stopped.
        // PB-11 means to retry it with a back-off; change this test then.
        failing()
        recovery.onPlayerError(error(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        after(10 * 60_000)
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
}

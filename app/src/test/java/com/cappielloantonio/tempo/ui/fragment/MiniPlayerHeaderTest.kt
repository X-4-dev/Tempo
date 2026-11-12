package com.cappielloantonio.tempo.ui.fragment

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * The mini player's buttons and header (v1 review FRAG-8): play and next pressed the full player's
 * buttons, built only after the first frame, so a tap just after a cold start found none and
 * crashed; they now go to the player. The header asked for a view the sheet might not have.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class MiniPlayerHeaderTest {

    private fun pausedPlayer(): Player = mock(Player::class.java).also {
        `when`(it.playbackState).thenReturn(Player.STATE_READY)
        `when`(it.playWhenReady).thenReturn(false)
        `when`(it.isCommandAvailable(anyInt())).thenReturn(true)
    }

    @Test
    fun playGoesStraightToThePlayerWithNoFullPlayerBuilt() {
        val player = pausedPlayer()
        PlayerBottomSheetFragment.playPause(player)
        verify(player).play()
    }

    @Test
    fun pauseToo() {
        val player = pausedPlayer()
        `when`(player.playWhenReady).thenReturn(true)
        PlayerBottomSheetFragment.playPause(player)
        verify(player).pause()
    }

    @Test
    fun nextGoesStraightToThePlayer() {
        val player = pausedPlayer()
        PlayerBottomSheetFragment.next(player)
        verify(player).seekToNext()
    }

    @Test
    fun nextIsntSentWhenThePlayerRefusesIt() {
        val player = pausedPlayer()
        `when`(player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)).thenReturn(false)
        PlayerBottomSheetFragment.next(player)
        verify(player, never()).seekToNext()
    }

    @Test
    fun withNoPlayerATapDoesNothing() {
        PlayerBottomSheetFragment.playPause(null)
        PlayerBottomSheetFragment.next(null)
    }

    // The player's length is C.TIME_UNSET until the stream is opened: cast to seconds as it was, the
    // bar's end became about 1.5 billion seconds and the bar stayed empty
    @Test
    fun anUnknownLengthIsNoLengthForTheBar() {
        assertEquals(0, PlayerBottomSheetFragment.seekBarMax(C.TIME_UNSET))
        assertEquals(0, PlayerBottomSheetFragment.seekBarMax(0))
        assertEquals(215, PlayerBottomSheetFragment.seekBarMax(215_900))
    }

    @Test
    fun aSheetWithNoViewHasNoHeader() {
        // The sheet's onSlide asked a player fragment with no view, which threw
        assertNull(PlayerBottomSheetFragment().playerHeader)
    }
}

package com.cappielloantonio.tempo.ui.fragment

import android.content.Context
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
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
 * The mini player's buttons and header before the full player exists (v1 review FRAG-8): the full
 * player is built after the first frame, so a tap on play or next just after a cold start found no
 * button and crashed; the header asked for a view the sheet might not have.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class MiniPlayerHeaderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun pausedPlayer(): Player = mock(Player::class.java).also {
        `when`(it.playbackState).thenReturn(Player.STATE_READY)
        `when`(it.playWhenReady).thenReturn(false)
        `when`(it.isCommandAvailable(anyInt())).thenReturn(true)
    }

    @Test
    fun beforeTheFullPlayerIsBuiltPlayGoesStraightToThePlayer() {
        val player = pausedPlayer()
        PlayerBottomSheetFragment.pressPlayerButton(FrameLayout(context), R.id.exo_play_pause, player) { Util.handlePlayPauseButtonAction(it) }
        verify(player).play()
    }

    @Test
    fun beforeTheFullPlayerIsBuiltNextGoesStraightToThePlayer() {
        val player = pausedPlayer()
        PlayerBottomSheetFragment.pressPlayerButton(FrameLayout(context), R.id.exo_next, player) { it.seekToNext() }
        verify(player).seekToNext()
    }

    @Test
    fun onceBuiltTheFullPlayersButtonIsPressedAsBefore() {
        val player = pausedPlayer()
        var clicks = 0
        val root = FrameLayout(context).apply {
            addView(ImageButton(context).apply { id = R.id.exo_play_pause; setOnClickListener { clicks++ } })
        }
        PlayerBottomSheetFragment.pressPlayerButton(root, R.id.exo_play_pause, player) { Util.handlePlayPauseButtonAction(it) }
        assertEquals(1, clicks)
        verify(player, never()).play()
    }

    @Test
    fun withNeitherAButtonNorAPlayerATapDoesNothing() {
        PlayerBottomSheetFragment.pressPlayerButton(null, R.id.exo_next, null) { it.seekToNext() }
    }

    @Test
    fun aSheetWithNoViewHasNoHeader() {
        // The sheet's onSlide asked a player fragment with no view, which threw
        assertNull(PlayerBottomSheetFragment().playerHeader)
    }
}

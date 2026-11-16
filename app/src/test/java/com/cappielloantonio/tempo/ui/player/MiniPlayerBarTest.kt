package com.cappielloantonio.tempo.ui.player

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.testing.Screens
import com.cappielloantonio.tempo.databinding.PlayerHeaderBottomSheetBinding
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** The mini player bar, shared by the sheet's header and the queue page (queue mini player spec). */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class MiniPlayerBarTest {

    // App stands in (the cover loader reads the app's settings)
    private val screens = Screens()
    private val bind = PlayerHeaderBottomSheetBinding.inflate(LayoutInflater.from(screens.context))

    @After
    fun tearDown() {
        screens.close()
    }

    private fun song(title: String, artist: String = "Miles Davis"): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setExtras(bundleOf("title" to title, "artist" to artist))
            .build()

    private fun player(playing: Boolean = false, hasNext: Boolean = true): Player = mock(Player::class.java).also {
        `when`(it.mediaMetadata).thenReturn(song("So What"))
        `when`(it.contentDuration).thenReturn(545_000L)
        `when`(it.isPlaying).thenReturn(playing)
        `when`(it.hasNextMediaItem()).thenReturn(hasNext)
        `when`(it.playbackState).thenReturn(Player.STATE_READY)
        `when`(it.playWhenReady).thenReturn(playing)
        `when`(it.isCommandAvailable(anyInt())).thenReturn(true)
    }

    @Test
    fun connectFillsTitleArtistAndPlayingState() {
        MiniPlayerBar(bind).connect(player(playing = true))

        assertEquals("So What", bind.playerHeaderMediaTitleLabel.text.toString())
        assertEquals(View.VISIBLE, bind.playerHeaderMediaTitleLabel.visibility)
        assertEquals("Miles Davis", bind.playerHeaderMediaArtistLabel.text.toString())
        assertEquals(View.VISIBLE, bind.playerHeaderMediaArtistLabel.visibility)
        assertTrue(bind.playerHeaderButton.isChecked)
    }

    // Paused part way through, the line showed nothing until play (emulator, 2026-11-16)
    @Test
    fun aPausedSongShowsWhereItIs() {
        val player = player(playing = false)
        `when`(player.currentPosition).thenReturn(29_000L)

        MiniPlayerBar(bind).connect(player)

        assertEquals(29, bind.playerHeaderSeekBar.progress)
    }

    // Next while paused starts the next song at 0:00, still paused: no tick comes to show it
    @Test
    fun aPausedSongChangeMovesTheLine() {
        val player = player(playing = false)
        `when`(player.currentPosition).thenReturn(29_000L)
        val listener = MiniPlayerBar(bind).connect(player)

        `when`(player.currentPosition).thenReturn(0L)
        listener.onEvents(player, Player.Events(FlagSet.Builder().add(Player.EVENT_MEDIA_ITEM_TRANSITION).build()))

        assertEquals(0, bind.playerHeaderSeekBar.progress)
    }

    @Test
    fun nextIsGreyedAtTheQueuesEnd() {
        MiniPlayerBar(bind).connect(player(hasNext = false))

        assertFalse(bind.playerHeaderNextMediaButton.isEnabled)
        assertEquals(0.3f, bind.playerHeaderNextMediaButton.alpha, 0.001f)
    }

    @Test
    fun aSongChangeUpdatesTheBar() {
        val listener = MiniPlayerBar(bind).connect(player())

        listener.onMediaMetadataChanged(song("Freddie Freeloader"))

        assertEquals("Freddie Freeloader", bind.playerHeaderMediaTitleLabel.text.toString())
    }

    @Test
    fun theBarsButtonsGoToThePlayer() {
        val player = player()
        MiniPlayerBar(bind).connect(player)

        bind.playerHeaderButton.performClick()
        verify(player).play()
        bind.playerHeaderNextMediaButton.performClick()
        verify(player).seekToNext()
    }

    @Test
    fun anUnknownLengthLeavesTheBarEmpty() {
        val player = player()
        `when`(player.contentDuration).thenReturn(C.TIME_UNSET)

        MiniPlayerBar(bind).connect(player)

        assertEquals(0, bind.playerHeaderSeekBar.max)
    }

    @Test
    fun afterStopNoTickReadsThePlayer() {
        val player = player(playing = true)
        val bar = MiniPlayerBar(bind)
        bar.connect(player)
        // connect reads it once, to show where the song is
        clearInvocations(player)

        bar.stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))

        verify(player, never()).currentPosition
    }
}

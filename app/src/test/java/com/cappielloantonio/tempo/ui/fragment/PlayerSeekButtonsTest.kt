package com.cappielloantonio.tempo.ui.fragment

import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerControlView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cappielloantonio.tempo.R
import com.cappielloantonio.tempo.service.SEEK_INCREMENT_MS
import com.cappielloantonio.tempo.service.withSeekIncrements
import com.cappielloantonio.tempo.testing.Screens
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Back and on 10 seconds, either side of play as in video players: shuffle · previous · back ·
 * play · on · next · repeat in one row that fits a narrow phone, every button 48dp to the finger,
 * and a tap moves the song 10 s.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(markerClass = [UnstableApi::class])
class PlayerSeekButtonsTest {
    private lateinit var screens: Screens

    @Before
    fun setUp() {
        screens = Screens()
    }

    @After
    fun tearDown() {
        screens.close()
    }

    private val row = listOf(
        "shuffle" to R.id.exo_shuffle,
        "previous" to R.id.exo_prev,
        "back" to R.id.exo_rew,
        "play" to R.id.exo_play_pause,
        "on" to R.id.exo_ffwd,
        "next" to R.id.exo_next,
        "repeat" to R.id.exo_repeat_toggle,
    )

    /**
     * Lays the controls out [widthDp] wide, the row starting at [rowStartDp]: play takes what the six
     * 48dp buttons leave, up to 80dp, and the row sits centred.
     */
    private fun assertRow(widthDp: Int, rowStartDp: Int) {
        val density = screens.context.resources.displayMetrics.density
        val width = (widthDp * density).toInt()
        val player = LayoutInflater.from(screens.context).inflate(R.layout.inner_fragment_player_controller_layout, null)
        player.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY))
        player.layout(0, 0, width, 2000)

        val views = row.map { (name, id) -> name to player.findViewById<View>(id) }
        val laidOut = views.joinToString { (name, view) -> "$name ${view.left}..${view.right}" }
        val start = (rowStartDp * density).toInt()
        var end = start
        for ((name, view) in views) {
            assertTrue("$name ${view.width}x${view.height}px, under 48dp", view.width >= 48 * density && view.height >= 48 * density)
            assertTrue("$name starts at ${view.left}, the one before ends at $end ($laidOut)", view.left >= end)
            end = view.right
        }
        assertTrue("the row ends at $end, the screen at $width", end <= width)
        val before = views.first().second.left - start
        val after = width - views.last().second.right
        assertTrue("$before px before the row, $after after ($laidOut)", Math.abs(before - after) <= 1)

        val play = views.first { it.first == "play" }.second
        val expected = minOf(80, widthDp - rowStartDp - 6 * 48) * density
        assertEquals("play ($laidOut)", expected, play.width.toFloat(), 1f)
        assertEquals("play is round", play.width, play.height)

        // One row: every button centred on play's line (to a pixel: an odd-sized play rounds)
        for ((name, view) in views) {
            assertEquals(name, (play.top + play.bottom) / 2f, (view.top + view.bottom) / 2f, 1f)
        }
    }

    @Test
    fun aSmallPhoneShrinksPlay() = assertRow(340, 0)

    @Test
    fun aNarrowPhoneFitsTheRow() = assertRow(360, 0)

    @Test
    fun aCommonPhoneFitsTheRow() = assertRow(411, 0)

    @Test
    @Config(qualifiers = "land")
    fun inLandscapeTheRowFitsTheRightSide() = assertRow(891, (891 * 0.45).toInt())

    @Test
    @Config(qualifiers = "land")
    fun aNarrowPhoneInLandscapeToo() = assertRow(620, (620 * 0.45).toInt())

    @Test
    fun mediaServicesPlayerMovesBy10Seconds() {
        val exoPlayer = ExoPlayer.Builder(screens.context).withSeekIncrements().build()
        try {
            assertEquals(10_000L, exoPlayer.seekBackIncrement)
            assertEquals(10_000L, exoPlayer.seekForwardIncrement)
        } finally {
            exoPlayer.release()
        }
    }

    @Test
    fun theButtonsMoveTheSong10Seconds() {
        assertEquals(10_000L, SEEK_INCREMENT_MS)

        // On screen: Media3 only updates the controls while they're attached
        val activity = screens.activity().get()
        val controls = LayoutInflater.from(activity).inflate(R.layout.inner_fragment_player_controller, null) as PlayerControlView
        activity.setContentView(controls)
        val player = SeekingPlayer(positionMs = 60_000)
        controls.player = player
        shadowOf(Looper.getMainLooper()).idle()

        val back = controls.findViewById<View>(R.id.exo_rew)
        val on = controls.findViewById<View>(R.id.exo_ffwd)
        assertEquals(View.VISIBLE, back.visibility)
        assertEquals(View.VISIBLE, on.visibility)
        // Our 10 s icons, not Media3's double arrows (it sets its own unless told rewind_icon/fastforward_icon)
        assertEquals(R.drawable.ic_replay_10, shadowOf((back as ImageView).drawable).createdFromResId)
        assertEquals(R.drawable.ic_forward_10, shadowOf((on as ImageView).drawable).createdFromResId)
        // Media3 names them for TalkBack from the player's increments
        assertTrue("${back.contentDescription}", back.contentDescription?.contains("10") == true)
        assertTrue("${on.contentDescription}", on.contentDescription?.contains("10") == true)

        back.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(50_000L, player.positionMs)

        on.performClick()
        on.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(70_000L, player.positionMs)
    }

    /** One seekable 3-minute song, paused, that moves by SEEK_INCREMENT_MS as MediaService's player does. */
    private class SeekingPlayer(var positionMs: Long) : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState(): State = State.Builder()
            .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
            .setPlaylist(listOf(
                MediaItemData.Builder("song")
                    .setMediaItem(MediaItem.Builder().setMediaId("song").build())
                    .setDurationUs(180_000_000)
                    .setIsSeekable(true)
                    .build()
            ))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs(positionMs)
            .setPlaybackState(Player.STATE_READY)
            // Paused, so the position holds still between taps
            .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            .build()

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            this.positionMs = positionMs
            return Futures.immediateVoidFuture()
        }
    }
}

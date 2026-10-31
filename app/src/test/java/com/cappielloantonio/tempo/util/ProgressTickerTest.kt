package com.cappielloantonio.tempo.util

import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The mini player's progress ticker (code health UI-C1): one tick a second while playing, never two
 * chains at once, and none after it is stopped. The old one kept ticking after the player sheet
 * stopped (the app in the background, the browser already released) and started a second chain
 * on every return.
 */
@RunWith(AndroidJUnit4::class)
class ProgressTickerTest {
    private var ticks = 0
    private val ticker = ProgressTicker(Handler(Looper.getMainLooper()), 1_000) { ticks++ }

    private fun after(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun whilePlayingItTicksOnceASecond() {
        ticker.playing(true)
        after(3_000)
        assertEquals(3, ticks)
    }

    @Test
    fun beingToldItIsPlayingAgainDoesNotStartASecondChain() {
        ticker.playing(true)
        after(500)
        ticker.playing(true)
        ticker.playing(true)
        after(3_000)
        assertEquals(3, ticks)
    }

    @Test
    fun pausedItDoesNotTick() {
        ticker.playing(true)
        after(1_000)
        ticker.playing(false)
        after(5_000)
        assertEquals(1, ticks)
    }

    @Test
    fun stoppedItDoesNotTickEvenWhilePlaying() {
        // The sheet stopped (the app went to the background) while the music plays on
        ticker.playing(true)
        ticker.stop()
        after(5_000)
        assertEquals(0, ticks)
    }

    @Test
    fun itStartsAgainAfterAStopWhenToldItIsPlaying() {
        ticker.playing(true)
        ticker.stop()
        ticker.playing(true)
        after(2_000)
        assertEquals(2, ticks)
    }
}

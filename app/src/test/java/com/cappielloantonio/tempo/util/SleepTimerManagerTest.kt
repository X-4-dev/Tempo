package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerManagerTest {

    @Test
    fun remainingTimeReadsMinutesAndSeconds() {
        assertEquals("15:00", SleepTimerManager.formatRemaining(15 * 60_000L))
        assertEquals("1:05", SleepTimerManager.formatRemaining(65_000L))
        assertEquals("90:00", SleepTimerManager.formatRemaining(90 * 60_000L))
    }

    @Test
    fun theLastSecondStillShowsAsOne() {
        assertEquals("0:01", SleepTimerManager.formatRemaining(300L))
        assertEquals("0:00", SleepTimerManager.formatRemaining(0L))
    }

    @Test
    fun fadeGoesFromTheStartVolumeToSilence() {
        val steps = SleepTimerManager.FADE_STEPS
        assertEquals(0.5f, SleepTimerManager.fadeVolume(0.5f, 0, steps), 0.0001f)
        assertEquals(0.25f, SleepTimerManager.fadeVolume(0.5f, steps / 2, steps), 0.0001f)
        assertEquals(0f, SleepTimerManager.fadeVolume(0.5f, steps, steps), 0f)
    }

    @Test
    fun fadeFromAReplayGainVolumeNeverGetsLouder() {
        val steps = SleepTimerManager.FADE_STEPS
        var previous = 0.7f
        for (step in 1..steps) {
            val volume = SleepTimerManager.fadeVolume(0.7f, step, steps)
            assertTrue(volume <= previous)
            previous = volume
        }
    }
}

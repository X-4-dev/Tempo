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

    @Test
    fun endOfTrackComesBackOnlyForAWhile() {
        val now = 1_000_000_000L
        val armedJustNow = now + SleepTimerManager.END_OF_TRACK_RESTORE_WINDOW_MS
        assertEquals(SleepTimerManager.RESTORE_END_OF_TRACK, SleepTimerManager.restoredMode(true, armedJustNow, now))
        // Armed the day before: gone, so it doesn't stop the first song of the day
        assertEquals(SleepTimerManager.RESTORE_NONE, SleepTimerManager.restoredMode(true, now - 1, now))
        // A saved end-of-track from before this limit has no end time at all
        assertEquals(SleepTimerManager.RESTORE_NONE, SleepTimerManager.restoredMode(true, 0L, now))
    }

    @Test
    fun aCountdownComesBackUntilItsEndTime() {
        val now = 1_000_000_000L
        assertEquals(SleepTimerManager.RESTORE_COUNTDOWN, SleepTimerManager.restoredMode(false, now + 60_000L, now))
        assertEquals(SleepTimerManager.RESTORE_NONE, SleepTimerManager.restoredMode(false, now, now))
    }

    @Test
    fun fasterPlaybackLeavesLessRealTime() {
        assertEquals(10_000L, SleepTimerManager.realTimeLeftMs(115_000L, 100_000L, 1.5f))
        assertEquals(15_000L, SleepTimerManager.realTimeLeftMs(115_000L, 100_000L, 1.0f))
        assertEquals(30_000L, SleepTimerManager.realTimeLeftMs(115_000L, 100_000L, 0.5f))
        // No speed reported: the song time as it is
        assertEquals(15_000L, SleepTimerManager.realTimeLeftMs(115_000L, 100_000L, 0f))
    }
}

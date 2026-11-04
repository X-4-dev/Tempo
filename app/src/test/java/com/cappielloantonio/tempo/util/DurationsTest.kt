package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** ARCH-3's one duration formatter, in both shapes its three callers used before. */
class DurationsTest {
    @Test
    fun clockAddsHoursFromAnHour() {
        assertEquals("0:00", Durations.clock(0))
        assertEquals("3:07", Durations.clock(187))
        assertEquals("59:59", Durations.clock(3599))
        assertEquals("1:00:00", Durations.clock(3600))
        assertEquals("2:05:09", Durations.clock(7509))
    }

    @Test
    fun minutesSecondsNeverAddsHours() {
        assertEquals("0:01", Durations.minutesSeconds(1))
        assertEquals("90:00", Durations.minutesSeconds(5400))
    }
}

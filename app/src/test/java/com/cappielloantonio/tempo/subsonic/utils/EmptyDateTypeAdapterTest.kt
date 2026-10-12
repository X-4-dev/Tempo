package com.cappielloantonio.tempo.subsonic.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmptyDateTypeAdapterTest {

    // 2023-03-08T21:03:38Z
    private val base = 1678309418000L

    @Test
    fun nanosecondsAreCutToMilliseconds() {
        // Navidrome's format; read whole as milliseconds this was 6.8 days late
        assertEquals(base + 587, EmptyDateTypeAdapter.parse("2023-03-08T21:03:38.587278459Z")!!.time)
    }

    @Test
    fun shortFractionIsPadded() {
        assertEquals(base + 500, EmptyDateTypeAdapter.parse("2023-03-08T21:03:38.5Z")!!.time)
    }

    @Test
    fun withoutFractionOrZoneIsUtc() {
        assertEquals(base, EmptyDateTypeAdapter.parse("2023-03-08T21:03:38Z")!!.time)
        assertEquals(base, EmptyDateTypeAdapter.parse("2023-03-08T21:03:38")!!.time)
    }

    @Test
    fun offsetIsApplied() {
        assertEquals(base, EmptyDateTypeAdapter.parse("2023-03-08T23:03:38+02:00")!!.time)
        assertEquals(base, EmptyDateTypeAdapter.parse("2023-03-08T23:03:38.000+0200")!!.time)
    }

    @Test
    fun emptyOrGarbageIsNull() {
        assertNull(EmptyDateTypeAdapter.parse(""))
        assertNull(EmptyDateTypeAdapter.parse("   "))
        assertNull(EmptyDateTypeAdapter.parse("not a date"))
    }
}

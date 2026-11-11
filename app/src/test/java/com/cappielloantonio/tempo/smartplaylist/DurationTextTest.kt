package com.cappielloantonio.tempo.smartplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The builder's Length field: typed as m:ss, sent as seconds. */
class DurationTextTest {
    @Test
    fun minutesAndSecondsAreReadAsSeconds() {
        assertEquals(330L, DurationText.parse("5:30"))
        assertEquals(5L, DurationText.parse("0:05"))
        assertEquals(3600L, DurationText.parse("60:00"))
    }

    @Test
    fun aBareNumberIsMinutes() {
        assertEquals(300L, DurationText.parse("5"))
        assertEquals(300L, DurationText.parse(" 5 "))
    }

    @Test
    fun anythingElseIsNoValue() {
        assertNull(DurationText.parse(""))
        assertNull(DurationText.parse("5:60"))
        assertNull(DurationText.parse("5:5:5"))
        assertNull(DurationText.parse("a:30"))
        assertNull(DurationText.parse("-1"))
    }

    // Twenty digits don't fit a Long: this threw, in the builder's field as it was typed
    @Test
    fun moreDigitsThanANumberHoldsIsNoValue() {
        assertNull(DurationText.parse("99999999999999999999"))
        assertNull(DurationText.parse("99999999999999999999:30"))
        assertNull(DurationText.parse("9223372036854775807"))
    }

    @Test
    fun secondsAreShownAsMinutesAndSeconds() {
        assertEquals("5:30", DurationText.format(330))
        assertEquals("0:05", DurationText.format(5))
        assertEquals("60:00", DurationText.format(3600))
    }
}

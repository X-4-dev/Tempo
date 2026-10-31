package com.cappielloantonio.tempo.ui.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The player's times without Media3's leading zero (owner, 2026-10-31). */
class TimeLabelTest {
    @Test
    fun dropsTheLeadingZeroOfTheMinutes() {
        assertEquals("0:08", TimeLabel.shorten("00:08").toString())
        assertEquals("1:51", TimeLabel.shorten("01:51").toString())
        assertEquals("9:59", TimeLabel.shorten("09:59").toString())
    }

    @Test
    fun keepsTwoDigitMinutesAndHours() {
        assertEquals("10:00", TimeLabel.shorten("10:00").toString())
        assertEquals("1:02:03", TimeLabel.shorten("1:02:03").toString())
    }

    @Test
    fun keepsANegativeSignAndOtherText() {
        assertEquals("-0:08", TimeLabel.shorten("-00:08").toString())
        assertEquals("—", TimeLabel.shorten("—").toString())
        assertNull(TimeLabel.shorten(null))
    }
}

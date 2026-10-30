package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Passwords saved by the removed "Low security" login, turned back into plain text. */
class LegacyPasswordTest {
    @Test
    fun anEncPasswordIsDecoded() {
        assertEquals("sesame", LegacyPassword.plain("enc:736573616d65"))
        assertEquals("p@ss word!", LegacyPassword.plain("enc:7040737320776f726421"))
    }

    @Test
    fun aPlainPasswordIsLeftAlone() {
        assertEquals("sesame", LegacyPassword.plain("sesame"))
        assertNull(LegacyPassword.plain(null))
    }

    @Test
    fun anEncPasswordThatDoesNotDecodeIsLeftAlone() {
        // Odd length, not hex, or a control character: not something the option could have saved
        assertEquals("enc:7", LegacyPassword.plain("enc:7"))
        assertEquals("enc:zz", LegacyPassword.plain("enc:zz"))
        assertEquals("enc:0a41", LegacyPassword.plain("enc:0a41"))
        assertEquals("enc:", LegacyPassword.plain("enc:"))
    }
}

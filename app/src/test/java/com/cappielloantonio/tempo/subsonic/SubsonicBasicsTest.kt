package com.cappielloantonio.tempo.subsonic

import com.cappielloantonio.tempo.subsonic.base.Version
import com.cappielloantonio.tempo.subsonic.utils.StringUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version comparison, token authentication and the credentials a client is built with. */
class SubsonicBasicsTest {
    @Test
    fun versionsCompareByNumberNotByText() {
        assertTrue(Version.of("1.9.0").isLowerThan(Version.of("1.16.1")))
        assertFalse(Version.of("1.16.1").isLowerThan(Version.of("1.16.1")))
        assertFalse(Version.of("2").isLowerThan(Version.of("1.16")))
    }

    @Test
    fun missingVersionPartsCountAsZero() {
        assertEquals(0, Version.of("1.16").compareTo(Version.of("1.16.0")))
        assertTrue(Version.of("1.16").isLowerThan(Version.of("1.16.1")))
    }

    @Test
    fun anyVersionIsAboveNone() {
        assertEquals(1, Version.of("1.0").compareTo(null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aVersionMustBeNumbers() {
        Version.of("1.16-beta")
    }

    @Test(expected = IllegalArgumentException::class)
    fun aVersionIsRequired() {
        Version.of(null)
    }

    @Test
    fun theTokenIsTheMd5OfPasswordAndSalt() {
        // The Subsonic API's own example: password "sesame", salt "c19b2d"
        assertEquals("26719a1196d2a940705a59634eb18eab", StringUtil.tokenize("sesamec19b2d"))
    }

    @Test
    fun aPasswordIsSentAsATokenWithAFreshSalt() {
        val first = SubsonicPreferences().apply { setAuthentication("sesame", null, null, false) }.authentication
        val second = SubsonicPreferences().apply { setAuthentication("sesame", null, null, false) }.authentication

        assertNull(first.password)
        assertEquals(StringUtil.tokenize("sesame" + first.salt), first.token)
        assertNotEquals(first.salt, second.salt)
    }

    @Test
    fun lowSecuritySendsThePasswordItself() {
        val authentication = SubsonicPreferences().apply { setAuthentication("sesame", null, null, true) }.authentication

        assertEquals("sesame", authentication.password)
        assertNull(authentication.token)
    }

    @Test
    fun aStoredTokenAndSaltWinOverThePassword() {
        val authentication = SubsonicPreferences().apply { setAuthentication("sesame", "tok", "salt", false) }.authentication

        assertEquals("tok", authentication.token)
        assertEquals("salt", authentication.salt)
        assertNull(authentication.password)
    }

    @Test
    fun aTokenWithoutItsSaltIsNotUsed() {
        val preferences = SubsonicPreferences().apply { setAuthentication(null, "tok", null, false) }

        assertNull(preferences.authentication)
        assertEquals("Tempo", preferences.clientName)
    }
}

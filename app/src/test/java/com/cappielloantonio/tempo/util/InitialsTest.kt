package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** Initials on an artist's pastel avatar when there is no photo (UI refresh §2). */
class InitialsTest {
    @Test
    fun twoWordsGiveTwoLetters() = assertEquals("KD", Initials.of("Kenny Dorham"))

    @Test
    fun oneWordGivesOneLetter() = assertEquals("B", Initials.of("Björk"))

    @Test
    fun punctuationIsSkipped() = assertEquals("WA", Initials.of("“Weird Al” Yankovic"))

    @Test
    fun lowerCaseIsRaised() = assertEquals("TB", Initials.of("the beatles"))

    @Test
    fun digitsCount() = assertEquals("1G", Initials.of("10 Gauge"))

    @Test
    fun namesWithoutLettersAreAHash() {
        assertEquals("#", Initials.of("!!!"))
        assertEquals("#", Initials.of("#####"))
        assertEquals("#", Initials.of(""))
        assertEquals("#", Initials.of(null))
    }
}

package com.cappielloantonio.tempo.library.read

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQueryTest {
    @Test
    fun eachWordBecomesAQuotedPrefix() {
        assertEquals("\"miles*\" \"davis*\"", FtsQuery.matchText("Miles  Davis"))
    }

    @Test
    fun searchTextIsNeverReadAsFtsSyntax() {
        assertEquals("\"ac*\" \"dc*\"", FtsQuery.matchText("AC/DC"))
        assertEquals("\"rock*\" \"or*\" \"roll*\"", FtsQuery.matchText("rock OR \"roll"))
        assertEquals("\"near*\"", FtsQuery.matchText("NEAR(*"))
        assertNull(FtsQuery.matchText("  '  -  ^ : "))
    }

    @Test
    fun lettersOutsideAsciiStayWords() {
        assertEquals("\"björk*\"", FtsQuery.matchText("Björk"))
    }

    @Test
    fun aDecomposedAccentStaysInItsWord() {
        // "nai" + U+0308 (combining diaeresis) + "ve": one word, answered in NFC
        assertEquals("\"naïve*\"", FtsQuery.matchText("naïve"))
    }

    @Test
    fun digitsAreWords() {
        assertEquals("\"blink*\" \"182*\"", FtsQuery.matchText("blink-182"))
    }
}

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
    fun aKnownContractionTypedWithoutItsApostropheAlsoMatchesSplit() {
        assertEquals("(\"dont*\" OR \"don t\") \"stop*\"", FtsQuery.matchText("dont stop"))
        assertEquals("(\"its*\" OR \"it s\")", FtsQuery.matchText("its"))
        assertEquals("(\"youre*\" OR \"you re\")", FtsQuery.matchText("youre"))
        assertEquals("(\"im*\" OR \"i m\")", FtsQuery.matchText("Im"))
        // Plurals and other words stay one cheap prefix
        assertEquals("\"want*\" \"miles*\"", FtsQuery.matchText("want miles"))
    }

    @Test
    fun theBestMatchTextGetsBackTheApostrophesThatCanOnlyBeContractions() {
        assertEquals("don't Stop Me", FtsQuery.withApostrophes("Dont Stop Me"))
        assertEquals("i'm yours", FtsQuery.withApostrophes("im yours"))
        // Words of their own stay as typed
        assertEquals("its well were", FtsQuery.withApostrophes("its well were"))
        // Case kept: SQLite's NOCASE and LIKE fold ASCII only, so "σ" would miss a title starting "Σ"
        assertEquals("Σήμερα", FtsQuery.withApostrophes("Σήμερα"))
        // Next to punctuation or other spaces too
        assertEquals("don't, stop\tdon't", FtsQuery.withApostrophes("dont, stop\tdont"))
    }

    @Test
    fun anEndingSplitsOffOnlyTheWordsThatTakeIt() {
        // "he're" is no contraction: "here" stays one prefix
        assertEquals("\"here*\"", FtsQuery.matchText("here"))
        assertEquals(emptyList<String>(), FtsQuery.apostropheSplits("here"))
        // The real ones still split: we're, we'll, I'll, I'd, she'll
        assertEquals(listOf("we re"), FtsQuery.apostropheSplits("were"))
        assertEquals(listOf("we ll"), FtsQuery.apostropheSplits("well"))
        assertEquals(listOf("i ll"), FtsQuery.apostropheSplits("ill"))
        assertEquals(listOf("i d"), FtsQuery.apostropheSplits("id"))
        assertEquals(listOf("she ll"), FtsQuery.apostropheSplits("shell"))
    }

    @Test
    fun digitsAreWords() {
        assertEquals("\"blink*\" \"182*\"", FtsQuery.matchText("blink-182"))
    }
}

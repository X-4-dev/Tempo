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
    fun lettersOutsideAsciiStayWordsWithoutTheirAccents() {
        // Folded as the index's columns are (LIB-1)
        assertEquals("\"bjork*\"", FtsQuery.matchText("Björk"))
        assertEquals("\"αγαπη*\" \"μου*\"", FtsQuery.matchText("Αγάπη μου"))
        assertEquals("\"κοσμος*\"", FtsQuery.matchText("ΚΌΣΜΟΣ"))
    }

    @Test
    fun aDecomposedAccentStaysInItsWord() {
        // "nai" + U+0308 (combining diaeresis) + "ve": one word, its accent dropped
        assertEquals("\"naive*\"", FtsQuery.matchText("naïve"))
    }

    @Test
    fun foldingDropsGreekAccentsAndEndsAWordWithAFinalSigma() {
        assertEquals("αγαπη μου", FtsQuery.fold("Αγάπη μου"))
        assertEquals("ο κοσμος", FtsQuery.fold("Ο ΚΌΣΜΟΣ"))
        assertEquals("ο κοσμος", FtsQuery.fold("Ο ΚΟΣΜΟΣ"))
        // Dialytika too, with and without tonos
        assertEquals("ρολοι αυπνια", FtsQuery.fold("Ρολόι ΑΫΠΝΊΑ"))
        assertEquals("cafe del mar", FtsQuery.fold("Café del Mar"))
        assertEquals("plain ascii", FtsQuery.fold("Plain ASCII"))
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
        // Case kept: its callers fold the text themselves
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

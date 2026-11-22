package com.cappielloantonio.tempo.smartplaylist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filter sheet's long chip lists: the most common first, the rest behind a More chip (spec 2026-11-22 G4). */
class TopValuesTest {
    private val byCount = (1..48).map { "m$it" }

    @Test
    fun nothingChosenShowsTwelveAndMore() {
        val shown = TopValues.split(byCount, emptySet(), expanded = false)

        assertEquals(byCount.take(12), shown.chips)
        assertTrue(shown.more)
    }

    @Test
    fun aChosenValueBelowTheTopStaysVisible() {
        val shown = TopValues.split(byCount, setOf("M30"), expanded = false)

        assertEquals(byCount.take(12) + "m30", shown.chips)
        assertTrue(shown.more)
    }

    @Test
    fun expandedShowsAll() {
        val shown = TopValues.split(byCount, emptySet(), expanded = true)

        assertEquals(byCount, shown.chips)
        assertFalse(shown.more)
    }

    @Test
    fun aShortListHasNoMore() {
        val shown = TopValues.split(byCount.take(10), emptySet(), expanded = false)

        assertEquals(byCount.take(10), shown.chips)
        assertFalse(shown.more)
    }

    @Test
    fun exactlyTwelveHasNoMore() {
        assertFalse(TopValues.split(byCount.take(12), emptySet(), expanded = false).more)
    }
}

package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** Saving an edited playlist whose page hid songs that aren't synced (plan deviation 22). */
class PlaylistOrderTest {
    @Test
    fun hiddenSongsKeepTheirPlaceAmongTheirNeighbours() {
        // s2 removed, s3 moved first; the hidden sX stays in its slot
        assertEquals(listOf("s3", "sX", "s1"), PlaylistOrder.merge(listOf("s1", "sX", "s2", "s3"), setOf(1), listOf("s3", "s1")))
    }

    @Test
    fun removingEveryShownSongKeepsTheHiddenOnes() {
        assertEquals(listOf("sX"), PlaylistOrder.merge(listOf("s1", "s2", "sX"), setOf(2), emptyList()))
    }

    @Test
    fun withNothingHiddenTheEditorsOrderIsSaved() {
        assertEquals(listOf("b", "a", "c"), PlaylistOrder.merge(listOf("a", "b", "c"), emptySet(), listOf("b", "a", "c")))
    }

    @Test
    fun withEverythingHiddenThePlaylistIsSavedAsItWas() {
        assertEquals(listOf("a", "b"), PlaylistOrder.merge(listOf("a", "b"), setOf(0, 1), emptyList()))
    }

    @Test
    fun shownSongsBeyondTheOriginalSlotsAreAppended() {
        // Not possible from the editor today (it can't add), but nothing is ever dropped
        assertEquals(listOf("a", "h", "new"), PlaylistOrder.merge(listOf("a", "h"), setOf(1), listOf("a", "new")))
    }

    @Test
    fun aSongInThePlaylistTwiceKeepsBothCopies() {
        assertEquals(listOf("a", "x", "a"), PlaylistOrder.merge(listOf("a", "x", "a"), setOf(1), listOf("a", "a")))
    }
}

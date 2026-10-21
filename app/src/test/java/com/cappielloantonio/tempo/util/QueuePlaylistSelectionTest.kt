package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueuePlaylistSelectionTest {
    private fun rows(vararg ids: String) = ids.map { Child(id = it) }

    private fun ids(songs: List<Child>) = songs.map { it.id }

    @Test
    fun theWholeQueueInTrackOrder() {
        assertEquals(listOf("a", "b", "c"), ids(QueuePlaylistSelection.select(rows("a", "b", "c"), false, "b", 1)))
    }

    @Test
    fun fromCurrentStartsAtTheCurrentSong() {
        assertEquals(listOf("b", "c"), ids(QueuePlaylistSelection.select(rows("a", "b", "c"), true, "b", 1)))
    }

    @Test
    fun fromCurrentStartsAtTheCopyBeingPlayedWhenASongIsQueuedTwice() {
        assertEquals(listOf("x", "b"), ids(QueuePlaylistSelection.select(rows("x", "a", "x", "b"), true, "x", 2)))
        assertEquals(listOf("x", "a", "x", "b"), ids(QueuePlaylistSelection.select(rows("x", "a", "x", "b"), true, "x", 0)))
    }

    @Test
    fun fromCurrentLooksPastRowsThePlayerDropped() {
        // u didn't map, so a is the player's first song but the queue's second row
        assertEquals(listOf("a", "b"), ids(QueuePlaylistSelection.select(rows("u", "a", "b"), true, "a", 0)))
    }

    @Test
    fun aCurrentSongNoLongerQueuedGivesTheWholeQueue() {
        assertEquals(listOf("a", "b"), ids(QueuePlaylistSelection.select(rows("a", "b"), true, "z", 0)))
    }

    @Test
    fun noCurrentSongGivesTheWholeQueue() {
        assertEquals(listOf("a", "b"), ids(QueuePlaylistSelection.select(rows("a", "b"), true, null, 1)))
    }

    @Test
    fun fromCurrentIsOfferedOnlyPastTheFirstSongOfTheCurrentQueue() {
        assertFalse(QueuePlaylistSelection.offersFromCurrent(true, 0))
        assertFalse(QueuePlaylistSelection.offersFromCurrent(false, 2))
        assertFalse(QueuePlaylistSelection.offersFromCurrent(true, null))
        assertTrue(QueuePlaylistSelection.offersFromCurrent(true, 2))
    }
}

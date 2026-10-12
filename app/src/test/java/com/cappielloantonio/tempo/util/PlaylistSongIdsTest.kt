package com.cappielloantonio.tempo.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSongIdsTest {

    @Test
    fun songsAlreadyInThePlaylistAreSkipped() {
        assertEquals(listOf("c", "d"), PlaylistSongIds.withoutDuplicates(listOf("a", "c", "b", "d"), listOf("a", "b")))
    }

    @Test
    fun aSongTwiceInWhatIsAddedGoesInOnce() {
        assertEquals(listOf("a", "b"), PlaylistSongIds.withoutDuplicates(listOf("a", "b", "a"), emptyList()))
    }

    @Test
    fun everythingAlreadyThereLeavesNothingToAdd() {
        assertTrue(PlaylistSongIds.withoutDuplicates(listOf("a"), listOf("a", "b")).isEmpty())
    }

    @Test
    fun aWholeArtistGoesInBatches() {
        val ids = (1..250).map { "s$it" }
        val batches = PlaylistSongIds.batches(ids)

        assertEquals(listOf(100, 100, 50), batches.map { it.size })
        assertEquals(ids, batches.flatten())
    }

    @Test
    fun nothingToAddIsNoBatch() {
        assertTrue(PlaylistSongIds.batches(emptyList()).isEmpty())
    }
}

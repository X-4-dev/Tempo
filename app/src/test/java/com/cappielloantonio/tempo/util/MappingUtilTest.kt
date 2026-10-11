package com.cappielloantonio.tempo.util

import androidx.media3.common.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MappingUtilTest {

    private fun items(vararg ids: String): List<MediaItem> =
        ids.map { MediaItem.Builder().setMediaId(it).build() }

    @Test
    fun findsTheSongAfterAnUnmappableOneWasDropped() {
        // stored queue a, b, c, d with c last played (track order 2); b could not be mapped,
        // so the player gets a, c, d and c is at index 1, not 2
        assertEquals(1, MappingUtil.indexOfMediaId(items("a", "c", "d"), "c"))
    }

    @Test
    fun missingSongIsMinusOne() {
        // the last played song is itself the one that could not be mapped
        assertEquals(-1, MappingUtil.indexOfMediaId(items("a", "c", "d"), "b"))
    }

    @Test
    fun emptyListIsMinusOne() {
        assertEquals(-1, MappingUtil.indexOfMediaId(items(), "a"))
    }
}

package com.cappielloantonio.tempo.util

import androidx.media3.common.MediaItem
import com.cappielloantonio.tempo.subsonic.models.Child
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

    private fun songs(vararg ids: String) = ids.map { Child(id = it) }

    @Test
    fun offlineAQueueKeepsOnlyItsDownloadedSongs() {
        val kept = MappingUtil.playable(songs("a", "b", "c"), true) { it != "b" }

        assertEquals(listOf("a", "c"), kept.map { it.id })
    }

    @Test
    fun onlineAQueueKeepsEverySong() {
        val kept = MappingUtil.playable(songs("a", "b"), false) { false }

        assertEquals(listOf("a", "b"), kept.map { it.id })
    }
}

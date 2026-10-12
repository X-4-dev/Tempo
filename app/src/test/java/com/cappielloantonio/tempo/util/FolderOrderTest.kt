package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderOrderTest {

    private fun dir(id: String, title: String?) = Child(id, title = title, isDir = true)

    private fun song(id: String, track: Int?, disc: Int? = null, video: Boolean = false) =
        Child(id, track = track, discNumber = disc, isVideo = video)

    @Test
    fun foldersComeFirstByTitleIgnoringCase() {
        val sorted = FolderOrder.sorted(listOf(song("s", 1), dir("b", "beta"), dir("a", "Alpha"), dir("c", "2001 - Gamma")))

        assertEquals(listOf("c", "a", "b", "s"), sorted.map { it.id })
    }

    // Track numbers restart on each disc, so a two-disc folder must not interleave
    @Test
    fun filesByDiscThenTrack() {
        val sorted = FolderOrder.sorted(listOf(song("d2t1", 1, 2), song("d1t2", 2, 1), song("d1t1", 1, 1), song("d2t2", 2, 2)))

        assertEquals(listOf("d1t1", "d1t2", "d2t1", "d2t2"), sorted.map { it.id })
    }

    @Test
    fun tiesKeepTheServerOrder() {
        val sorted = FolderOrder.sorted(listOf(song("x", null), song("y", null), dir("p", null), dir("q", null)))

        assertEquals(listOf("p", "q", "x", "y"), sorted.map { it.id })
    }

    @Test
    fun nullIsEmpty() {
        assertTrue(FolderOrder.sorted(null).isEmpty())
    }

    @Test
    fun onlyAudioFilesArePlayable() {
        assertTrue(FolderOrder.isPlayableSong(song("s", 1)))
        assertFalse(FolderOrder.isPlayableSong(song("v", 1, video = true)))
        assertFalse(FolderOrder.isPlayableSong(dir("d", "D")))
    }
}

package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.subsonic.models.Line
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineLyricsTest {

    private fun line(start: Int?, value: String) = Line().apply { this.start = start; this.value = value }

    private fun lyricsList(synced: Boolean, vararg lines: Line) = LyricsList().apply {
        structuredLyrics = listOf(StructuredLyrics().apply {
            this.synced = synced
            this.offset = 120
            this.lang = "spa"
            this.line = lines.toList()
        })
    }

    // The owner's synced lyrics must come back exactly: every line, its start time and the offset
    @Test
    fun syncedLyricsSurviveTheRoundTrip() {
        val original = lyricsList(true, line(16591, "Primera"), line(19281, "Segunda"), line(110341, "Demasiao, demasiao"))

        val cache = OfflineLyrics.toCache("song-1", "Artist", "Title", null, original)!!
        val back = OfflineLyrics.fromCache(cache)!!

        assertNull(back.lyrics)
        val structured = back.lyricsList!!.structuredLyrics!!.single()
        assertTrue(structured.synced)
        assertEquals(120, structured.offset)
        assertEquals("spa", structured.lang)
        assertEquals(listOf(16591, 19281, 110341), structured.line!!.map { it.start })
        assertEquals(listOf("Primera", "Segunda", "Demasiao, demasiao"), structured.line!!.map { it.value })
        assertEquals("song-1", cache.songId)
        assertEquals("Artist", cache.artist)
        assertEquals("Title", cache.title)
    }

    // Code review Q3: a song whose first lyric set is empty still has lyrics in the next one
    @Test
    fun lyricsInALaterSetCount() {
        val list = LyricsList().apply {
            structuredLyrics = listOf(
                StructuredLyrics(),
                StructuredLyrics().apply { synced = true; line = listOf(line(1000, "Second set")) }
            )
        }

        assertTrue(OfflineLyrics.hasStructuredLyrics(list))
        assertNotNull(OfflineLyrics.toCache("s", null, null, null, list))
    }

    @Test
    fun unsyncedStructuredLyricsStayUnsynced() {
        val back = OfflineLyrics.fromCache(OfflineLyrics.toCache("s", null, null, null, lyricsList(false, line(null, "Only text")))!!)!!

        assertFalse(back.lyricsList!!.structuredLyrics!!.single().synced)
        assertNull(back.lyricsList!!.structuredLyrics!!.single().line!!.single().start)
    }

    @Test
    fun plainLyricsSurviveTheRoundTrip() {
        val text = "First line\nSecond line\n\nChorus"

        val cache = OfflineLyrics.toCache("s", null, null, text, null)!!
        val back = OfflineLyrics.fromCache(cache)!!

        assertNull(cache.structuredLyrics)
        assertNull(back.lyricsList)
        assertEquals(text, back.lyrics)
    }

    @Test
    fun structuredLyricsWinOverPlainText() {
        val cache = OfflineLyrics.toCache("s", null, null, "plain", lyricsList(true, line(0, "structured")))!!

        assertNull(cache.lyrics)
        assertNotNull(cache.structuredLyrics)
    }

    @Test
    fun nothingToSaveWithoutLyrics() {
        assertNull(OfflineLyrics.toCache("s", null, null, null, null))
        assertNull(OfflineLyrics.toCache("s", null, null, "   ", null))
        assertNull(OfflineLyrics.toCache("s", null, null, null, LyricsList()))
        assertNull(OfflineLyrics.toCache("s", null, null, null, lyricsList(true)))
    }

    @Test
    fun anEmptyOrMissingRowHasNoLyrics() {
        assertNull(OfflineLyrics.fromCache(null))
        assertNull(OfflineLyrics.fromCache(LyricsCache("s")))
    }

    @Test
    fun unreadableStructuredLyricsFallBackToTheText() {
        val broken = LyricsCache("s", lyrics = "plain", structuredLyrics = "{not json")
        assertEquals("plain", OfflineLyrics.fromCache(broken)!!.lyrics)

        assertNull(OfflineLyrics.fromCache(LyricsCache("s", structuredLyrics = "{not json")))
    }

    @Test
    fun hasStructuredLyricsNeedsALine() {
        assertFalse(OfflineLyrics.hasStructuredLyrics(null))
        assertFalse(OfflineLyrics.hasStructuredLyrics(LyricsList()))
        assertFalse(OfflineLyrics.hasStructuredLyrics(lyricsList(true)))
        assertTrue(OfflineLyrics.hasStructuredLyrics(lyricsList(true, line(0, "a"))))
    }
}

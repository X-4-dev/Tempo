package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Line
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

// Code review Q3: the song's offset was never applied, and only its first lyric set was shown
class SyncedLyricsTest {

    private fun line(start: Int?, value: String) = Line().apply { this.start = start; this.value = value }

    private fun set(synced: Boolean, offset: Int = 0, vararg lines: Line) = StructuredLyrics().apply {
        this.synced = synced
        this.offset = offset
        this.line = lines.toList()
    }

    private fun listOf(vararg sets: StructuredLyrics) = LyricsList().apply { structuredLyrics = sets.toList() }

    @Test
    fun aSyncedSetAfterAPlainOneIsTheOneShown() {
        val plain = set(false, 0, line(null, "Plain"))
        val synced = set(true, 0, line(1000, "Synced"))

        assertSame(synced, SyncedLyrics.pick(listOf(plain, synced)))
    }

    @Test
    fun withNoSyncedSetTheFirstWithLinesIsShown() {
        val empty = set(false)
        val plain = set(false, 0, line(null, "Plain"))

        assertSame(plain, SyncedLyrics.pick(listOf(empty, plain)))
    }

    @Test
    fun aSyncedSetWithoutLinesGivesWayToOneWithLines() {
        val emptySynced = set(true)
        val plain = set(false, 0, line(null, "Plain"))

        assertSame(plain, SyncedLyrics.pick(listOf(emptySynced, plain)))
    }

    @Test
    fun noSetWithLinesIsNothingToShow() {
        assertNull(SyncedLyrics.pick(listOf(set(true), set(false))))
        assertNull(SyncedLyrics.pick(LyricsList()))
        assertNull(SyncedLyrics.pick(null))
    }

    @Test
    fun withNoOffsetTheLineIsTheLastStarted() {
        val lyrics = set(true, 0, line(1000, "A"), line(5000, "B"))

        assertEquals(-1, SyncedLyrics.lineAt(lyrics, 999))
        assertEquals(0, SyncedLyrics.lineAt(lyrics, 1000))
        assertEquals(0, SyncedLyrics.lineAt(lyrics, 4999))
        assertEquals(1, SyncedLyrics.lineAt(lyrics, 5000))
    }

    // OpenSubsonic: "Positive means lyrics appear sooner, negative means later"
    @Test
    fun aPositiveOffsetShowsTheLinesSooner() {
        val lyrics = set(true, 300, line(1000, "A"), line(5000, "B"))

        assertEquals(-1, SyncedLyrics.lineAt(lyrics, 699))
        assertEquals(0, SyncedLyrics.lineAt(lyrics, 700))
        assertEquals(1, SyncedLyrics.lineAt(lyrics, 4700))
    }

    @Test
    fun aNegativeOffsetShowsTheLinesLater() {
        val lyrics = set(true, -100, line(1000, "A"), line(5000, "B"))

        assertEquals(-1, SyncedLyrics.lineAt(lyrics, 1099))
        assertEquals(0, SyncedLyrics.lineAt(lyrics, 1100))
        assertEquals(0, SyncedLyrics.lineAt(lyrics, 5099))
        assertEquals(1, SyncedLyrics.lineAt(lyrics, 5100))
    }

    @Test
    fun tappingALineSeeksToWhereItIsShown() {
        assertEquals(1001L, SyncedLyrics.seekTo(set(true, 0), 1000))
        assertEquals(701L, SyncedLyrics.seekTo(set(true, 300), 1000))
        assertEquals(1101L, SyncedLyrics.seekTo(set(true, -100), 1000))
    }

    @Test
    fun aLineShiftedBeforeTheSongStartsSeeksToTheStart() {
        assertEquals(0L, SyncedLyrics.seekTo(set(true, 500), 200))
    }
}

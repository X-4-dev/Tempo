package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.cappielloantonio.tempo.subsonic.models.StructuredLyrics

/**
 * Which of a song's lyric sets to show, and when its lines play (code review Q3).
 *
 * A song can have several sets (a synced and a plain one, or two languages): the first synced
 * set with lines is shown, else the first set with lines. Only the first set was used, so a
 * synced set after a plain one never showed.
 *
 * Each set carries an `offset` in ms for all its lines (an LRC file's `[offset:]`), which
 * Navidrome passes on without shifting the lines. OpenSubsonic: "Positive means lyrics appear
 * sooner, negative means later", so a line plays at `start - offset`.
 */
object SyncedLyrics {

    /** The set to show; null when no set has a line. */
    @JvmStatic
    fun pick(lyricsList: LyricsList?): StructuredLyrics? {
        // Gson can put a null in the list (a cached "[null]"), whatever Kotlin's type says
        val withLines = lyricsList?.structuredLyrics.orEmpty()
            .filter { set: StructuredLyrics? -> set != null && !set.line.isNullOrEmpty() }
        if (withLines.isEmpty()) return null
        return withLines.firstOrNull { it.synced } ?: withLines.first()
    }

    /**
     * The index of the line playing at [positionMs]: the last one that has started, -1 before the
     * first. A line without a start counts as started.
     */
    @JvmStatic
    fun lineAt(lyrics: StructuredLyrics, positionMs: Long): Int {
        val lines = lyrics.line ?: return -1
        val shifted = positionMs + lyrics.offset
        var current = -1
        for (i in lines.indices) {
            val start = lines[i]?.start
            if (start != null && start > shifted) break
            current = i
        }
        return current
    }

    /**
     * Where to seek for a tapped line starting at [start]: 1 ms after it plays, which keeps the
     * highlight from landing on the line before; never before the song's start.
     */
    @JvmStatic
    fun seekTo(lyrics: StructuredLyrics, start: Int): Long = maxOf(0L, start.toLong() - lyrics.offset + 1)
}

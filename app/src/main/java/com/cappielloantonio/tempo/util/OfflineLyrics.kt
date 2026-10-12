package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.model.LyricsCache
import com.cappielloantonio.tempo.subsonic.models.LyricsList
import com.google.gson.Gson

/**
 * Lyrics saved for offline use (B17, Tempus c2b6d7ee): what counts as lyrics, and how they are
 * stored and read back. Structured (OpenSubsonic, possibly synced) lyrics are kept as their JSON,
 * so their timings come back unchanged; plain lyrics as their text.
 */
object OfflineLyrics {
    private val gson = Gson()

    /** Lyrics read back from the cache: one of the two is set. */
    class Cached(@JvmField val lyrics: String?, @JvmField val lyricsList: LyricsList?)

    /** Whether [lyricsList] has at least one line to show. */
    @JvmStatic
    fun hasStructuredLyrics(lyricsList: LyricsList?): Boolean {
        val first = lyricsList?.structuredLyrics?.firstOrNull() ?: return false
        return !first.line.isNullOrEmpty()
    }

    @JvmStatic
    fun hasText(lyrics: String?): Boolean = lyrics != null && lyrics.isNotBlank()

    /**
     * The cache row for a song's lyrics, preferring the structured ones; null when there are no
     * lyrics to save.
     */
    @JvmStatic
    fun toCache(songId: String, artist: String?, title: String?, lyrics: String?, lyricsList: LyricsList?): LyricsCache? {
        val cache = LyricsCache(songId, artist, title)
        when {
            hasStructuredLyrics(lyricsList) -> cache.structuredLyrics = gson.toJson(lyricsList)
            hasText(lyrics) -> cache.lyrics = lyrics
            else -> return null
        }
        return cache
    }

    /**
     * The lyrics in a cache row; null when it holds none. Structured lyrics that no longer parse
     * fall back to the row's plain text, if any.
     */
    @JvmStatic
    fun fromCache(cache: LyricsCache?): Cached? {
        if (cache == null) return null

        if (hasText(cache.structuredLyrics)) {
            val list = try {
                gson.fromJson(cache.structuredLyrics, LyricsList::class.java)
            } catch (e: Exception) {
                null
            }
            if (hasStructuredLyrics(list)) return Cached(null, list)
        }

        return if (hasText(cache.lyrics)) Cached(cache.lyrics, null) else null
    }
}

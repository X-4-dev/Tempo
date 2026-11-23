package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongValueRow
import com.cappielloantonio.tempo.library.db.SyncStateRow
import java.util.Locale

/**
 * A song's AudioMuse values as Track info shows them (spec 2026-11-22 §5.5), from the local copy:
 * [genres]: its sound genres, best first with their stored spelling, and [genreSong] the Genre song
 * row's text (none before the library switched to sound genres: its genres are then file genres);
 * [moods] and [instruments] spelled for display, [vocals] as stored (lower-cased), [bpm] null when unknown.
 */
data class TrackAudio(
    val genres: List<String>,
    val genreSong: String?,
    val moods: List<String>,
    val instruments: List<String>,
    val vocals: String?,
    val bpm: Int?,
) {
    companion object {
        /** Song [songId]'s values; null when the song isn't in the local copy. Off the main thread. */
        @JvmStatic
        fun read(db: LibraryDatabase, songId: String): TrackAudio? {
            val rowid = db.syncDao().rowidsOf(listOf(songId)).firstOrNull()?.songRowid ?: return null
            val browse = db.browseDao()
            fun spelled(kind: Int, fallback: (String) -> String): List<String> {
                val labels = browse.labels(kind).associate { it.value to it.label }
                return browse.valuesOfSong(rowid, kind).map { labels[it] ?: fallback(it) }
            }
            val sound = db.syncDao().state()?.genreSource == SyncStateRow.GENRE_SOURCE_SOUND
            val genres = if (sound) browse.rankedGenreNames(songId) else emptyList()
            return TrackAudio(
                genres = genres,
                genreSong = GenreTreeText.collapse(genres, if (genres.isEmpty()) null else GenreTreeText.byKey(browse.genreTree())),
                moods = spelled(SongValueRow.KIND_MOOD) { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } },
                instruments = spelled(SongValueRow.KIND_INSTRUMENT) { it },
                vocals = browse.valuesOfSong(rowid, SongValueRow.KIND_VOCALS).firstOrNull(),
                bpm = browse.bpmOf(rowid)?.takeIf { it > 0 },
            )
        }
    }
}

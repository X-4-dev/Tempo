package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.AlbumRow
import com.cappielloantonio.tempo.library.db.LibraryDatabase

/**
 * Where a song's or album's main genre shows once the library holds AudioMuse's sound genres (spec
 * 2026-11-22 §5.4). Off the main thread.
 */
object SoundGenres {
    /**
     * The album line's genres for [row]: with sound genres, the album's most specific ones, its main
     * genre first, which also stands in for the file genre (`row.genre`); before, the album's genres by name.
     */
    @JvmStatic
    fun albumGenres(db: LibraryDatabase, row: AlbumRow): List<String> {
        val browse = db.browseDao()
        if (!browse.soundGenres()) return browse.genreNamesOfAlbum(row.id)
        val names = GenreTreeText.mostSpecific(browse.rankedGenreNamesOfAlbum(row.id), GenreTreeText.byKey(browse.genreTree()))
        row.genre = names.firstOrNull()
        return names
    }

    /** Each of these stored songs' main (most specific) genre, by song id; songs without one are left out. */
    @JvmStatic
    fun mainGenres(db: LibraryDatabase, songIds: List<String>): Map<String, String> {
        val browse = db.browseDao()
        val tree = GenreTreeText.byKey(browse.genreTree())
        return browse.rankedGenresOfSongs(songIds).groupBy({ it.songId }, { it.name })
            .mapNotNull { (song, ranked) -> GenreTreeText.mainGenre(ranked, tree)?.let { song to it } }
            .toMap()
    }
}

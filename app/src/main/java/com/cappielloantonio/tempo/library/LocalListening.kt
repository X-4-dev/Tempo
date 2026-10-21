package com.cappielloantonio.tempo.library

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.LovedArtistRow
import com.cappielloantonio.tempo.library.db.SongFactsRow

/**
 * Plays, ratings and loves made in Tempo, written to the local copy at once, so smart playlist rules
 * see them before the next sync or listening check (spec §12.2 step 4). Each does nothing without an
 * open library or for a song it doesn't hold; a song without a rule-fields row gets one.
 */
object LocalListening {
    @JvmStatic
    fun played(songId: String, atMs: Long) = onSong(songId) { db, rowid -> db.syncDao().bumpPlay(rowid, atMs) }

    @JvmStatic
    fun songRated(songId: String, rating: Int) = onSong(songId) { db, rowid -> db.syncDao().setSongRating(rowid, rating) }

    @JvmStatic
    fun songLoved(songId: String, loved: Boolean, atMs: Long) = onSong(songId) { db, rowid -> db.syncDao().setSongLoved(rowid, loved, atMs) }

    @JvmStatic
    fun albumRated(albumId: String, rating: Int) = LocalLibrary.get().write { it.syncDao().setAlbumRating(albumId, rating) }

    @JvmStatic
    fun artistLoved(artistId: String, loved: Boolean) = LocalLibrary.get().write {
        if (loved) it.syncDao().insertLovedArtists(listOf(LovedArtistRow(artistId))) else it.syncDao().removeLovedArtist(artistId)
    }

    private fun onSong(songId: String, update: (LibraryDatabase, Long) -> Unit) = LocalLibrary.get().write { db ->
        db.runInTransaction {
            val rowid = db.syncDao().rowidsOf(listOf(songId)).firstOrNull()?.songRowid ?: return@runInTransaction
            db.syncDao().insertIgnoreFacts(listOf(SongFactsRow(songRowid = rowid)))
            update(db, rowid)
        }
    }
}

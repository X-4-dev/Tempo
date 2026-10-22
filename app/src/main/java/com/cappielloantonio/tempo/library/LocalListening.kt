package com.cappielloantonio.tempo.library

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.LovedAlbumRow
import com.cappielloantonio.tempo.library.db.LovedArtistRow
import com.cappielloantonio.tempo.library.db.SongFactsRow
import com.cappielloantonio.tempo.repository.StarredLoader

/**
 * Plays, ratings and loves made in Tempo, written to the local copy at once, so smart playlist rules
 * and Home's listening sections see them before the next sync or listening check (spec §12.2 step 4).
 * Each does nothing without an open library or for a song it doesn't hold; a song without a
 * rule-fields row gets one.
 */
object LocalListening {
    private val lovesChanges = MutableLiveData(0L)
    private val playsChanges = MutableLiveData(0L)

    @JvmStatic
    fun played(songId: String, atMs: Long) = onSong(songId) { db, rowid -> db.syncDao().bumpPlay(rowid, atMs) }

    @JvmStatic
    fun songRated(songId: String, rating: Int) = onSong(songId) { db, rowid -> db.syncDao().setSongRating(rowid, rating) }

    @JvmStatic
    fun songLoved(songId: String, loved: Boolean, atMs: Long) = onSong(songId) { db, rowid -> db.syncDao().setSongLoved(rowid, loved, atMs) }

    @JvmStatic
    fun albumRated(albumId: String, rating: Int) = LocalLibrary.get().write { it.syncDao().setAlbumRating(albumId, rating) }

    @JvmStatic
    fun albumLoved(albumId: String, loved: Boolean, atMs: Long) = LocalLibrary.get().write {
        if (loved) it.syncDao().insertLovedAlbums(listOf(LovedAlbumRow(albumId, atMs))) else it.syncDao().removeLovedAlbum(albumId)
    }

    @JvmStatic
    fun artistLoved(artistId: String, loved: Boolean, atMs: Long) = LocalLibrary.get().write {
        if (loved) it.syncDao().insertLovedArtists(listOf(LovedArtistRow(artistId, atMs))) else it.syncDao().removeLovedArtist(artistId)
    }

    /** Bumped each time a listening check changed the local copy's loves: Home reads its starred sections again. */
    @JvmStatic
    fun lovesChanges(): LiveData<Long> = lovesChanges

    /** Bumped each time a listening check changed which albums were played last: Home reads Recently played again. */
    @JvmStatic
    fun playsChanges(): LiveData<Long> = playsChanges

    /** What a listening check changed, announced on the main thread; changed loves also drop the shared starred answer. */
    @JvmStatic
    fun checkChanged(loves: Boolean, plays: Boolean) = Handler(Looper.getMainLooper()).post {
        if (loves) {
            StarredLoader.getInstance().invalidate()
            lovesChanges.value = (lovesChanges.value ?: 0) + 1
        }
        if (plays) playsChanges.value = (playsChanges.value ?: 0) + 1
    }

    private fun onSong(songId: String, update: (LibraryDatabase, Long) -> Unit) = LocalLibrary.get().write { db ->
        db.runInTransaction {
            val rowid = db.syncDao().rowidsOf(listOf(songId)).firstOrNull()?.songRowid ?: return@runInTransaction
            db.syncDao().insertIgnoreFacts(listOf(SongFactsRow(songRowid = rowid)))
            update(db, rowid)
        }
    }
}

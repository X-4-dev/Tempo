package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.Starred2
import java.util.Date

/**
 * Home's listening sections from the local copy instead of the server (FOLLOWUPS 1.13, 2): the loves
 * as getStarred2 answers them, and the recently played albums. Both answer null until a listening
 * check has run, as only it stores album and artist loves; the local copy then lags plays and loves
 * made in other apps until the next check. Never on the main thread.
 */
object LocalListeningLists {
    @JvmStatic
    fun starred(db: LibraryDatabase): Starred2? {
        if (!checked(db)) return null
        val dao = db.browseDao()
        val songs = dao.lovedSongs()
        val songRows = dao.songsByIds(songs.map { it.id }).associateBy { it.id }
        val albums = dao.lovedAlbums()
        val albumRows = dao.albumsByIds(albums.map { it.id }).associateBy { it.id }
        return Starred2().apply {
            this.songs = songs.mapNotNull { loved -> songRows[loved.id]?.let { LocalMapping.song(it).apply { starred = Date(loved.starredAt) } } }
            this.albums = albums.mapNotNull { loved -> albumRows[loved.id]?.let { LocalMapping.album(it).apply { starred = Date(loved.starredAt) } } }
            artists = dao.lovedArtists().map { loved -> LocalMapping.artist(loved.artist).apply { starred = Date(loved.starredAt) } }
        }
    }

    /** Up to [size] albums by when one of their songs was last played, newest first, in library [lib] (all when null). */
    @JvmStatic
    fun recentlyPlayedAlbums(db: LibraryDatabase, size: Int, lib: Int?): List<AlbumID3>? {
        if (!checked(db)) return null
        val ids = LinkedHashSet<String>()
        db.browseDao().playedAlbumIds(lib).use { cursor ->
            while (ids.size < size && cursor.moveToNext()) cursor.getString(0)?.let { ids += it }
        }
        val rows = db.browseDao().albumsByIds(ids.toList()).associateBy { it.id }
        return ids.mapNotNull { id -> rows[id]?.let(LocalMapping::album) }
    }

    private fun checked(db: LibraryDatabase) = db.syncDao().state()?.listeningChecked == true
}

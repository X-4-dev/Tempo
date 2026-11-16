package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.BrowseDao
import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.library.db.SongRow
import com.cappielloantonio.tempo.subsonic.models.ArtistInfo2
import com.cappielloantonio.tempo.subsonic.models.Child

/**
 * The artist page's data from the synced artist data (spec 6.3), never the server: an artist's bio,
 * its similar artists ("More like this") and its top songs. Ids the phone hasn't synced are
 * skipped. The mixes moved to AudioMuse (spec 2026-11-09 T3). Synchronous: call it off the main thread.
 */
object LocalArtistData {
    /**
     * The bio and the synced similar artists, in similarity order; null when the artist has no data
     * yet. With a library ([lib]), only similar artists with an album in it (owner, 2026-11-12).
     */
    @JvmStatic
    @JvmOverloads
    fun artistInfo(db: LibraryDatabase, artistId: String, lib: Int? = null): ArtistInfo2? {
        val dao = db.browseDao()
        val row = dao.artistData(artistId) ?: return null
        return ArtistInfo2().apply {
            biography = row.biography
            similarArtists = dao.similarArtists(artistId, lib).distinctBy { it.id }.map(LocalMapping::similarArtist)
        }
    }

    /** The artist's synced top songs, in the server's order. */
    @JvmStatic
    fun topSongs(db: LibraryDatabase, artistId: String, count: Int): List<Child> =
        LocalMapping.rate(db.browseDao(), topRows(db.browseDao(), artistId).take(count).map(LocalMapping::song))

    /** The synced top songs, in the server's order. */
    private fun topRows(dao: BrowseDao, artistId: String): List<SongRow> {
        val ids = dao.topSongIds(artistId)
        val byId = dao.songsByIds(ids).associateBy { it.id }
        return ids.distinct().mapNotNull { byId[it] }
    }
}

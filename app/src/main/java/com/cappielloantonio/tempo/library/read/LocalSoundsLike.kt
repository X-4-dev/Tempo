package com.cappielloantonio.tempo.library.read

import com.cappielloantonio.tempo.library.db.LibraryDatabase
import com.cappielloantonio.tempo.subsonic.models.AlbumID3
import com.cappielloantonio.tempo.subsonic.models.ArtistID3

/**
 * AudioMuse's "Sounds like" artists and albums (spec 2026-11-09 T7), from the lists the sync stores,
 * never the server, so they show offline. In AudioMuse's rank; only items the phone has synced, and
 * with a library ([lib]) only those in it. Never mixed with "More like this" (O5). Synchronous: call
 * it off the main thread.
 */
object LocalSoundsLike {
    @JvmStatic
    fun artists(db: LibraryDatabase, artistId: String, lib: Int?): List<ArtistID3> =
        db.browseDao().soundsLikeArtists(artistId, lib).distinctBy { it.id }.map(LocalMapping::artist)

    @JvmStatic
    fun albums(db: LibraryDatabase, albumId: String, lib: Int?): List<AlbumID3> =
        db.browseDao().soundsLikeAlbums(albumId, lib).distinctBy { it.id }.map(LocalMapping::album)
}

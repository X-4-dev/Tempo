package com.cappielloantonio.tempo.util

import com.cappielloantonio.tempo.subsonic.models.Child

/** Picking an artist's songs out of their albums (B9, Tempus c8c28d44). */
object ArtistSongs {
    /**
     * The tracks of [songs] by the artist: matched by id, or by name when a track has no artist id.
     * Keeps the order. A compilation or split album lists the artist with others, and their tracks
     * don't belong in "add this artist to a playlist".
     */
    @JvmStatic
    fun ownTracks(songs: List<Child>, artistId: String?, artistName: String?): List<Child> =
        songs.filter { song ->
            (artistId != null && song.artistId == artistId) ||
                (artistName != null && song.artist.equals(artistName, ignoreCase = true))
        }
}

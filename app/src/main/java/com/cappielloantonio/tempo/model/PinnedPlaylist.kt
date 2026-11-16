package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import com.cappielloantonio.tempo.subsonic.models.Playlist

/**
 * A playlist pinned to Home: the `playlist` table. Owned by the database, not by the server's
 * response model [Playlist], so a field the API gains can't change the table (v1 review DATA-2).
 * The columns are those Playlist had when it was the entity.
 *
 * A pin belongs to the login that made it ([serverId], [user]; code review 2026-11-11, Q5): Home
 * offline shows the pins as they are stored, and without an owner another account's showed too. A
 * pin from before that (version 20) has an empty login until the server's playlists show it is this
 * login's (PlaylistDao.claim).
 */
@Keep
@Entity(tableName = "playlist", primaryKeys = ["id", "server_id", "user"])
class PinnedPlaylist @JvmOverloads constructor(
    @ColumnInfo(name = "id")
    var id: String,
    @ColumnInfo(name = "name")
    var name: String? = null,
    @ColumnInfo(name = "duration")
    var duration: Long = 0,
    @ColumnInfo(name = "coverArt")
    var coverArtId: String? = null,
    @ColumnInfo(name = "server_id", defaultValue = "")
    var serverId: String = "",
    @ColumnInfo(name = "user", defaultValue = "")
    var user: String = "",
) {
    /** The pin as the rest of the app takes it: a Playlist with what the pin keeps. */
    fun toPlaylist(): Playlist = Playlist(id).also {
        it.name = name
        it.duration = duration
        it.coverArtId = coverArtId
    }

    companion object {
        @JvmStatic
        fun of(playlist: Playlist, serverId: String, user: String): PinnedPlaylist =
            PinnedPlaylist(playlist.id, playlist.name, playlist.duration, playlist.coverArtId, serverId, user)
    }
}

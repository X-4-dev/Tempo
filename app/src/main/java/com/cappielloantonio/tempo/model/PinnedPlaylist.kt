package com.cappielloantonio.tempo.model

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cappielloantonio.tempo.subsonic.models.Playlist

/**
 * A playlist pinned to Home: the `playlist` table. Owned by the database, not by the server's
 * response model [Playlist], so a field the API gains can't change the table (v1 review DATA-2).
 * The columns are those Playlist had when it was the entity.
 */
@Keep
@Entity(tableName = "playlist")
class PinnedPlaylist @JvmOverloads constructor(
    @PrimaryKey
    @ColumnInfo(name = "id")
    var id: String,
    @ColumnInfo(name = "name")
    var name: String? = null,
    @ColumnInfo(name = "duration")
    var duration: Long = 0,
    @ColumnInfo(name = "coverArt")
    var coverArtId: String? = null,
) {
    /** The pin as the rest of the app takes it: a Playlist with what the pin keeps. */
    fun toPlaylist(): Playlist = Playlist(id).also {
        it.name = name
        it.duration = duration
        it.coverArtId = coverArtId
    }

    companion object {
        @JvmStatic
        fun of(playlist: Playlist): PinnedPlaylist =
            PinnedPlaylist(playlist.id, playlist.name, playlist.duration, playlist.coverArtId)
    }
}

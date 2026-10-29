package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/** Every artist ([ROLE_ARTIST]) and album artist ([ROLE_ALBUM_ARTIST]) credited on a song; [name] lower-cased. */
@Keep
@Entity(tableName = "song_artist", primaryKeys = ["role", "artist_id", "song_rowid"], indices = [Index("song_rowid"), Index("role", "name"), Index("artist_id")])
data class SongArtistRow(
    @ColumnInfo(name = "role") var role: Int = 0,
    @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "name") var name: String = "",
    @ColumnInfo(name = "song_rowid") var songRowid: Long = 0,
) {
    companion object {
        const val ROLE_ARTIST = 0
        const val ROLE_ALBUM_ARTIST = 1
    }
}

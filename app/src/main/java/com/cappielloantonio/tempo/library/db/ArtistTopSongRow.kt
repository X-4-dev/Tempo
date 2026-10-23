package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/** An album artist's top song, by position (most popular first). */
@Keep
@Entity(tableName = "artist_top_song", primaryKeys = ["artist_id", "position"])
data class ArtistTopSongRow(
    @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "position") var position: Int = 0,
    @ColumnInfo(name = "song_id") var songId: String = "",
)

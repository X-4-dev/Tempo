package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Keep
@Entity(
    tableName = "song_genre",
    primaryKeys = ["song_id", "genre_id"],
    foreignKeys = [
        ForeignKey(entity = SongRow::class, parentColumns = ["id"], childColumns = ["song_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = GenreRow::class, parentColumns = ["id"], childColumns = ["genre_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("genre_id", "song_id")]
)
data class SongGenreRow(
    @ColumnInfo(name = "song_id") var songId: String = "",
    @ColumnInfo(name = "genre_id") var genreId: String = "",
)

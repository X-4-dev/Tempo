package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Keep
@Entity(
    tableName = "album_genre",
    primaryKeys = ["album_id", "genre_id"],
    foreignKeys = [
        ForeignKey(entity = AlbumRow::class, parentColumns = ["id"], childColumns = ["album_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = GenreRow::class, parentColumns = ["id"], childColumns = ["genre_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("genre_id", "album_id")]
)
data class AlbumGenreRow(
    @ColumnInfo(name = "album_id") var albumId: String = "",
    @ColumnInfo(name = "genre_id") var genreId: String = "",
)

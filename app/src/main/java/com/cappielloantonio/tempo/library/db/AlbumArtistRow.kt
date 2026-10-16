package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Keep
@Entity(
    tableName = "album_artist",
    primaryKeys = ["album_id", "artist_id"],
    foreignKeys = [
        ForeignKey(entity = AlbumRow::class, parentColumns = ["id"], childColumns = ["album_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ArtistRow::class, parentColumns = ["id"], childColumns = ["artist_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("artist_id", "album_id")]
)
data class AlbumArtistRow(
    @ColumnInfo(name = "album_id") var albumId: String = "",
    @ColumnInfo(name = "artist_id") var artistId: String = "",
)

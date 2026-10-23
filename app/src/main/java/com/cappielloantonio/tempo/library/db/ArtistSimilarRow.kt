package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/** An album artist's similar library artist, by position (most similar first). */
@Keep
@Entity(tableName = "artist_similar", primaryKeys = ["artist_id", "position"])
data class ArtistSimilarRow(
    @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "position") var position: Int = 0,
    @ColumnInfo(name = "similar_id") var similarId: String = "",
)

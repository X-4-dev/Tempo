package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Keep
@Entity(tableName = "genre", indices = [Index("seen_scan")])
data class GenreRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "name") var name: String? = null,
    @ColumnInfo(name = "song_count") var songCount: Int = 0,
    @ColumnInfo(name = "album_count") var albumCount: Int = 0,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
)

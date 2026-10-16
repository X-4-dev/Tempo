package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** An album artist (the only artists synced). */
@Keep
@Entity(tableName = "artist", indices = [Index("sort_name", "id"), Index("seen_scan")])
data class ArtistRow(
    @PrimaryKey @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "name") var name: String? = null,
    @ColumnInfo(name = "sort_name") var sortName: String? = null,
    @ColumnInfo(name = "album_count") var albumCount: Int = 0,
    @ColumnInfo(name = "song_count") var songCount: Int = 0,
    @ColumnInfo(name = "cover_art") var coverArt: String? = null,
    @ColumnInfo(name = "library_id") var libraryId: Int? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
)

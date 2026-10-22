package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** An album the user loves (getStarred2), with when it was loved (epoch ms; 0 when not known). */
@Keep
@Entity(tableName = "loved_album")
data class LovedAlbumRow(
    @PrimaryKey @ColumnInfo(name = "album_id") var albumId: String = "",
    @ColumnInfo(name = "starred_at") var starredAt: Long = 0,
)

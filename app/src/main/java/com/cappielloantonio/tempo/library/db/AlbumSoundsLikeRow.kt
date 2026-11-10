package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * One of an album's "Sounds like" albums from AudioMuse (spec 2026-11-09 T7), by the server's rank
 * (0 first). [otherId] may name an album not synced: readers skip it. The `album_gone` trigger
 * deletes the rows with their album.
 */
@Keep
@Entity(tableName = "album_sounds_like", primaryKeys = ["album_id", "rank"])
data class AlbumSoundsLikeRow(
    @ColumnInfo(name = "album_id") var albumId: String = "",
    @ColumnInfo(name = "rank") var rank: Int = 0,
    @ColumnInfo(name = "other_id") var otherId: String = "",
)

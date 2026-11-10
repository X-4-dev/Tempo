package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * One of an artist's "Sounds like" artists from AudioMuse (spec 2026-11-09 T7), by the server's rank
 * (0 first). [otherId] may name an artist not synced: readers skip it. The `artist_gone` trigger
 * deletes the rows with their artist.
 */
@Keep
@Entity(tableName = "artist_sounds_like", primaryKeys = ["artist_id", "rank"])
data class ArtistSoundsLikeRow(
    @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "rank") var rank: Int = 0,
    @ColumnInfo(name = "other_id") var otherId: String = "",
)

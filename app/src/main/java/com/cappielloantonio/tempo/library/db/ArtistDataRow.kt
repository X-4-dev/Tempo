package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * An album artist's synced bio, with when its data last changed on the server and when the server
 * fetched it (epoch ms). Its similar artists and top songs are [ArtistSimilarRow] and [ArtistTopSongRow].
 * No foreign keys: readers drop ids that aren't synced.
 */
@Keep
@Entity(tableName = "artist_data", indices = [Index("seen_scan")])
data class ArtistDataRow(
    @PrimaryKey @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "biography") var biography: String? = null,
    @ColumnInfo(name = "changed_at") var changedAt: Long = 0,
    @ColumnInfo(name = "fetched_at") var fetchedAt: Long? = null,
    @ColumnInfo(name = "seen_scan") var seenScan: Long = 0,
)

package com.cappielloantonio.tempo.model

import android.os.Parcelable
import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.parcelize.Parcelize

/**
 * A star change made while it couldn't be sent, waiting for the next start-up's replay. It belongs to
 * the login that made it ([serverId], [user]) and is sent only with that login (v1 review DATA-1).
 * Rows from before version 20 have an empty login: the next replay claims them for the login it runs
 * as (logout dropped every row then, so they can only be that login's).
 */
@Keep
@Parcelize
@Entity(tableName = "favorite")
data class Favorite @JvmOverloads constructor(
    @PrimaryKey
    @ColumnInfo(name = "timestamp")
    var timestamp: Long,

    @ColumnInfo(name = "songId")
    val songId: String?,

    @ColumnInfo(name = "albumId")
    val albumId: String?,

    @ColumnInfo(name = "artistId")
    val artistId: String?,

    @ColumnInfo(name = "toStar")
    val toStar: Boolean,

    @ColumnInfo(name = "server_id", defaultValue = "")
    val serverId: String = "",

    @ColumnInfo(name = "user", defaultValue = "")
    val user: String = "",
) : Parcelable {
    override fun toString(): String = (songId ?: "null") + (albumId ?: "null") + (artistId ?: "null")
}

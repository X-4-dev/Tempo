package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** An artist the user loves (getStarred2): its own set, as track-only artists aren't in `artist`. */
@Keep
@Entity(tableName = "loved_artist")
data class LovedArtistRow(@PrimaryKey @ColumnInfo(name = "artist_id") var artistId: String = "")

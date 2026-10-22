package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey

/** An artist the user loves (getStarred2): its own set, as track-only artists aren't in `artist`. When it was loved: epoch ms, 0 when not known. */
@Keep
@Entity(tableName = "loved_artist")
data class LovedArtistRow(
    @PrimaryKey @ColumnInfo(name = "artist_id") var artistId: String = "",
    @ColumnInfo(name = "starred_at", defaultValue = "0") var starredAt: Long = 0,
)

/** A loved artist's row with when it was loved. */
@Keep
data class LovedArtist(
    @Embedded var artist: ArtistRow = ArtistRow(),
    @ColumnInfo(name = "starred_at") var starredAt: Long = 0,
)

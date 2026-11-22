package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A played song's genre and its plays, for the Search start page's genres (spec 2026-11-22 §5.4). */
@Keep
data class PlayedSongGenre(
    @ColumnInfo(name = "song_id") var songId: String = "",
    @ColumnInfo(name = "name") var name: String = "",
    @ColumnInfo(name = "plays") var plays: Long = 0,
)

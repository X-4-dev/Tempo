package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A song's genre by name, as an album's tracks list them (spec 2026-11-22 §5.2). */
@Keep
data class SongGenreName(
    @ColumnInfo(name = "song_id") var songId: String = "",
    @ColumnInfo(name = "name") var name: String = "",
)

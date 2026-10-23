package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A song's id with its BPM. */
@Keep
data class SongBpm(
    @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "bpm") var bpm: Int = 0,
)

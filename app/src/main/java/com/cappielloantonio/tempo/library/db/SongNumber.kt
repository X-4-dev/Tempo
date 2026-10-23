package com.cappielloantonio.tempo.library.db

import androidx.annotation.Keep
import androidx.room.ColumnInfo

/** A song's id with one of its numbers: its BPM, or its rating. */
@Keep
data class SongNumber(
    @ColumnInfo(name = "id") var id: String = "",
    @ColumnInfo(name = "number") var number: Int = 0,
)
